package io.github.ladysharkyshark.obelus.musicbrainz

import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** A word that people attached to something, and how many of them agree. */
@Serializable data class Tag(val name: String, val count: Int)

@Serializable
data class Tagged(
    val id: String,
    val tags: List<Tag> = emptyList(),
    /** Only release groups have these. */
    val releases: List<Release> = emptyList(),
) {
    @Serializable data class Release(val id: String)
}

@Serializable
private data class Answer(
    @SerialName("release-groups") val releaseGroups: List<Tagged> = emptyList(),
    val artists: List<Tagged> = emptyList(),
)

/**
 * Asks musicbrainz.org, by its rules: one request per second at most, and a name that says who asks.
 * https://musicbrainz.org/doc/MusicBrainz_API/Rate_Limiting
 */
class MusicBrainz(version: String) {
    /** Tests use a server of their own. */
    @Volatile var server = "https://musicbrainz.org"

    private val userAgent = "Obelus/$version ( https://github.com/ladysharkyshark/obelus )"
    private val json = Json { ignoreUnknownKeys = true }
    private val turn = Mutex()
    private var lastAnswer: TimeSource.Monotonic.ValueTimeMark? = null

    /**
     * The release groups that have one of these IDs, or a release that does. Searching finds many
     * with one request, where looking them up would take one for each.
     */
    suspend fun releaseGroups(ids: List<String>): List<Tagged> =
        search("release-group", "${anyOf("rgid", ids)} OR ${anyOf("reid", ids)}").releaseGroups

    suspend fun artists(ids: List<String>): List<Tagged> =
        search("artist", anyOf("arid", ids)).artists

    private fun anyOf(field: String, ids: List<String>) = ids.joinToString(" OR ", "$field:(", ")")

    /** Throws an [IOException] if there is no answer, for example because the server is busy. */
    private suspend fun search(entity: String, query: String): Answer =
        turn.withLock {
            lastAnswer?.let { delay(PAUSE - it.elapsedNow()) }
            try {
                val words = URLEncoder.encode(query, "UTF-8")
                val url = URL("$server/ws/2/$entity?fmt=json&limit=$MAX_IDS&query=$words")
                val text = runInterruptible(Dispatchers.IO) { read(url) }
                json.decodeFromString<Answer>(text)
            } finally {
                lastAnswer = TimeSource.Monotonic.markNow()
            }
        }

    private fun read(url: URL): String {
        val connection = url.openConnection() as HttpURLConnection
        try {
            connection.setRequestProperty("User-Agent", userAgent)
            connection.connectTimeout = TIMEOUT
            connection.readTimeout = TIMEOUT
            if (connection.responseCode != HttpURLConnection.HTTP_OK) {
                throw IOException("MusicBrainz answered ${connection.responseCode}")
            }
            return connection.inputStream.bufferedReader().use { it.readText() }
        } finally {
            connection.disconnect()
        }
    }

    companion object {
        /**
         * How many IDs fit into one request. The server returns up to 100 results, but both kinds
         * of IDs have to fit into the address as well.
         */
        const val MAX_IDS = 50
        private val PAUSE = 1.seconds + 100.milliseconds
        private val TIMEOUT = 20.seconds.inWholeMilliseconds.toInt()
    }
}
