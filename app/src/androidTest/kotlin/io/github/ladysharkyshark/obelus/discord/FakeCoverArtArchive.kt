package io.github.ladysharkyshark.obelus.discord

import java.io.Closeable
import java.net.InetAddress
import java.net.ServerSocket
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.concurrent.thread

/** Answers like the Cover Art Archive does, but only has covers at these [paths]. */
class FakeCoverArtArchive(private vararg val paths: String) : Closeable {
    // Android's own name for the loopback address is the IPv6 one.
    private val socket = ServerSocket(0, 10, InetAddress.getByName("127.0.0.1"))
    val url = "http://127.0.0.1:${socket.localPort}"
    /** Such as "HEAD /release/…". */
    val requests = CopyOnWriteArrayList<String>()

    init {
        thread(isDaemon = true) {
            // Closing the socket ends the loop.
            runCatching { while (true) answerNext() }
        }
    }

    private fun answerNext() {
        socket.accept().use { connection ->
            val input = connection.getInputStream().bufferedReader()
            val request = input.readLine().substringBeforeLast(' ')
            while (input.readLine().isNotEmpty()) Unit
            requests += request
            val answer =
                if (request.substringAfter(' ') in paths) {
                    // Nothing should follow it.
                    "307 Temporary Redirect\r\nLocation: http://127.0.0.1:1/cover.jpg"
                } else {
                    "404 Not Found"
                }
            connection.getOutputStream().run {
                write("HTTP/1.1 $answer\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".toByteArray())
                flush()
            }
        }
    }

    override fun close() = socket.close()
}
