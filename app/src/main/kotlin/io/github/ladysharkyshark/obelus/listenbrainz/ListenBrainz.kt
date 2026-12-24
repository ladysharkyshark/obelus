package io.github.ladysharkyshark.obelus.listenbrainz

import android.net.Uri
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray

/** How often everybody on ListenBrainz together has listened to a recording. */
@Serializable
data class ListenCount(
    @SerialName("recording_mbid") val recordingId: String,
    /** Null if nobody has, or if ListenBrainz doesn't know the ID. */
    @SerialName("total_listen_count") val listens: Long?,
)

@Serializable
private data class Question(@SerialName("recording_mbids") val recordingIds: List<String>)

@Serializable
private data class TokenAnswer(
    val valid: Boolean,
    @SerialName("user_name") val userName: String? = null,
)

@Serializable private data class CountAnswer(val payload: Count) {
    @Serializable data class Count(val count: Long)
}

/** The server doesn't want to answer this, and asking again won't change that. */
class RefusedException(val code: Int, answer: String) :
    Exception("ListenBrainz answered $code: ${answer.take(500)}")

/**
 * Asks listenbrainz.org, by its rules: one request per second at most, and a name that says who asks.
 * https://listenbrainz.readthedocs.io/en/latest/users/api/index.html
 */
class ListenBrainz(val version: String) {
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
        json.decodeFromString(
            ask("popularity/recording", json.encodeToString(Question(recordingIds)))
        )

    /**
     * The name of the account that a [token] belongs to, or null if it belongs to none. Throws like
     * [listenCounts].
     */
    suspend fun userName(token: String): String? =
        json.decodeFromString<TokenAnswer>(ask("validate-token", null, token)).let { answer ->
            answer.userName.takeIf { answer.valid }
        }

    /** How many plays an account has. Everybody may ask that. Throws like [listenCounts]. */
    suspend fun playCount(userName: String): Long =
        json
            .decodeFromString<CountAnswer>(ask("user/${Uri.encode(userName)}/listen-count", null))
            .payload
            .count

    /**
     * Adds up to [MAX_LISTENS] to the account. Those that are there already aren't added again. The
     * server refuses all of them if one is wrong. Returns its answer. Throws like [listenCounts].
     */
    suspend fun submit(token: String, listens: List<JsonObject>): String {
        val submission = buildJsonObject {
            put("listen_type", if (listens.size == 1) "single" else "import")
            putJsonArray("payload") { listens.forEach(::add) }
        }
        return ask("submit-listens", "$submission", token)
    }

    /** Makes a recording a loved one, or an ordinary one again. Throws like [listenCounts]. */
    suspend fun setLoved(token: String, recordingId: String, isLoved: Boolean) {
        val feedback = buildJsonObject {
            put("recording_mbid", recordingId)
            put("score", if (isLoved) 1 else 0)
        }
        ask("feedback/recording-feedback", "$feedback", token)
    }

    /** Posts the [question], if there is one. */
    private suspend fun ask(path: String, question: String?, token: String? = null): String =
        turn.withLock {
            lastAnswer?.let { delay(PAUSE - it.elapsedNow()) }
            try {
                runInterruptible(Dispatchers.IO) { request(path, question, token) }
            } catch (e: IOException) {
                // Canceling interrupts the thread, which can look like a broken connection.
                currentCoroutineContext().ensureActive()
                throw e
            } finally {
                lastAnswer = TimeSource.Monotonic.markNow()
            }
        }

    private fun request(path: String, question: String?, token: String?): String {
        val connection = URL("$server/1/$path").openConnection() as HttpURLConnection
        try {
            // The token is for this server only.
            connection.instanceFollowRedirects = false
            connection.setRequestProperty("User-Agent", userAgent)
            if (token != null) connection.setRequestProperty("Authorization", "Token $token")
            connection.connectTimeout = TIMEOUT
            connection.readTimeout = TIMEOUT
            if (question != null) {
                connection.setRequestProperty("Content-Type", "application/json")
                connection.doOutput = true
                connection.outputStream.use { it.write(question.toByteArray()) }
            }
            return when (val code = connection.responseCode) {
                HttpURLConnection.HTTP_OK ->
                    connection.inputStream.bufferedReader().use { it.readText() }
                TOO_MANY_REQUESTS,
                in 500..599 -> throw IOException("ListenBrainz answered $code")
                else -> {
                    val answer =
                        connection.errorStream?.bufferedReader()?.use { it.readText() }.orEmpty()
                    // It ends up in the log, where the token must never be.
                    throw RefusedException(
                        code,
                        if (token == null) answer else answer.replace(token, "(token)"),
                    )
                }
            }
        } finally {
            connection.disconnect()
        }
    }

    companion object {
        /** The server refuses more. */
        const val MAX_IDS = 1000
        /** The server takes 1000, but a request that fails has to be sent again as a whole. */
        const val MAX_LISTENS = 200
        private const val TOO_MANY_REQUESTS = 429
        private val PAUSE = 1.seconds + 100.milliseconds
        private val TIMEOUT = 30.seconds.inWholeMilliseconds.toInt()
    }
}
