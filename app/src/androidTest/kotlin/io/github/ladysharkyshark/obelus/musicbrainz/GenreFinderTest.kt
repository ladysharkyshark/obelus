package io.github.ladysharkyshark.obelus.musicbrainz

import androidx.room3.Room
import androidx.sqlite.driver.AndroidSQLiteDriver
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.ladysharkyshark.obelus.library.Album
import io.github.ladysharkyshark.obelus.library.GenreLookupCounts
import io.github.ladysharkyshark.obelus.library.LibraryDatabase
import io.github.ladysharkyshark.obelus.library.ScannedAlbum
import io.github.ladysharkyshark.obelus.library.Song
import io.github.ladysharkyshark.obelus.library.SongGenre
import java.io.IOException
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Asks a server on the phone itself, never the real one. */
@RunWith(AndroidJUnit4::class)
class GenreFinderTest {
    private val database =
        Room.inMemoryDatabaseBuilder<LibraryDatabase>(
                InstrumentationRegistry.getInstrumentation().targetContext
            )
            .setDriver(AndroidSQLiteDriver())
            .build()
    private val isAllowed = MutableStateFlow(true)
    private var server = FakeMusicBrainz()

    @After
    fun close() {
        server.close()
        database.close()
    }

    @Test
    fun findsGenresOfAlbumsOrElseOfTheirArtists() = runBlocking {
        serve(
            FakeMusicBrainz(
                releaseGroups =
                    listOf(
                        FakeMusicBrainz.Entry(
                            id(1),
                            mapOf("seen live" to 9, "dream pop" to 2, "shoegaze" to 5, "noise" to -1),
                        ),
                        // Known, but nobody has tagged it.
                        FakeMusicBrainz.Entry(id(2), emptyMap()),
                        FakeMusicBrainz.Entry(id(90), mapOf("idm" to 1), releases = listOf(id(3))),
                    ),
                artists = listOf(FakeMusicBrainz.Entry(id(52), mapOf("witch house" to 3))),
            )
        )
        store(
            album("/group", releaseGroupId = id(1)),
            album("/artist", releaseGroupId = id(2), artistKey = id(52)),
            album("/release", releaseId = id(3)),
            album("/no id"),
        )
        finder().findMissing()

        assertEquals(listOf("Shoegaze", "Dream Pop"), genres("/group"))
        assertEquals(listOf("Witch House"), genres("/artist"))
        assertEquals(listOf("IDM"), genres("/release"))
        assertEquals(emptyList<String>(), genres("/no id"))
        assertEquals(GenreLookupCounts(3, 3, 3), database.genres().counts().first())
        assertEquals(listOf("release-group", "artist"), server.requests.map { it.entity })
        // Only for the album that is still without genres.
        assertEquals("arid:(${id(52)})", server.requests[1].query)
    }

    @Test
    fun tagsGoBeforeWhatWasFound() = runBlocking {
        serve(FakeMusicBrainz(listOf(FakeMusicBrainz.Entry(id(1), mapOf("pop" to 1)))))
        store(
            album("/tagged", releaseGroupId = id(1), genre = "Rock"),
            album("/untagged", releaseGroupId = id(1)),
        )
        finder().findMissing()
        assertEquals(listOf("Rock"), genres("/tagged"))
        assertEquals(listOf("Pop"), genres("/untagged"))

        // Reading an album again doesn't forget its genres, and new tags replace them.
        store(album("/untagged", releaseGroupId = id(1)))
        assertEquals(listOf("Pop"), genres("/untagged"))
        store(album("/untagged", releaseGroupId = id(1), genre = "Jazz"))
        assertEquals(listOf("Jazz"), genres("/untagged"))
    }

    @Test
    fun asksForManyAtOnceButNotTooOften() = runBlocking {
        serve(FakeMusicBrainz())
        store(*Array(120) { album("/$it", releaseGroupId = id(it)) })
        finder().findMissing()

        assertEquals("120 albums, 50 at a time", 3, server.requests.size)
        for ((request, next) in server.requests.zipWithNext()) {
            assertTrue("a second apart", next.time - request.time >= 1000)
        }
        val name = Regex("""Obelus/1\.2 \( https://github\.com/ladysharkyshark/obelus \)""")
        assertTrue(server.requests.all { name.matches(it.userAgent.orEmpty()) })
    }

    @Test
    fun asksOnlyOnceAndAgainMonthsLater() = runBlocking {
        serve(FakeMusicBrainz(listOf(FakeMusicBrainz.Entry(id(1), mapOf("pop" to 1)))))
        store(album("/found", releaseGroupId = id(1)), album("/unknown", releaseGroupId = id(2)))
        val finder = finder()
        finder.findMissing(now = 0)
        finder.findMissing(now = 89.days.inWholeMilliseconds)
        assertEquals(1, server.requests.size)

        finder.findMissing(now = 91.days.inWholeMilliseconds)
        assertEquals(2, server.requests.size)
        assertFalse("only what wasn't found", id(1) in server.requests[1].query)

        database.genres().forgetFailures()
        finder.findMissing(now = 92.days.inWholeMilliseconds)
        assertEquals("asked to", 3, server.requests.size)
        assertEquals(listOf("Pop"), genres("/found"))
    }

