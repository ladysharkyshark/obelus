package io.github.ladysharkyshark.obelus.listenbrainz

import androidx.room3.Room
import androidx.sqlite.driver.AndroidSQLiteDriver
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.ladysharkyshark.obelus.library.Album
import io.github.ladysharkyshark.obelus.library.LibraryDatabase
import io.github.ladysharkyshark.obelus.library.ScannedAlbum
import io.github.ladysharkyshark.obelus.library.Song
import io.github.ladysharkyshark.obelus.library.SongArtist
import java.io.IOException
import kotlin.time.Duration.Companion.days
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Asks a server on the phone itself, never the real one. */
@RunWith(AndroidJUnit4::class)
class PopularityFinderTest {
    private val database =
        Room.inMemoryDatabaseBuilder<LibraryDatabase>(
                InstrumentationRegistry.getInstrumentation().targetContext
            )
            .setDriver(AndroidSQLiteDriver())
            .build()
    private val isAllowed = MutableStateFlow(true)
    private var server = FakeListenBrainz()

    @After
    fun close() {
        server.close()
        database.close()
    }

    @Test
    fun findsTheMostPopularSongsOfAnArtist() = runBlocking {
        serve(FakeListenBrainz(mapOf(id(1) to 10, id(2) to 3_000_000_000, id(3) to 20, id(5) to 99)))
        store(
            album("/new", "2020", listOf(id(1), id(2), id(4), null)),
            album("/old", "2010", listOf(id(2))),
            album("/undated", "", listOf(id(2))),
            // By others, with the artist as a guest.
            album("/older, not their own", "2000", listOf(id(2), id(3))),
            album("/by others", "2000", listOf(id(5)), artist = "other"),
        )
        finder().update()

        val own = listOf("/new", "/old", "/undated")
        val songs = database.popularity().popularSongs(listOf("artist"), own, limit = 5).first()
        assertEquals(
            listOf("/old/0" to 3_000_000_000, "/older, not their own/1" to 20L, "/new/0" to 10L),
            songs.map { it.song.path to it.listens },
        )
        val top = database.popularity().popularSongs(listOf("artist"), own, limit = 1).first()
        assertEquals(songs.take(1), top)
    }

    @Test
    fun asksForManyAtOnceButNotTooOften() = runBlocking {
        serve(FakeListenBrainz())
        // The server would refuse everything because of the last one.
        store(album("/a", "2020", List(1200) { id(it) } + "not an ID"))
        finder().update()

        assertEquals(listOf(1000, 200), server.requests.map { it.recordingIds.size })
        assertEquals("POST /1/popularity/recording HTTP/1.1", server.requests[0].line)
        val (first, second) = server.requests
        assertTrue("a second apart", second.time - first.time >= 1000)
        val name = "Obelus/1.2 ( https://github.com/ladysharkyshark/obelus )"
        assertEquals(listOf(name, name), server.requests.map { it.userAgent })
    }

    @Test
    fun asksAgainAfterAMonth() = runBlocking {
        serve(FakeListenBrainz(mapOf(id(1) to 10)))
        store(album("/a", "2020", listOf(id(1), id(2))))
        val finder = finder()
        finder.update(now = 0)
        finder.update(now = 29.days.inWholeMilliseconds)
        assertEquals(1, server.requests.size)

        // Reading the album again doesn't forget the answers.
        store(album("/a", "2020", listOf(id(1), id(2), id(3))))
        finder.update(now = 29.days.inWholeMilliseconds)
        assertEquals("only what is new", listOf(id(3)), server.requests[1].recordingIds)

        finder.update(now = 31.days.inWholeMilliseconds)
        assertEquals(listOf(id(1), id(2)), server.requests[2].recordingIds)
    }

    @Test
    fun staysOfflineUnlessAllowed() = runBlocking {
        serve(FakeListenBrainz())
        store(album("/a", "2020", List(1200) { id(it) }))
        isAllowed.value = false
        finder().update()
        assertEquals(0, server.requests.size)

        // Also when that changes while it is asking.
        isAllowed.value = true
        server.onRequest = { isAllowed.value = false }
        finder().update()
        assertEquals(1, server.requests.size)
    }

    @Test
    fun keepsWhatItHasWhenTheServerStopsAnswering() = runBlocking {
        serve(FakeListenBrainz())
        store(album("/a", "2020", List(1200) { id(it) }))
        server.onRequest = { if (server.requests.size == 2) server.status = 429 }
        assertThrows("again later", IOException::class.java) {
            runBlocking { finder().update() }
        }
        server.onRequest = {}
        server.status = 401
        assertThrows("not again", RefusedException::class.java) {
            runBlocking { finder().update() }
        }
        server.status = 200
        finder().update()
        assertEquals(listOf(1000, 200, 200, 200), server.requests.map { it.recordingIds.size })
    }

    private fun serve(server: FakeListenBrainz) {
        this.server.close()
        this.server = server
    }

    private fun finder() =
        PopularityFinder(
            database.popularity(),
            ListenBrainz("1.2").also { it.server = server.url },
            isAllowed,
        )

    private fun id(number: Int) = "00000000-0000-4000-8000-%012d".format(number)

    private suspend fun store(vararg albums: ScannedAlbum) =
        database.library().store(albums.toList())

    /** Has a song for each of the [recordings], all performed by [artist]. */
    private fun album(
        folder: String,
        date: String,
        recordings: List<String?>,
        artist: String = "artist",
    ): ScannedAlbum {
        val songs =
            recordings.mapIndexed { index, recording ->
                Song(
                    path = "$folder/$index",
                    albumFolder = folder,
                    size = 1,
                    modified = 1,
                    format = "OPUS",
                    key = "$folder/$index",
                    title = "Song",
                    artist = artist,
                    album = folder,
                    albumArtist = artist,
                    disc = 1,
                    track = index + 1,
                    durationMs = 4000,
                    artwork = null,
                    hasLyrics = false,
                    lyricsFile = null,
                    recordingId = recording,
                    trackGain = null,
                    trackPeak = null,
                    albumGain = null,
                    albumPeak = null,
                    r128TrackGain = null,
                    r128AlbumGain = null,
                )
            }
        return ScannedAlbum(
            album =
                Album(
                    folder = folder,
                    fingerprint = 0,
                    title = folder,
                    artist = artist,
                    artistKey = artist,
                    artistSort = artist,
                    date = date,
                    artwork = null,
                    songCount = songs.size,
                    durationMs = 4000,
                    addedAt = 0,
                    releaseId = null,
                    releaseGroupId = null,
                ),
            songs = songs,
            albumArtists = emptyList(),
            artists = songs.map { SongArtist(it.path, artist, artist) },
            genres = emptyList(),
            findings = emptyList(),
        )
    }
}
