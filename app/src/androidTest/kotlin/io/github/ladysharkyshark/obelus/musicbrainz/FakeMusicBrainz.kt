package io.github.ladysharkyshark.obelus.musicbrainz

import java.io.Closeable
import java.net.InetAddress
import java.net.ServerSocket
import java.net.URLDecoder
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.concurrent.thread

/** Answers like MusicBrainz does, but only knows the [releaseGroups] and [artists] it was given. */
class FakeMusicBrainz(
    private val releaseGroups: List<Entry> = emptyList(),
    private val artists: List<Entry> = emptyList(),
    /** The answer to every request that isn't a search. */
    private val lookedUp: String = "{}",
) : Closeable {
    /** [releases] are the IDs of the releases in a release group. */
    class Entry(
        val id: String,
        val tags: Map<String, Int>,
        val releases: List<String> = emptyList(),
    )

    class Request(val entity: String, val query: String, val userAgent: String?, val time: Long)

    // Android's own name for the loopback address is the IPv6 one.
    private val socket = ServerSocket(0, 10, InetAddress.getByName("127.0.0.1"))
    val url = "http://127.0.0.1:${socket.localPort}"
    val requests = CopyOnWriteArrayList<Request>()

    /** Refuses requests while true. */
    @Volatile var isBusy = false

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
            val lines = connection.getInputStream().bufferedReader()
            // GET /ws/2/artist?fmt=json&limit=50&query=... HTTP/1.1
            val (path, parameters) = lines.readLine().split(' ')[1].split('?')
            val headers = generateSequence { lines.readLine().ifEmpty { null } }.toList()
            val query =
                parameters.split('&').find { it.startsWith("query=") }?.substringAfter('=').orEmpty()
            val request =
                Request(
                    entity = path.removePrefix("/ws/2/"),
                    query = URLDecoder.decode(query, "UTF-8"),
                    userAgent =
                        headers
                            .find { it.startsWith("User-Agent: ", ignoreCase = true) }
                            ?.substringAfter(": "),
                    time = time,
                )
            requests += request
            onRequest()
            val status = if (isBusy) "503 Service Unavailable" else "200 OK"
            val body = (if (isBusy) "{}" else answer(request)).toByteArray()
            connection.getOutputStream().run {
                write("HTTP/1.1 $status\r\nContent-Length: ${body.size}\r\n".toByteArray())
                write("Connection: close\r\n\r\n".toByteArray())
                write(body)
                flush()
            }
        }
    }

    private fun answer(request: Request): String {
        if (request.query.isEmpty()) return lookedUp
        val (name, entries) =
            if (request.entity == "artist") "artists" to artists
            else "release-groups" to releaseGroups
        val found =
            entries.filter { entry -> (entry.releases + entry.id).any { it in request.query } }
        val list =
            found.joinToString { entry ->
                val tags = entry.tags.map { """{"count":${it.value},"name":"${it.key}"}""" }
                val releases = entry.releases.map { """{"id":"$it","title":"Title"}""" }
                """{"id":"${entry.id}","score":100,"tags":$tags,"releases":$releases}"""
            }
        return """{"count":${found.size},"offset":0,"$name":[$list]}"""
    }

    override fun close() = socket.close()
}