    @Test
    fun staysOfflineUnlessAllowed() = runBlocking {
        serve(FakeMusicBrainz())
        store(*Array(60) { album("/$it", releaseGroupId = id(it)) })
        isAllowed.value = false
        finder().findMissing()
        assertEquals(0, server.requests.size)

        // Also when that changes while it is asking.
        isAllowed.value = true
        server.onRequest = { isAllowed.value = false }
        finder().findMissing()
        assertEquals(1, server.requests.size)
    }

    @Test
    fun goesOnAfterTheServerWasBusy() = runBlocking {
        serve(FakeMusicBrainz(List(60) { FakeMusicBrainz.Entry(id(it), mapOf("pop" to 1)) }))
        store(*Array(60) { album("/$it", releaseGroupId = id(it)) })
        server.onRequest = { server.isBusy = server.requests.size >= 2 }
        assertThrows(IOException::class.java) { runBlocking { finder().findMissing() } }
        assertEquals("once, and then six times", 7, server.requests.size)
        assertEquals(GenreLookupCounts(60, 50, 50), database.genres().counts().first())

        server.onRequest = { server.isBusy = false }
        finder().findMissing()
        val rest = Regex("[0-9]{12}").findAll(server.requests[7].query).map { it.value }.toSet()
        assertEquals("only those", 10, rest.size)
        assertEquals(GenreLookupCounts(60, 60, 60), database.genres().counts().first())
    }

    @Test
    fun asksABusyServerAgain() = runBlocking {
        serve(FakeMusicBrainz(listOf(FakeMusicBrainz.Entry(id(1), mapOf("pop" to 1)))))
        store(album("/album", releaseGroupId = id(1)))
        server.onRequest = { server.isBusy = server.requests.size < 3 }
        finder().findMissing()
        assertEquals(3, server.requests.size)
        assertEquals(listOf("Pop"), genres("/album"))
    }

    @Test
    fun stopsAskingABusyServerOnceNotAllowed() = runBlocking {
        serve(FakeMusicBrainz())
        store(album("/album", releaseGroupId = id(1)))
        server.isBusy = true
        server.onRequest = { isAllowed.value = false }
        finder().findMissing()
        assertEquals(1, server.requests.size)
        assertEquals(GenreLookupCounts(1, 0, 0), database.genres().counts().first())
    }

    private fun serve(server: FakeMusicBrainz) {
        this.server.close()
        this.server = server
    }

    private fun finder() =
        GenreFinder(
            database.genres(),
            MusicBrainz("1.2").also { it.server = server.url },
            isAllowed,
            firstWait = 1.milliseconds,
        )

    private suspend fun genres(folder: String) =
        database.library().genresOfAlbums(listOf(folder)).first().map { it.name }

    private fun id(number: Int) = "00000000-0000-4000-8000-%012d".format(number)

    private suspend fun store(vararg albums: ScannedAlbum) =
        database.library().store(albums.toList())

    private fun album(
        folder: String,
        releaseGroupId: String? = null,
        releaseId: String? = null,
        artistKey: String = "name:artist",
        genre: String? = null,
    ): ScannedAlbum {
        val path = "$folder/song"
        return ScannedAlbum(
            album =
                Album(
                    folder = folder,
                    fingerprint = 0,
                    title = folder,
                    artist = "Artist",
                    artistKey = artistKey,
                    artistSort = "Artist",
                    date = "2014",
                    artwork = null,
                    songCount = 1,
                    durationMs = 4000,
                    addedAt = 0,
                    releaseId = releaseId,
                    releaseGroupId = releaseGroupId,
                ),
            songs =
                listOf(
                    Song(
                        path = path,
                        albumFolder = folder,
                        size = 1,
                        modified = 1,
                        format = "OPUS",
                        key = path,
                        title = "Song",
                        artist = "Artist",
                        album = folder,
                        albumArtist = "Artist",
                        disc = 1,
                        track = 1,
                        durationMs = 4000,
                        artwork = null,
                        hasLyrics = false,
                        lyricsFile = null,
                        recordingId = null,
                        trackGain = null,
                        trackPeak = null,
                        albumGain = null,
                        albumPeak = null,
                        r128TrackGain = null,
                        r128AlbumGain = null,
                    )
                ),
            albumArtists = emptyList(),
            artists = emptyList(),
            genres = listOfNotNull(genre?.let { SongGenre(path, it.lowercase(), it) }),
            findings = emptyList(),
        )
    }
}
