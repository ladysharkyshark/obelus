package io.github.ladysharkyshark.obelus.library

import androidx.room3.Room
import androidx.sqlite.driver.AndroidSQLiteDriver
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Playlists can't be recreated, so they have to survive whatever happens to the files. */
@RunWith(AndroidJUnit4::class)
class PlaylistDaoTest {
    private val database =
        Room.inMemoryDatabaseBuilder<LibraryDatabase>(
                InstrumentationRegistry.getInstrumentation().targetContext
            )
            .setDriver(AndroidSQLiteDriver())
            .build()
    private val dao = database.playlists()

    @After fun close() = database.close()

    @Test
    fun songsKeepTheirOrderAndRepeats() = runBlocking {
        val (a, b, c) = scan("A", listOf(song("a"), song("b"), song("c")))
        val id = dao.create("Mine", listOf(c, a, c), now = 1)
        dao.append(id, listOf(b), now = 2)
        assertEquals("c a c b", titles(id))
        assertEquals(2L, dao.playlist(id).first()?.changedAt)
    }

    @Test
    fun rearrangingKeepsWhatWasAddedInTheMeantime() = runBlocking {
        val (a, b, c, d) = scan("A", listOf(song("a"), song("b"), song("c"), song("d")))
        val id = dao.create("Mine", listOf(a, b, c), now = 1)
        val before = dao.entries(id).first().map { it.place.id }
        dao.append(id, listOf(d), now = 2)
        // "a" is removed, and the others swap.
        dao.rearrange(id, before, listOf(before[2], before[1]), now = 3)
        assertEquals("c b d", titles(id))
        dao.append(id, listOf(a), now = 4)
        assertEquals("c b d a", titles(id))
    }

    @Test
    fun missingSongsKeepTheirPlaceUntilTheyComeBack() = runBlocking {
        val songs = scan("A", listOf(song("a", key = "id a"), song("b", key = "id b")))
        val id = dao.create("Mine", songs, now = 1)
        database.library().deleteAlbums(listOf("A"))
        val missing = dao.entries(id).first()
        assertEquals(listOf("a", "b"), missing.map { it.place.lastTitle })
        assertTrue(missing.all { it.song == null })
        assertEquals(0, dao.recentFirst().first().single().songCount)

        // In another folder, but with the same MusicBrainz IDs.
        scan("B", listOf(song("a", key = "id a"), song("b", key = "id b")))
        assertEquals(listOf("B/a", "B/b"), dao.entries(id).first().map { it.song?.path })
        assertEquals(2, dao.recentFirst().first().single().songCount)
    }

    @Test
    fun songsAreFoundByPathWhenTheirKeyChanges() = runBlocking {
        val id = dao.create("Mine", scan("A", listOf(song("a"))), now = 1)
        // Now it has been tagged.
        scan("A", listOf(song("a", key = "id a")))
        assertEquals("A/a", dao.entries(id).first().single().song?.path)
    }

    @Test
    fun theFileThatWasAddedIsPreferred() = runBlocking {
        scan("A", listOf(song("a", key = "same")))
        val added = scan("B", listOf(song("a", key = "same")))
        val id = dao.create("Mine", added, now = 1)
        assertEquals("B/a", dao.entries(id).first().single().song?.path)
        database.library().deleteAlbums(listOf("B"))
        assertEquals("A/a", dao.entries(id).first().single().song?.path)
    }

    @Test
    fun coversFollowTheSongsWithOneForEachAlbum() = runBlocking {
        val a = scan("A", listOf(song("1"), song("2")))
        val b = scan("B", listOf(song("3")))
        val id = dao.create("Mine", b + a, now = 1)
        assertEquals(listOf("cover B", "cover A"), dao.covers().first().map { it.artwork })
        assertEquals(setOf(id), dao.covers().first().map { it.playlistId }.toSet())
    }

    @Test
    fun deletingLeavesOtherPlaylistsAndTheSongs() = runBlocking {
        val songs = scan("A", listOf(song("a"), song("b")))
        val mine = dao.create("Mine", songs, now = 1)
        val other = dao.create("Other", songs, now = 2)
        dao.rename(mine, "†††", now = 3)
        assertEquals(listOf("†††", "Other"), dao.recentFirst().first().map { it.playlist.name })
        dao.delete(mine)
        assertNull(dao.playlist(mine).first())
        assertEquals("", titles(mine))
        assertEquals("a b", titles(other))
        assertEquals(2, database.library().songsOfAlbum("A").first().size)
    }

    @Test
    fun playlistsKeepTheOrderMadeByHand() = runBlocking {
        val (a, b, c) = listOf("a", "b", "c").map { dao.create(it, emptyList(), now = 1) }
        assertEquals(listOf(c, b, a), dao.allPlaylists().map { it.id })
        // Added while the others were being dragged.
        val d = dao.create("d", emptyList(), now = 2)
        dao.sort(listOf(b, a, c))
        dao.rename(c, "changed", now = 3)
        assertEquals(listOf(d, b, a, c), dao.allPlaylists().map { it.id })
    }

    private suspend fun titles(id: Long) =
        dao.entries(id).first().joinToString(" ") { it.song!!.title }

    /** The key is the path unless there is a [key], as in the scanner. */
    private fun song(title: String, key: String? = null) = title to key

    /** Stores an album like the scanner does. */
    private suspend fun scan(folder: String, songs: List<Pair<String, String?>>): List<Song> {
        val stored =
            songs.map { (title, key) ->
                Song(
                    path = "$folder/$title",
                    albumFolder = folder,
                    size = 0,
                    modified = 0,
                    format = "OPUS",
                    key = key ?: "$folder/$title",
                    title = title,
                    artist = "Artist",
                    album = folder,
                    albumArtist = "Artist",
                    disc = 1,
                    track = 0,
                    durationMs = 1000,
                    artwork = "cover $folder",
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
            }
        val album =
            Album(
                folder = folder,
                fingerprint = 0,
                title = folder,
                artist = "Artist",
                artistKey = "artist",
                artistSort = "Artist",
                date = "",
                artwork = "cover $folder",
                songCount = songs.size,
                durationMs = 0,
                addedAt = 0,
                releaseId = null,
                releaseGroupId = null,
            )
        val scanned =
            ScannedAlbum(album, stored, emptyList(), emptyList(), emptyList(), emptyList())
        database.library().store(listOf(scanned))
        return stored
    }
}
