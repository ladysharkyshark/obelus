package io.github.ladysharkyshark.obelus.sharing

import io.github.ladysharkyshark.obelus.library.Album
import io.github.ladysharkyshark.obelus.library.Song
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import kotlin.math.abs
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * Asks Deezer and Apple for links by the codes that labels give to songs and albums. Neither needs an
 * account. All functions return null if nothing was found, and throw an [IOException] if there is no
 * answer. https://developers.deezer.com/api and https://performance-partners.apple.com/search-api
 */
class Catalogs(version: String) {
    /** Tests use servers of their own. */
    @Volatile var deezer = "https://api.deezer.com"
    @Volatile var apple = "https://itunes.apple.com"

    private val userAgent = "Obelus/$version ( https://github.com/ladysharkyshark/obelus )"
    private val json = Json { ignoreUnknownKeys = true }

    suspend fun deezerSong(isrc: String): String? = askDeezer("track/isrc:$isrc")

    suspend fun deezerAlbum(barcode: String): String? = askDeezer("album/upc:$barcode")

    private suspend fun askDeezer(request: String): String? {
        val answer = json.decodeFromString<DeezerAnswer>(get("$deezer/$request"))
        // It says "200 OK" to everything.
        if (answer.error != null && answer.error.code != DEEZER_NOTHING_FOUND) {
            throw IOException("Deezer answered ${answer.error.code}")
        }
        return answer.link
    }

    suspend fun appleAlbum(barcode: String, album: Album): String? {
        val items = askApple(barcode)
        return items.editionsOf(album).firstOrNull()?.collectionViewUrl?.clean()
    }

    /** Apple only finds albums by their codes, so this looks for the song on this one. */
    suspend fun appleSong(barcode: String, album: Album, song: Song): String? {
        val items = askApple(barcode)
        val similar =
            items.editionsOf(album).flatMap { edition ->
                items.filter {
                    it.kind == "song" &&
                        it.collectionId == edition.collectionId &&
                        abs(it.trackTimeMillis - song.durationMs) <= MAX_DIFFERENCE
                }
            }
        val found =
            similar.find { it.trackName.simplified() == song.title.simplified() }
                ?: similar.find { it.discNumber == song.disc && it.trackNumber == song.track }
        return found?.trackViewUrl?.clean()
    }

    /** The album with this code and all its other editions, and their songs. */
    private suspend fun askApple(barcode: String): List<AppleItem> {
        val country = Locale.getDefault().country.ifEmpty { "US" }
        val address = "$apple/lookup?upc=$barcode&entity=song&limit=200&country=$country"
        return json.decodeFromString<AppleAnswer>(get(address)).results
    }

    private suspend fun get(address: String): String =
        runInterruptible(Dispatchers.IO) {
            val connection = URL(address).openConnection() as HttpURLConnection
            try {
                connection.setRequestProperty("User-Agent", userAgent)
                connection.connectTimeout = TIMEOUT
                connection.readTimeout = TIMEOUT
                val code = connection.responseCode
                if (code != HttpURLConnection.HTTP_OK) {
                    throw IOException("${connection.url.host} answered $code")
                }
                connection.inputStream.bufferedReader().use { it.readText() }
            } finally {
                connection.disconnect()
            }
        }

    private companion object {
        const val DEEZER_NOTHING_FOUND = 800
        /** Editions of the same recording differ by a moment of silence. In milliseconds. */
        const val MAX_DIFFERENCE = 3_000
        val TIMEOUT = 10.seconds.inWholeMilliseconds.toInt()
    }
}

@Serializable
private data class DeezerAnswer(val link: String? = null, val error: Error? = null) {
    @Serializable data class Error(val code: Int = 0)
}

@Serializable private data class AppleAnswer(val results: List<AppleItem> = emptyList())

@Serializable
private data class AppleItem(
    val wrapperType: String = "",
    val kind: String = "",
    val collectionId: Long = 0,
    val collectionName: String = "",
    val collectionViewUrl: String? = null,
    /** How many songs the album has. */
    val trackCount: Int = 0,
    val trackViewUrl: String? = null,
    val trackName: String = "",
    val discNumber: Int = 0,
    val trackNumber: Int = 0,
    val trackTimeMillis: Long = 0,
)

/**
 * The most similar one first. Leaves out albums with another title, because codes such as 0000000000000
 * belong to many.
 */
private fun List<AppleItem>.editionsOf(album: Album): List<AppleItem> {
    val title = album.title.simplified()
    return filter {
            val other = it.collectionName.simplified()
            it.wrapperType == "collection" && (other.startsWith(title) || title.startsWith(other))
        }
        .sortedWith(
            compareBy(
                { it.collectionName.simplified() != title },
                { abs(it.trackCount - album.songCount) },
            )
        )
}

/** Without the note about where the link came from. */
private fun String.clean() = replace(Regex("[?&]uo=\\d+$"), "")

/** Only letters and digits, unless there are none, as in "†††". */
private fun String.simplified() = filter { it.isLetterOrDigit() }.ifEmpty { this }.lowercase()
