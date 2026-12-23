package io.github.ladysharkyshark.obelus.listenbrainz

import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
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

/** How often everybody on ListenBrainz together has listened to a recording. */
@Serializable
data class ListenCount(
    @SerialName("recording_mbid") val recordingId: String,
    /** Null if nobody has, or if ListenBrainz doesn't know the ID. */
    @SerialName("total_listen_count") val listens: Long?,
)

@Serializable
private data class Question(@SerialName("recording_mbids") val recordingIds: List<String>)

/** The server doesn't want to answer this, and asking again won't change that. */
class RefusedException(code: Int) : Exception("ListenBrainz answered $code")

/**
 * Asks listenbrainz.org, by its rules: one request per second at most, and a name that says who asks.
 * https://listenbrainz.readthedocs.io/en/latest/users/api/index.html
 */
class ListenBrainz(version: String) {
    /** Tests use a server of their own. */
    @Volatile var server = "https://api.listenbrainz.org"

    private val userAgent = "Obelus/$version ( https://github.com/ladysharkyshark/obelus )"
    private val json = Json { ignoreUnknownKeys = true }
    private val turn = Mutex()
    private var lastAnswer: TimeSource.Monotonic.ValueTimeMark? = null

    /**
     * For up to [MAX_IDS] recordings at once. Needs no account. A single malformed ID makes the
     * server refuse all of them.
     *
     * Throws an [IOException] if there is no answer now, or a [RefusedException].
     */
    suspend fun listenCounts(recordingIds: List<String>): List<ListenCount> =
        turn.withLock {
            lastAnswer?.let { delay(PAUSE - it.elapsedNow()) }
            try {
                val question = json.encodeToString(Question(recordingIds))
                json.decodeFromString(runInterruptible(Dispatchers.IO) { post(question) })
            } finally {
                lastAnswer = TimeSource.Monotonic.markNow()
            }
        }

    private fun post(question: String): String {
        val connection =
            URL("$server/1/popularity/recording").openConnection() as HttpURLConnection
        try {
            connection.setRequestProperty("User-Agent", userAgent)
            connection.setRequestProperty("Content-Type", "application/json")
            connection.connectTimeout = TIMEOUT
            connection.readTimeout = TIMEOUT
            connection.doOutput = true
            connection.outputStream.use { it.write(question.toByteArray()) }
            return when (val code = connection.responseCode) {
                HttpURLConnection.HTTP_OK ->
                    connection.inputStream.bufferedReader().use { it.readText() }
                TOO_MANY_REQUESTS,
                in 500..599 -> throw IOException("ListenBrainz answered $code")
                else -> throw RefusedException(code)
            }
        } finally {
            connection.disconnect()
        }
    }

    companion object {
        /** The server refuses more. */
        const val MAX_IDS = 1000
        private const val TOO_MANY_REQUESTS = 429
        private val PAUSE = 1.seconds + 100.milliseconds
        private val TIMEOUT = 30.seconds.inWholeMilliseconds.toInt()
    }
}
