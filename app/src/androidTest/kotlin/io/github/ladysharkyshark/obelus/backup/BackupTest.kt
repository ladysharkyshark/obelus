package io.github.ladysharkyshark.obelus.backup

import androidx.room3.Room
import androidx.sqlite.driver.AndroidSQLiteDriver
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.ladysharkyshark.obelus.library.Favorite
import io.github.ladysharkyshark.obelus.library.GenreChoice
import io.github.ladysharkyshark.obelus.library.ImportedPlays
import io.github.ladysharkyshark.obelus.library.ImportedSong
import io.github.ladysharkyshark.obelus.library.ImportedSongWithPlays
import io.github.ladysharkyshark.obelus.library.LibraryDatabase
import io.github.ladysharkyshark.obelus.library.Merged
import io.github.ladysharkyshark.obelus.library.Play
import io.github.ladysharkyshark.obelus.library.PlaylistSong
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith

/** A backup brings back everything, and never counts anything twice. */
@RunWith(AndroidJUnit4::class)
class BackupTest {
    private val databases = mutableListOf<LibraryDatabase>()

    private inner class Phone(folder: String? = "/music") {
        val libraryFolder = MutableStateFlow(folder)
        private val database =
            Room.inMemoryDatabaseBuilder<LibraryDatabase>(
                    InstrumentationRegistry.getInstrumentation().targetContext
                )
                .setDriver(AndroidSQLiteDriver())
                .build()
                .also(databases::add)
        val dao = database.listening()
        val playlistDao = database.playlists()
        val genres = database.genres()
        val importDao = database.imports()
        private val backups = Backups(database, libraryFolder, flowOf(emptyMap()))

        val plays
            get() = runBlocking { dao.allPlays().map { it.copy(id = 0) } }

        val favorites
            get() = runBlocking { dao.allFavorites() }

        /** Their names, each with the titles of its songs. */
        val playlists
            get() = runBlocking {
                playlistDao.allPlaylists().map { playlist ->
                    val songs = playlistDao.entries(playlist.id).first()
                    playlist.name to songs.joinToString(" ") { it.place.lastTitle }
                }
            }

        /** Returns the ID. The keys of the songs are their paths. */
        fun playlist(name: String, createdAt: Long, vararg paths: String): Long = runBlocking {
            val id = playlistDao.create(name, emptyList(), createdAt)
            playlistDao.insert(
                paths.mapIndexed { position, path ->
                    val title = path.substringAfterLast('/')
                    PlaylistSong(0, id, position, path, path, title, "Artist", "Album", createdAt)
                }
            )
            id
        }

        fun play(play: Play) = runBlocking { dao.startPlay(play) }

        fun favorite(key: String, addedAt: Long) = runBlocking {
            dao.addFavorite(Favorite(key, addedAt))
        }

        fun backUp(): ByteArray = runBlocking {
            ByteArrayOutputStream().also { backups.write(it) }.toByteArray()
        }

        fun restore(backup: ByteArray) = runBlocking {
            backups.restore(ByteArrayInputStream(backup)).merged
        }
    }

    private fun play(startedAt: Long, key: String = "key", title: String = "†††", heard: Long = 1000) =
        Play(
            songKey = key,
            startedAt = startedAt,
            listenedMs = heard,
            durationMs = 4000,
            title = title,
            artist = "Artist",
            album = "Album",
            albumArtist = "Album Artist",
        )

    @After fun close() = databases.forEach { it.close() }

    @Test
    fun aNewPhoneGetsEverything() {
        val old = Phone()
        // The same song again and again, one that was skipped, and one whose file is gone.
        listOf(play(1), play(2), play(3, heard = 0), play(4, "/music/gone.opus", "Gone"))
            .forEach(old::play)
        old.favorite("key", 10)
        old.favorite("/music/gone.opus", 11)

        val new = Phone()
        assertEquals(Merged(plays = 4, favorites = 2), new.restore(old.backUp()))
        assertEquals(old.plays, new.plays)
        assertEquals(old.favorites, new.favorites)
    }

