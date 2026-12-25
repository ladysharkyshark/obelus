package io.github.ladysharkyshark.obelus.sharing

import com.sun.net.httpserver.HttpServer
import io.github.ladysharkyshark.obelus.library.Album
import io.github.ladysharkyshark.obelus.library.Song
import io.github.ladysharkyshark.obelus.musicbrainz.MusicBrainz
import io.github.ladysharkyshark.obelus.musicbrainz.ServerBusyException
import java.net.InetSocketAddress
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** One server here plays MusicBrainz, Deezer and Apple. */
class LinkFinderTest {
    @get:Rule val folder = TemporaryFolder()

    /** By the part of the address that has to match. Everything else is "404 Not Found". */
    private val answers = mutableMapOf<String, String>()
    private val requests = CopyOnWriteArrayList<String>()
    @Volatile private var timesBusy = 0
    private val server =
        HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
            createContext("/") { exchange ->
                val request = exchange.requestURI.toString()
                requests += request
                val answer = answers.entries.find { it.key in request }?.value
                val status = if (timesBusy-- > 0) 503 else if (answer == null) 404 else 200
                val body = answer.orEmpty().toByteArray()
                exchange.sendResponseHeaders(status, if (body.isEmpty()) -1 else body.size.toLong())
                exchange.responseBody.use { it.write(body) }
            }
            start()
        }
    private val url = "http://127.0.0.1:${server.address.port}"
    private val mayAskMusicBrainz = MutableStateFlow(true)
    private val mayAskDeezer = MutableStateFlow(true)
    private val mayAskApple = MutableStateFlow(true)

    @After fun close() = server.stop(0)

    @Test
    fun ownReleaseGoesFirstAndOthersFillTheGaps() {
        answers["release?release-group=$GROUP"] =
            releases(
                release(OTHER, "1", stream("https://open.spotify.com/album/other"), stream("https://tidal.com/album/2")),
                release(
                    RELEASE,
                    "2",
                    stream("https://open.spotify.com/album/own"),
                    stream("https://www.deezer.com/album/1"),
                    stream("https://music.apple.com/us/album/1"),
                ),
            )
        assertEquals(
            mapOf(
                StreamingService.Spotify to "https://open.spotify.com/album/own",
                StreamingService.Deezer to "https://www.deezer.com/album/1",
                StreamingService.AppleMusic to "https://music.apple.com/us/album/1",
                StreamingService.Tidal to "https://tidal.com/album/2",
            ),
            linksOf(album),
        )
        // Nothing is missing, and it is remembered.
        assertEquals(4, linksOf(album).size)
        assertEquals(1, requests.size)
    }

    @Test
    fun onlyLinksThatStreamCount() {
        answers["release?release-group=$GROUP"] =
            releases(
                release(
                    RELEASE,
                    null,
                    link("purchase for download", "https://music.apple.com/us/album/1"),
                    link("purchase for download", "https://someone.bandcamp.com/album/1"),
                    link("discogs", "https://www.discogs.com/release/1"),
                    stream("https://music.youtube.com/playlist?list=1"),
                    """{"type":"streaming","ended":true,"url":{"resource":"https://tidal.com/album/1"}}""",
                )
            )
        assertEquals(
            setOf(StreamingService.Bandcamp, StreamingService.YouTubeMusic),
            linksOf(album).keys,
        )
    }

    @Test
    fun asksDeezerAndAppleForMissingLinksOfAlbums() {
        answers["release?release-group=$GROUP"] =
            releases(release(OTHER, "[none]"), release(OTHER, "0000000000000"), release(RELEASE, "222"))
        answers["album/upc:222"] = """{"error":{"type":"DataException","code":800}}"""
        answers["album/upc:0000000000000"] = """{"link":"https://www.deezer.com/album/5"}"""
        // Many albums have this one, so it says nothing.
        answers["lookup?upc=0000000000000"] = apple(collection(1, "Other"), collection(2, "Another"))
        // Apple also returns the other editions.
        answers["lookup?upc=222"] =
            apple(collection(4, "Album (Deluxe)", 20), collection(5, "Album", 9), collection(3))
        assertEquals(
            mapOf(
                StreamingService.Deezer to "https://www.deezer.com/album/5",
                StreamingService.AppleMusic to "https://music.apple.com/us/album/x/3",
            ),
            linksOf(album),
        )
    }

    @Test
    fun aCodeOfOtherAlbumsFindsNothing() {
        answers["release?release-group=$GROUP"] = releases(release(RELEASE, "0000000000000"))
        answers["album/upc"] = """{"error":{"code":800}}"""
        answers["lookup?upc"] = apple(collection(1, "Other"), collection(2, "Another"))
        assertEquals(emptyMap<StreamingService, String>(), linksOf(album))
        val before = requests.size
        linksOf(album)
        assertEquals("that nothing was found is remembered too", before, requests.size)
    }

    @Test
    fun findsSongsAtDeezerByTheirCodeAndAtAppleOnTheirAlbum() {
        answers["recording/$RECORDING"] =
            """{"isrcs":["AAA","BBB"],"relations":[${stream("https://open.spotify.com/track/1")}]}"""
        answers["release?release-group=$GROUP"] = releases(release(RELEASE, "222"))
        answers["track/isrc:AAA"] = """{"error":{"code":800}}"""
        answers["track/isrc:BBB"] = """{"link":"https://www.deezer.com/track/1"}"""
        answers["lookup?upc=222"] =
            apple(
                collection(3),
                track(1, "Another Song", 200_000),
                // The same title, but a longer version.
                track(2, "It’s a Song", 300_000),
                track(9, "Its A Song", 201_000),
            )
        assertEquals(
            listOf(
                setOf(StreamingService.Spotify),
                setOf(StreamingService.Spotify, StreamingService.Deezer),
                setOf(StreamingService.Spotify, StreamingService.Deezer, StreamingService.AppleMusic),
            ),
            runBlocking { finder().ofSong(song, album).toList() }.map { it.keys },
        )
        assertEquals(
            "https://music.apple.com/us/album/x/3?i=9",
            runBlocking { finder().ofSong(song, album).toList() }
                .last()[StreamingService.AppleMusic],
        )
    }

    @Test
    fun everySwitchKeepsItsServerFromBeingAsked() {
        answers["release?release-group=$GROUP"] = releases(release(RELEASE, "222"))
        answers["album/upc:222"] = """{"link":"https://www.deezer.com/album/5"}"""
        answers["lookup?upc=222"] = apple(collection(3))
        mayAskMusicBrainz.value = false
        assertTrue(runBlocking { finder().ofAlbum(album).toList() }.isEmpty())
        assertEquals(0, requests.size)

        mayAskMusicBrainz.value = true
        mayAskDeezer.value = false
        mayAskApple.value = false
        assertTrue(linksOf(album).isEmpty())
        assertEquals(1, requests.size)

        // Switching one on later has to work although MusicBrainz's answer is remembered.
        mayAskApple.value = true
        assertEquals(setOf(StreamingService.AppleMusic), linksOf(album).keys)
        assertEquals(2, requests.size)
    }

    @Test
    fun brokenCatalogsDontHideOtherLinks() {
        answers["release?release-group=$GROUP"] =
            releases(release(RELEASE, "222", stream("https://tidal.com/album/2")))
        answers["album/upc:222"] = "<html>Sign in to this network</html>"
        assertEquals(setOf(StreamingService.Tidal), linksOf(album).keys)
        // The failure isn't remembered.
        answers["album/upc:222"] = """{"link":"https://www.deezer.com/album/5"}"""
        assertEquals(setOf(StreamingService.Tidal, StreamingService.Deezer), linksOf(album).keys)
    }

    @Test
    fun asksABusyServerAgain() {
        answers["release?release-group=$GROUP"] =
            releases(release(RELEASE, null, stream("https://tidal.com/album/2")))
        timesBusy = 1
        assertEquals(setOf(StreamingService.Tidal), linksOf(album).keys)

        folder.root.listFiles()!!.forEach { it.delete() }
        timesBusy = 10
        assertThrows(ServerBusyException::class.java) { linksOf(album) }
    }

    @Test
    fun withoutIdsNobodyIsAsked() {
        val untagged = album.copy(releaseId = null, releaseGroupId = "../../settings")
        assertTrue(linksOf(untagged).isEmpty())
        val links = runBlocking { finder().ofSong(song.copy(recordingId = null), album).toList() }
        assertTrue(links.isEmpty())
        assertEquals(0, requests.size)
    }

    @Test
    fun searchesAreEncoded() {
        assertEquals(
            "https://open.spotify.com/search/%E2%80%A0%E2%80%A0%E2%80%A0%20A%26B%2FC",
            StreamingService.Spotify.searchFor("††† A&B/C"),
        )
    }

    private fun finder() =
        LinkFinder(
            MusicBrainz("test").also { it.server = url },
            Catalogs("test").also {
                it.deezer = url
                it.apple = url
            },
            mayAskMusicBrainz,
            mayAskDeezer,
            mayAskApple,
            folder.root,
            firstWait = 1.milliseconds,
        )

    private fun linksOf(album: Album): Links =
        runBlocking { finder().ofAlbum(album).toList() }.lastOrNull().orEmpty()

    private fun link(type: String, address: String) =
        """{"type":"$type","url":{"id":"1","resource":"$address"}}"""

    private fun stream(address: String) = link("free streaming", address)

    private fun release(id: String, barcode: String?, vararg links: String) =
        """{"id":"$id","barcode":${barcode?.let { "\"$it\"" }},"relations":${links.toList()}}"""

    private fun releases(vararg releases: String) = """{"releases":${releases.toList()}}"""

    private fun apple(vararg items: String) = """{"results":${items.toList()}}"""

    private fun collection(id: Int, title: String = "Album", songs: Int = 1) =
        """{"wrapperType":"collection","collectionId":$id,"collectionName":"$title","trackCount":$songs,"collectionViewUrl":"https://music.apple.com/us/album/x/$id?uo=4"}"""

    private fun track(number: Int, title: String, durationMs: Int) =
        """{"wrapperType":"track","kind":"song","collectionId":3,"trackName":"$title","discNumber":1,"trackNumber":$number,
            "trackTimeMillis":$durationMs,"trackViewUrl":"https://music.apple.com/us/album/x/3?i=$number&uo=4"}"""

    private companion object {
        const val GROUP = "00000000-0000-0000-0000-000000000001"
        const val RELEASE = "00000000-0000-0000-0000-000000000002"
        const val OTHER = "00000000-0000-0000-0000-000000000003"
        const val RECORDING = "00000000-0000-0000-0000-000000000004"

        val album =
            Album(
                folder = "/album",
                fingerprint = 0,
                title = "Album",
                artist = "Artist",
                artistKey = "artist",
                artistSort = "Artist",
                date = "2014",
                artwork = null,
                songCount = 1,
                durationMs = 200_000,
                addedAt = 0,
                releaseId = RELEASE,
                releaseGroupId = GROUP,
            )
        val song =
            Song(
                path = "/album/1.opus",
                albumFolder = "/album",
                size = 0,
                modified = 0,
                format = "opus",
                key = "1",
                title = "It's a Song",
                artist = "Artist",
                album = "Album",
                albumArtist = "Artist",
                disc = 1,
                track = 1,
                durationMs = 200_000,
                artwork = null,
                hasLyrics = false,
                lyricsFile = null,
                recordingId = RECORDING,
                trackGain = null,
                trackPeak = null,
                albumGain = null,
                albumPeak = null,
                r128TrackGain = null,
                r128AlbumGain = null,
            )
    }
}
