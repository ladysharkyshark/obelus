package io.github.ladysharkyshark.obelus.backup

import androidx.room3.Room
import androidx.sqlite.driver.AndroidSQLiteDriver
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.ladysharkyshark.obelus.library.Favorite
import io.github.ladysharkyshark.obelus.library.LibraryDatabase
import io.github.ladysharkyshark.obelus.library.Merged
import io.github.ladysharkyshark.obelus.library.Play
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import kotlinx.coroutines.flow.MutableStateFlow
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
        val dao =
            Room.inMemoryDatabaseBuilder<LibraryDatabase>(
                    InstrumentationRegistry.getInstrumentation().targetContext
                )
                .setDriver(AndroidSQLiteDriver())
                .build()
                .also(databases::add)
                .listening()
        private val backups = Backups(dao, libraryFolder, flowOf(emptyMap()))

        val plays
            get() = runBlocking { dao.allPlays().map { it.copy(id = 0) } }

        val favorites
            get() = runBlocking { dao.allFavorites() }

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
