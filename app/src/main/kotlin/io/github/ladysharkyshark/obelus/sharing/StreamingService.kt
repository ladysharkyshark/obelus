package io.github.ladysharkyshark.obelus.sharing

import java.net.URI
import java.net.URLEncoder

/** Where music can be streamed, by how many people use it. [search] is null if no address is known. */
enum class StreamingService(
    val label: String,
    private val hosts: List<String>,
    private val search: String? = null,
) {
    Spotify("Spotify", listOf("open.spotify.com"), "https://open.spotify.com/search/"),
    AppleMusic("Apple Music", listOf("music.apple.com"), "https://music.apple.com/us/search?term="),
    YouTubeMusic(
        "YouTube Music",
        listOf("music.youtube.com"),
        "https://music.youtube.com/search?q=",
    ),
    YouTube("YouTube", listOf("youtube.com", "youtu.be")),
    AmazonMusic("Amazon Music", listOf("music.amazon.com")),
    Deezer("Deezer", listOf("deezer.com"), "https://www.deezer.com/search/"),
    Tidal("Tidal", listOf("tidal.com"), "https://tidal.com/search?q="),
    Qobuz("Qobuz", listOf("qobuz.com")),
    SoundCloud("SoundCloud", listOf("soundcloud.com")),
    Bandcamp("Bandcamp", listOf("bandcamp.com"), "https://bandcamp.com/search?q=");

    /** A page that finds these [words] there. */
    fun searchFor(words: String): String? =
        search?.plus(URLEncoder.encode(words, "UTF-8").replace("+", "%20"))

    companion object {
        fun of(address: String): StreamingService? {
            val host = runCatching { URI(address).host }.getOrNull() ?: return null
            // YouTube Music comes before YouTube, whose host is part of its own.
            return entries.find { service ->
                service.hosts.any { host == it || host.endsWith(".$it") }
            }
        }
    }
}
