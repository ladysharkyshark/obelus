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

/** An address that people linked to something. */
@Serializable
data class Link(val type: String, val url: Address? = null, val ended: Boolean = false) {
    @Serializable data class Address(val resource: String)
}

@Serializable
data class Linked(
    val id: String = "",
    @SerialName("relations") val links: List<Link> = emptyList(),
    /** Only releases have one. */
    val barcode: String? = null,
    /** Codes that name the same recording everywhere. Only recordings have these. */
    val isrcs: List<String> = emptyList(),
)

@Serializable private data class LinkedReleases(val releases: List<Linked> = emptyList())

/** The server has too much to do. It often answers a moment later. */
class ServerBusyException : IOException("MusicBrainz is busy")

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

    /** Links are attached to single releases, so this returns all of the group. */
    suspend fun releasesWithLinks(releaseGroupId: String): List<Linked> =
        json
            .decodeFromString<LinkedReleases>(
                get("release?release-group=$releaseGroupId&inc=url-rels&limit=100")
            )
            .releases

    suspend fun releaseWithLinks(id: String): Linked =
        json.decodeFromString(get("release/$id?inc=url-rels"))

    suspend fun recordingWithLinks(id: String): Linked =
        json.decodeFromString(get("recording/$id?inc=url-rels+isrcs"))

    private fun anyOf(field: String, ids: List<String>) = ids.joinToString(" OR ", "$field:(", ")")

    private suspend fun search(entity: String, query: String): Answer {
        val words = URLEncoder.encode(query, "UTF-8")
        return json.decodeFromString(get("$entity?limit=$MAX_IDS&query=$words"))
    }

    /** Throws an [IOException] if there is no answer. */
    private suspend fun get(request: String): String =
        turn.withLock {
            lastAnswer?.let { delay(PAUSE - it.elapsedNow()) }
            try {
                val url = URL("$server/ws/2/$request&fmt=json")
                runInterruptible(Dispatchers.IO) { read(url) }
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
            return when (val code = connection.responseCode) {
                HttpURLConnection.HTTP_OK ->
                    connection.inputStream.bufferedReader().use { it.readText() }
                HttpURLConnection.HTTP_UNAVAILABLE -> throw ServerBusyException()
                else -> throw IOException("MusicBrainz answered $code")
            }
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
