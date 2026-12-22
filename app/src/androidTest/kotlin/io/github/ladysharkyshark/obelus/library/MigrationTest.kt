package io.github.ladysharkyshark.obelus.library

import androidx.room3.Room
import androidx.room3.testing.MigrationTestHelper
import androidx.sqlite.driver.AndroidSQLiteDriver
import androidx.sqlite.execSQL
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** The listening history cannot be recreated, so updates of the app must never lose it. */
@RunWith(AndroidJUnit4::class)
class MigrationTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val file = File(instrumentation.targetContext.cacheDir, "migration-test")

    @get:Rule
    val helper =
        MigrationTestHelper(instrumentation, file, AndroidSQLiteDriver(), LibraryDatabase::class)

    @Before
    fun startWithoutDatabase() {
        file.delete()
    }

    @Test
    fun version2KeepsTheHistory() = runBlocking {
        helper.createDatabase(1).use {
            it.execSQL(
                """
                INSERT INTO Play
                (songKey, startedAt, listenedMs, durationMs, title, artist, album, albumArtist)
                VALUES ('key', 1, 2000, 4000, '†††', 'Artist', 'Album', 'Album Artist')
                """
            )
        }
        helper.runMigrationsAndValidate(2, emptyList()).use { connection ->
            connection.prepare("SELECT title, listenedMs FROM Play").use {
                assertTrue(it.step())
                assertEquals("†††", it.getText(0))
                assertEquals(2000, it.getLong(1))
            }
        }
    }

    /** From the version that was in use before there were playlists, with something in every part. */
    @Test
    fun version4KeepsEverythingAndHoldsPlaylists() = runBlocking {
        val filled =
            listOf("Album", "Song", "SongArtist", "Favorite", "Play", "QueueItem", "QueueState")
        helper.createDatabase(3).use {
            it.execSQL(
                """
                INSERT INTO Album (folder, fingerprint, title, artist, artistKey, artistSort, date,
                    songCount, durationMs, addedAt)
                VALUES ('/a', 5, 'Album', '†††', 'crosses', 'Crosses', '2014', 1, 4000, 6)
                """
            )
            it.execSQL(
                """
                INSERT INTO Song (path, albumFolder, size, modified, format, key, title, artist,
                    album, albumArtist, disc, track, durationMs, hasLyrics)
                VALUES ('/a/1', '/a', 1, 2, 'OPUS', 'key', 'Title', '†††', 'Album', '†††', 1, 1,
                    4000, 0)
                """
            )
            it.execSQL("INSERT INTO SongArtist VALUES ('/a/1', 'crosses', '†††')")
            it.execSQL("INSERT INTO Favorite (songKey, addedAt) VALUES ('key', 7)")
            it.execSQL(
                """
                INSERT INTO Play
                (id, songKey, startedAt, listenedMs, durationMs, title, artist, album, albumArtist)
                VALUES (9, 'key', 1, 2000, 4000, 'Title', '†††', 'Album', '†††')
                """
            )
            it.execSQL("INSERT INTO QueueItem (original, position, songPath) VALUES (0, 0, '/a/1')")
            it.execSQL(
                "INSERT INTO QueueState (id, `index`, positionMs, repeatMode) VALUES (0, 0, 3, 2)"
            )
        }
        helper.runMigrationsAndValidate(4, emptyList()).use { connection ->
            for (table in filled) {
                connection.prepare("SELECT COUNT(*) FROM $table").use {
                    assertTrue(it.step())
                    assertEquals(table, 1, it.getLong(0))
                }
            }
        }

        // And the app itself can go on with it.
        val context = instrumentation.targetContext
        val database =
            Room.databaseBuilder<LibraryDatabase>(context, file.path)
                .setDriver(AndroidSQLiteDriver())
                .build()
        try {
            val song = database.listening().favorites().first().single()
            assertEquals("†††", song.artist)
            assertEquals(1, database.listening().playCount(0, 1000, 0).first())
            assertEquals(2, database.queue().state()?.repeatMode)
            val dao = database.playlists()
            val id = dao.create("Mine", listOf(song), now = 8)
            assertEquals(song, dao.entries(id).first().single().song)
        } finally {
            database.close()
        }
    }
}
