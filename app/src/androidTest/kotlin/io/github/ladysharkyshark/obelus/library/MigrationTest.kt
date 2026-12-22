package io.github.ladysharkyshark.obelus.library

import androidx.room3.testing.MigrationTestHelper
import androidx.sqlite.driver.AndroidSQLiteDriver
import androidx.sqlite.execSQL
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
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
}