    @Test
    fun whatPlayedToASleeperStaysThat() {
        val old = Phone()
        old.play(play(1))
        val before = old.backUp()
        runBlocking { old.dao.markAsleep(1, 1) }
        val after = old.backUp()

        val new = Phone()
        new.restore(before)
        assertEquals(listOf(false), new.plays.map { it.asleep })
        new.restore(after)
        assertEquals(listOf(true), new.plays.map { it.asleep })
        new.restore(before)
        assertEquals(listOf(true), new.plays.map { it.asleep })
    }

    @Test
    fun anEmptyHistoryCanBeBackedUp() {
        assertEquals(Merged(0, 0), Phone(folder = null).restore(Phone(folder = null).backUp()))
    }

    @Test
    fun restoringAgainChangesNothing() {
        val phone = Phone()
        phone.play(play(1))
        phone.favorite("key", 10)
        val before = phone.plays to phone.favorites
        val backup = phone.backUp()

        repeat(2) { assertEquals(Merged(0, 0), phone.restore(backup)) }
        assertEquals(before, phone.plays to phone.favorites)
    }

    @Test
    fun keepsWhatHappenedSinceTheBackup() {
        val old = Phone()
        old.play(play(1))
        old.play(play(2))
        old.favorite("key", 10)
        old.favorite("other", 11)
        val new = Phone()
        new.play(play(2))
        new.play(play(3))
        new.favorite("key", 20)
        new.favorite("newest", 21)

        assertEquals(Merged(plays = 1, favorites = 1), new.restore(old.backUp()))
        assertEquals(listOf(play(1), play(2), play(3)), new.plays.sortedBy { it.startedAt })
        assertEquals(
            setOf(Favorite("key", 20), Favorite("other", 11), Favorite("newest", 21)),
            new.favorites.toSet(),
        )
    }

    @Test
    fun aPlayThatWentOnDuringTheBackupKeepsItsLongerTime() {
        val phone = Phone()
        val id = phone.play(play(1, heard = 1000))
        val during = phone.backUp()
        runBlocking { phone.dao.updatePlay(id, 3000) }
        val after = phone.backUp()

        assertEquals(Merged(0, 0), phone.restore(during))
        assertEquals(listOf(play(1, heard = 3000)), phone.plays)

        val other = Phone()
        other.restore(during)
        assertEquals(Merged(plays = 1, favorites = 0), other.restore(after))
        assertEquals(listOf(play(1, heard = 3000)), other.plays)
    }

    @Test
    fun anotherMusicFolderNeitherLosesNorDoublesPlays() {
        val old = Phone("/storage/emulated/0/Music")
        old.play(play(1, "/storage/emulated/0/Music/a/b.opus"))
        old.favorite("/storage/emulated/0/Music/a/b.opus", 10)
        val backup = old.backUp()

        val new = Phone("/storage/1234-ABCD/Music")
        new.restore(backup)
        assertEquals(listOf(play(1, "/storage/1234-ABCD/Music/a/b.opus")), new.plays)
        assertEquals(listOf(Favorite("/storage/1234-ABCD/Music/a/b.opus", 10)), new.favorites)

        new.libraryFolder.value = "/storage/1234-ABCD/Songs"
        assertEquals(0, new.restore(backup).plays)
        assertEquals(1, new.plays.size)
    }

    @Test
    fun anIncompleteFileChangesNothing() {
        val old = Phone()
        (1L..500).forEach { old.play(play(it)) }
        val backup = old.backUp()
        val new = Phone()
        new.play(play(1000))

        assertThrows(IOException::class.java) { new.restore(backup.copyOf(backup.size / 2)) }
        assertThrows(IOException::class.java) { new.restore(backup.copyOf(backup.size - 1)) }
        assertEquals(listOf(play(1000)), new.plays)
    }

