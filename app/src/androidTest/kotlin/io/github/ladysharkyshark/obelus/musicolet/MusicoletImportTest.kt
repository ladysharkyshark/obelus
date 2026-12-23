package io.github.ladysharkyshark.obelus.musicolet

import android.os.Environment
import androidx.room3.Room
import androidx.sqlite.driver.AndroidSQLiteDriver
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.ladysharkyshark.obelus.library.Album
import io.github.ladysharkyshark.obelus.library.ImportedMonth
import io.github.ladysharkyshark.obelus.library.ImportedPlays
import io.github.ladysharkyshark.obelus.library.ImportedTotal
import io.github.ladysharkyshark.obelus.library.LibraryDatabase
import io.github.ladysharkyshark.obelus.library.Play
import io.github.ladysharkyshark.obelus.library.ScannedAlbum
import io.github.ladysharkyshark.obelus.library.Song
import io.github.ladysharkyshark.obelus.library.SongGenre
import java.io.File
import java.io.IOException
import java.time.LocalDateTime
import java.time.ZoneOffset
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** What Musicolet counted arrives complete, once, and at the right songs. */
@RunWith(AndroidJUnit4::class)
class MusicoletImportTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val temporary = File(context.cacheDir, "musicolet-test")
    private val storage = Environment.getExternalStorageDirectory().path
    private val database =
        Room.inMemoryDatabaseBuilder<LibraryDatabase>(context)
            .setDriver(AndroidSQLiteDriver())
            .build()

    private val lastPlayed =
        LocalDateTime.of(2026, 12, 20, 12, 0).toInstant(ZoneOffset.UTC).toEpochMilli()

    private val crosses = song("Music/Crosses/1.ogg", "†", key = "id 1", artist = "†††")
    private val untagged = song("Music/Crosses/2.ogg", "Second", key = null)

    private val firstSong = old("Music/Crosses/1.ogg", "†", plays = 9, artist = "†††")
    private val second = old("Music/Crosses/2.ogg", "Second", plays = 1)
    private val gone = old("Music/Gone/3.ogg", "Gone", plays = 2)
    private val neverPlayed = old("Music/Crosses/4.ogg", "Fourth", plays = 0)

    private fun song(path: String, title: String, key: String?, artist: String = "Artist") =
        Song(
            path = "$storage/$path",
            albumFolder = "$storage/Music/Crosses",
            size = 1,
            modified = 1,
            format = "OPUS",
            key = key ?: "$storage/$path",
            title = title,
            artist = artist,
            album = "Album",
            albumArtist = artist,
            disc = 1,
            track = 1,
            durationMs = 60_000,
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

    private fun old(path: String, title: String, plays: Int, artist: String = "Artist") =
        MusicoletSong(
            uri = musicoletUri(path),
            title = title,
            artist = artist,
            album = "Album",
            albumArtist = artist,
            durationMs = 60_500,
            plays = plays,
            lastPlayedAt = if (plays == 0) 0 else lastPlayed,
            playsInLastMonth = if (plays == 0) 0 else 1,
            playsInLastYear = if (plays == 0) 0 else 1,
        )

    private val backup =
        generateBackup(
            createdAt = lastPlayed + 1000,
            songs = listOf(firstSong, second, gone, neverPlayed),
            counts =
                mapOf(
                    "Y_2024" to emptyMap(),
                    "Y_2025" to mapOf(firstSong.uri to 8),
                    "M_2025.11" to mapOf(firstSong.uri to 5),
                    "M_2026.10" to emptyMap(),
                    "W_2026.50" to mapOf(firstSong.uri to 1),
                ),
            favorites = listOf(gone, firstSong),
            playlists = mapOf("†, or not" to listOf(firstSong, gone, firstSong), "Empty" to emptyList()),
        )

    @Before
    fun fillLibrary() = runBlocking {
        val folder = crosses.albumFolder
        val album =
            Album(
                folder = folder,
                fingerprint = 1,
                title = "Album",
                artist = "†††",
                artistKey = "crosses",
                artistSort = "Crosses",
                date = "2014",
                artwork = null,
                songCount = 2,
                durationMs = 120_000,
                addedAt = 1,
                releaseId = null,
                releaseGroupId = null,
            )
        val genres = listOf(SongGenre(crosses.path, "witch house", "Witch House"))
        database
            .library()
            .store(
                listOf(
                    ScannedAlbum(
                        album = album,
                        songs = listOf(crosses, untagged),
                        albumArtists = emptyList(),
                        artists = emptyList(),
                        genres = genres,
                        findings = emptyList(),
                    )
                )
            )
    }

    @After fun close() = database.close()

    private fun read(bytes: ByteArray = backup) =
        readMusicoletBackup(bytes.inputStream(), temporary)

    private fun plan(bytes: ByteArray = backup) = runBlocking {
        planImport(read(bytes), database.library().allSongs(), ZoneOffset.UTC)
    }

    private fun import(bytes: ByteArray = backup) = runBlocking { database.store(plan(bytes), 100) }

    @Test
    fun readsEverythingWithoutLeavingFiles() {
        val read = read()
        assertEquals(listOf(firstSong, second, gone, neverPlayed), read.songs.values.toList())
        assertEquals(listOf(gone.uri, firstSong.uri), read.favorites)
        assertEquals(2, read.playlists.size)
        assertEquals(setOf(2024, 2025), read.years.keys)
        assertFalse(temporary.exists())
        assertFalse(File("$temporary-wal").exists())
    }

    @Test
    fun countsArriveByMonth() = runBlocking {
        val plan = plan()
        assertEquals(12, plan.plays)
        assertEquals(listOf(gone), plan.missing)
        import()
        val minute = 60_000L
        assertEquals(
            listOf(
                ImportedMonth(0, 0, plays = 1, listenedMs = 1 * 60_500),
                ImportedMonth(2025, 0, plays = 3, listenedMs = 3 * minute),
                ImportedMonth(2025, 12, plays = 5, listenedMs = 5 * minute),
                ImportedMonth(2026, 12, plays = 3, listenedMs = 2 * minute + 60_500),
            ),
            database.imports().months(0, Int.MAX_VALUE).first(),
        )
        assertEquals(1, database.imports().months(202612, 202613).first().size)
        assertEquals(1, database.imports().months(202600, 202700).first().size)
        assertEquals(2, database.imports().months(202500, 202600).first().size)
    }

    @Test
    fun statisticsAddThemToOurOwnPlays() = runBlocking {
        import()
        val dao = database.listening()
        dao.startPlay(Play(0, crosses.key, lastPlayed + 5, 40_000, 60_000, "", "", "", ""))
        val played = dao.mostPlayed(listOf(crosses.albumFolder), 5, 30_000, 50, false).first()
        assertEquals(listOf(crosses to 10, untagged to 1), played.map { it.song to it.plays })
        val heard = dao.heard(0, Long.MAX_VALUE, 0, Int.MAX_VALUE, 30_000, 50, false).first()
        assertEquals(
            // The time of what is in the library, whose length is more exact, and of what is gone.
            mapOf(
                "†" to (9 * 60_000L + 40_000 to 10),
                "Second" to (60_000L to 1),
                "Gone" to (2 * 60_500L to 2),
            ),
            heard.associate { it.title to (it.listenedMs to it.plays) },
        )
        assertEquals(listOf("Gone"), heard.filter { it.song == null }.map { it.title })
        assertEquals(
            100_000,
            dao.topGenres(0, Long.MAX_VALUE, 202612, 202613, 5, false).first().single().listenedMs,
        )
        // Its own play isn't an imported one.
        assertEquals(1, dao.playCount(0, 30_000, 50, false).first())
    }

    @Test
    fun favoritesKeepTheirOrderAndCanBeForgotten() = runBlocking {
        val dao = database.listening()
        import()
        assertEquals(listOf(crosses), dao.favorites().first())
        assertEquals(emptyList<Song>(), dao.forgottenFavorites(lastPlayed, 1, 0, false).first())
        assertEquals(listOf(crosses), dao.forgottenFavorites(lastPlayed + 1, 1, 0, false).first())
    }

    @Test
    fun playlistsKeepOrderRepeatsAndMissingSongs() = runBlocking {
        import()
        val dao = database.playlists()
        val entries = dao.entries(dao.named("†, or not")!!).first()
        assertEquals(listOf(crosses, null, crosses), entries.map { it.song })
        assertEquals("Gone", entries[1].place.lastTitle)
        assertEquals(emptyList<Any>(), dao.places(dao.named("Empty")!!))
    }

    @Test
    fun importingAgainChangesNothing() = runBlocking {
        suspend fun everything() =
            listOf(
                database.imports().months(0, Int.MAX_VALUE).first(),
                database.imports().total().first(),
                database.listening().favorites().first(),
                database.playlists().recentFirst().first(),
                database.playlists().entries(database.playlists().named("†, or not")!!).first(),
            )
        import()
        val before = everything()
        runBlocking { database.store(plan(), 200) }
        assertEquals(before, everything())
    }

    @Test
    fun aLaterBackupReplacesCountsAndAddsToPlaylists() = runBlocking {
        import()
        val dao = database.playlists()
        val id = dao.named("†, or not")!!
        dao.append(id, listOf(untagged), 150)
        import(
            generateBackup(
                createdAt = lastPlayed,
                songs = listOf(firstSong.copy(plays = 20), second),
                playlists = mapOf("†, or not" to listOf(neverPlayed, firstSong)),
            )
        )
        assertEquals(ImportedTotal(songs = 2, plays = 21), database.imports().total().first())
        assertEquals(
            listOf("†", "Gone", "†", "Second", "Fourth"),
            dao.places(id).map { it.lastTitle },
        )
    }

    /** As after renaming files or moving the music to another folder. */
    @Test
    fun movedSongsAreFoundByTheirTags() {
        val library = listOf(crosses, untagged)
        val matcher = SongMatcher(library)
        val moved = firstSong.copy(uri = musicoletUri("Elsewhere/x.ogg"))
        assertEquals(crosses, matcher.find(moved))
        assertEquals(crosses, matcher.find(moved.copy(artist = "†††; Somebody", albumArtist = "")))
        assertEquals(null, matcher.find(moved.copy(durationMs = 70_000)))
        assertEquals(null, matcher.find(moved.copy(artist = "Else", albumArtist = "Else")))
        assertEquals(null, matcher.find(moved.copy(album = "Another")))
    }

    @Test
    fun severalPossibleSongsAreNotGuessed() {
        val moved = firstSong.copy(uri = musicoletUri("Elsewhere/x.ogg"))
        val sameKey = crosses.copy(path = "/other/file")
        assertEquals(crosses, SongMatcher(listOf(crosses, sameKey)).find(moved))
        val otherKey = sameKey.copy(key = "id 2")
        assertEquals(null, SongMatcher(listOf(crosses, otherKey)).find(moved))
    }

    @Test
    fun otherFilesAreRefused() {
        val incomplete = backup.copyOf(backup.size / 2)
        for (bytes in listOf(ByteArray(0), "Not a ZIP".toByteArray(), incomplete)) {
            assertThrows(IOException::class.java) { read(bytes) }
        }
        assertFalse(temporary.exists())
    }

    @Test
    fun importedPlaysCanBeRemoved() = runBlocking {
        import()
        database.imports().clear()
        assertEquals(ImportedTotal(0, 0), database.imports().total().first())
        assertEquals(emptyList<ImportedPlays>(), database.imports().all().flatMap { it.plays })
    }
}
