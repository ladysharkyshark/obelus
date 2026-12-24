package io.github.ladysharkyshark.obelus.listenbrainz

import java.io.Closeable
import java.net.InetAddress
import java.net.ServerSocket
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.concurrent.thread
import org.json.JSONArray
import org.json.JSONObject

/**
 * Answers like ListenBrainz does, but only knows the [listens] it was given, by recording, and the
 * [accounts], by token.
 */
class FakeListenBrainz(
    private val listens: Map<String, Long> = emptyMap(),
    private val accounts: Map<String, String> = emptyMap(),
) : Closeable {
    class Request(
        val line: String,
        val userAgent: String?,
        val authorization: String?,
        /** Empty for a GET request. */
        val question: String,
        val time: Long,
    ) {
        val json by lazy { JSONObject(question) }
        val recordingIds: List<String>
            get() = json.getJSONArray("recording_mbids").let { ids -> List(ids.length(), ids::getString) }
    }

    // Android's own name for the loopback address is the IPv6 one.
    private val socket = ServerSocket(0, 10, InetAddress.getByName("127.0.0.1"))
    val url = "http://127.0.0.1:${socket.localPort}"
    val requests = CopyOnWriteArrayList<Request>()

    /** Anything but 200 comes with the [refusal]. */
    @Volatile var status = 200
    @Volatile var refusal = "{}"

    /** Like the real one, refuses all plays of a request if one of them has this title. */
    @Volatile var wrongTitle: String? = null

    /** The titles of all plays that were accepted. */
    val submitted = CopyOnWriteArrayList<String>()

    /** The recording and the score of each feedback. */
    val feedback = CopyOnWriteArrayList<Pair<String, Int>>()

    /** Called after each request, before the answer. */
    @Volatile var onRequest: () -> Unit = {}

    init {
        thread(isDaemon = true) {
            // Closing the socket ends the loop.
            runCatching { while (true) answerNext() }
        }
    }

    private fun answerNext() {
        socket.accept().use { connection ->
            val time = System.nanoTime() / 1_000_000
            // Characters are bytes at first, because that is how the length is counted.
            val input = connection.getInputStream().bufferedReader(Charsets.ISO_8859_1)
            val line = input.readLine()
            val headers =
                generateSequence { input.readLine().ifEmpty { null } }
                    .associate { it.substringBefore(": ").lowercase() to it.substringAfter(": ") }
            val length = headers["content-length"]?.toInt() ?: 0
            val question = String(CharArray(length) { input.read().toChar() })
            val request =
                Request(
                    line = line,
                    userAgent = headers["user-agent"],
                    authorization = headers["authorization"],
                    question = question.toByteArray(Charsets.ISO_8859_1).decodeToString(),
                    time = time,
                )
            requests += request
            onRequest()
            val (code, answer) = if (status == 200) answer(request) else status to refusal
            val body = answer.toByteArray()
            connection.getOutputStream().run {
                write("HTTP/1.1 $code Status\r\nContent-Length: ${body.size}\r\n".toByteArray())
                write("Connection: close\r\n\r\n".toByteArray())
                write(body)
                flush()
            }
        }
    }

    private fun answer(request: Request): Pair<Int, String> {
        val path = request.line.split(' ')[1]
        if (path == "/1/popularity/recording") {
            val answer = JSONArray()
            for (id in request.recordingIds) {
                val count = listens[id] ?: JSONObject.NULL
                answer.put(
                    JSONObject()
                        .put("recording_mbid", id)
                        .put("total_listen_count", count)
                        .put("total_user_count", count)
                )
            }
            return 200 to "$answer"
        }
        if (path.endsWith("/listen-count")) {
            return 200 to """{"payload": {"count": ${submitted.size}}}"""
        }
        val userName = accounts[request.authorization?.removePrefix("Token ")]
        if (path == "/1/validate-token") {
            val answer = JSONObject().put("code", 200).put("valid", userName != null)
            if (userName != null) answer.put("user_name", userName)
            return 200 to "$answer"
        }
        if (userName == null) return 401 to "{}"
        when (path) {
            "/1/submit-listens" -> {
                val payload = request.json.getJSONArray("payload")
                val titles =
                    List(payload.length()) {
                        payload
                            .getJSONObject(it)
                            .getJSONObject("track_metadata")
                            .getString("track_name")
                    }
                if (wrongTitle in titles) return 400 to "{}"
                submitted += titles
            }
            "/1/feedback/recording-feedback" ->
                feedback += request.json.getString("recording_mbid") to request.json.getInt("score")
            else -> return 404 to "{}"
        }
        return 200 to """{"status": "ok"}"""
    }

    override fun close() = socket.close()
}