    @Test
    fun chosenGenreFamiliesComeBackUnlessChosenAnew() {
        val old = Phone()
        val new = Phone()
        runBlocking {
            old.genres.choose(GenreChoice("misc", "rock"))
            old.genres.choose(GenreChoice("vibes", "vibes"))
            new.genres.choose(GenreChoice("misc", "pop"))
        }
        val backup = old.backUp()
        assertEquals(Merged(0, 0, genreFamilies = 1), new.restore(backup))
        assertEquals(Merged(0, 0), new.restore(backup))
        assertEquals(
            setOf(GenreChoice("misc", "pop"), GenreChoice("vibes", "vibes")),
            runBlocking { new.genres.choices().first() }.toSet(),
        )
    }

    @Test
    fun playlistsComeBackOnce() {
        val old = Phone("/music")
        val mine = old.playlist("Mine", 1, "/music/b", "/music/a", "/music/b")
        // As an import creates them.
        val first = old.playlist("First", 2, "/music/c")
        val second = old.playlist("Second", 2)
        runBlocking { old.playlistDao.sort(listOf(second, mine, first)) }
        val backup = old.backUp()

        val new = Phone("/sd")
        assertEquals(Merged(0, 0, playlists = 3), new.restore(backup))
        assertEquals(listOf("Second" to "", "Mine" to "b a b", "First" to "c"), new.playlists)
        val place = runBlocking { new.playlistDao.allPlaces() }.first()
        assertEquals("/sd/b" to "/sd/b", place.songKey to place.lastPath)
        assertEquals(Merged(0, 0), new.restore(backup))
        assertEquals(3, new.playlists.size)
    }

    @Test
    fun playlistsThatChangedSinceTheBackupStayAsTheyAre() {
        val phone = Phone()
        val renamed = phone.playlist("Mine", 1, "/music/a", "/music/b")
        val shorter = phone.playlist("First", 2, "/music/c", "/music/d")
        val deleted = phone.playlist("Second", 2, "/music/e")
        val backup = phone.backUp()
        runBlocking {
            phone.playlistDao.rename(renamed, "Other", now = 5)
            val places = phone.playlistDao.entries(shorter).first().map { it.place.id }
            phone.playlistDao.rearrange(shorter, places, places.take(1), now = 6)
            phone.playlistDao.delete(deleted)
        }

        assertEquals(Merged(0, 0, playlists = 1), phone.restore(backup))
        assertEquals(listOf("First" to "c", "Other" to "a b", "Second" to "e"), phone.playlists)
    }

    @Test
    fun importedPlaysComeBackOnceAndDoNotReplaceOthers() {
        fun imported(key: String, plays: Int) =
            ImportedSongWithPlays(
                ImportedSong(0, key, "†††", "Artist", "Album", "Album Artist", 4000, 9),
                listOf(ImportedPlays(0, 2025, 0, 1), ImportedPlays(0, 2025, 12, plays)),
            )
        fun counts(phone: Phone) = runBlocking {
            phone.importDao.all().map { (song, plays) -> song.songKey to plays.map { it.plays } }
        }
        val old = Phone("/music")
        runBlocking { old.importDao.replace(listOf(imported("/music/a", 5), imported("id", 7))) }
        val backup = old.backUp()

        val new = Phone("/sd")
        assertEquals(Merged(plays = 14, favorites = 0), new.restore(backup))
        assertEquals(listOf("/sd/a" to listOf(1, 5), "id" to listOf(1, 7)), counts(new))
        assertEquals(Merged(0, 0), new.restore(backup))
        assertEquals(2, counts(new).size)

        runBlocking { new.importDao.replace(listOf(imported("id", 8))) }
        assertEquals(Merged(0, 0), new.restore(backup))
        assertEquals(listOf("id" to listOf(1, 8)), counts(new))
    }

    /** About ten years of listening. */
    @Test
    fun aLongHistoryFits() {
        val old = Phone()
        runBlocking { old.dao.insertPlays((1L..100_000).map { play(it, "key ${it % 5000}") }) }
        val new = Phone()
        assertEquals(100_000, new.restore(old.backUp()).plays)
        assertEquals(old.plays, new.plays)
    }
}
