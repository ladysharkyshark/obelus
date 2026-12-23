package io.github.ladysharkyshark.obelus.listenbrainz

import java.io.Closeable
import java.net.InetAddress
import java.net.ServerSocket
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.concurrent.thread
import org.json.JSONArray
import org.json.JSONObject

/** Answers like ListenBrainz does, but only knows the [listens] it was given, by recording. */
class FakeListenBrainz(private val listens: Map<String, Long> = emptyMap()) : Closeable {
    class Request(
        val line: String,
        val userAgent: String?,
        val recordingIds: List<String>,
        val time: Long,
    )

    // Android's own name for the loopback address is the IPv6 one.
    private val socket = ServerSocket(0, 10, InetAddress.getByName("127.0.0.1"))
    val url = "http://127.0.0.1:${socket.localPort}"
    val requests = CopyOnWriteArrayList<Request>()

    /** Anything but 200 comes without an answer. */
    @Volatile var status = 200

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
            // The question is only ASCII, so characters are bytes.
            val input = connection.getInputStream().bufferedReader()
            val line = input.readLine()
            val headers =
                generateSequence { input.readLine().ifEmpty { null } }
                    .associate { it.substringBefore(": ").lowercase() to it.substringAfter(": ") }
            val length = headers.getValue("content-length").toInt()
            val question = String(CharArray(length) { input.read().toChar() })
            val ids = JSONObject(question).getJSONArray("recording_mbids")
            val request =
                Request(
                    line = line,
                    userAgent = headers["user-agent"],
                    recordingIds = List(ids.length()) { ids.getString(it) },
                    time = time,
                )
            requests += request
            onRequest()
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
            val body = (if (status == 200) "$answer" else "{}").toByteArray()
            connection.getOutputStream().run {
                write("HTTP/1.1 $status Status\r\nContent-Length: ${body.size}\r\n".toByteArray())
                write("Connection: close\r\n\r\n".toByteArray())
                write(body)
                flush()
            }
        }
    }

    override fun close() = socket.close()
}
