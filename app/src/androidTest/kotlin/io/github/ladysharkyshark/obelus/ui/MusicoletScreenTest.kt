package io.github.ladysharkyshark.obelus.ui

import android.app.Activity
import android.app.Instrumentation.ActivityMonitor
import android.app.Instrumentation.ActivityResult
import android.content.Intent
import android.net.Uri
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.ladysharkyshark.obelus.R
import io.github.ladysharkyshark.obelus.library.ImportedTotal
import io.github.ladysharkyshark.obelus.musicolet.MusicoletSong
import io.github.ladysharkyshark.obelus.musicolet.generateBackup
import io.github.ladysharkyshark.obelus.musicolet.musicoletUri
import java.io.File
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** Importing from the settings, with a look at the backup before anything changes. */
@RunWith(AndroidJUnit4::class)
class MusicoletScreenTest : AppTest() {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val file = File(app.cacheDir, "musicolet-test.zip")
    private val playlist = "Generated playlist"

    /** Android's file picker is another app. This answers in its place. */
    private val filePicker =
        object : ActivityMonitor() {
            override fun onStartActivity(intent: Intent) =
                if (intent.action != Intent.ACTION_OPEN_DOCUMENT) null
                else ActivityResult(Activity.RESULT_OK, Intent().setData(Uri.fromFile(file)))
        }

    @Before fun answerForTheFilePicker() = instrumentation.addMonitor(filePicker)

    @After
    fun cleanUp() {
        instrumentation.removeMonitor(filePicker)
        file.delete()
        runBlocking {
            app.database.imports().clear()
            app.database.playlists().run { named(playlist)?.let { delete(it) } }
        }
    }

    private fun total() = runBlocking { app.database.imports().total().first() }

    private fun openImport() {
        tap(R.string.settings)
        waitForText(string(R.string.musicolet_import))
        compose.onNode(hasText(string(R.string.musicolet_import))).performScrollTo().performClick()
        waitForText(string(R.string.musicolet_choose))
    }

    /** Known by its tags only, because the test library isn't in the phone's shared storage. */
    private fun backupOf(plays: Int): ByteArray {
        val song = runBlocking {
            val folder = app.albums.value!!.single { it.title == shortAlbum.title }.folder
            app.database.library().songsOfAlbum(folder).first().first()
        }
        val now = System.currentTimeMillis()
        val old =
            MusicoletSong(
                uri = musicoletUri("Music/a.opus"),
                title = song.title,
                artist = song.artist,
                album = song.album,
                albumArtist = song.albumArtist,
                durationMs = song.durationMs,
                plays = plays,
                lastPlayedAt = now,
                playsInLastMonth = plays,
                playsInLastYear = plays,
            )
        val gone = old.copy(uri = musicoletUri("Music/b.opus"), title = "Gone song", plays = 1)
        return generateBackup(now, listOf(old, gone), playlists = mapOf(playlist to listOf(old)))
    }

    @Test
    fun aBackupIsShownFirstAndThenImported() {
        file.writeBytes(backupOf(plays = 7))
        openImport()
        tapText(string(R.string.musicolet_choose))
        waitForText(app.resources.getQuantityString(R.plurals.plays, 8, 8))
        waitForText(string(R.string.musicolet_playlist, playlist))
        tapText(app.resources.getQuantityString(R.plurals.musicolet_missing, 1, 1))
        waitForText("Gone song")
        assertEquals(ImportedTotal(0, 0), total())

        compose.onNode(hasText(string(R.string.musicolet_confirm))).performScrollTo().performClick()
        waitForText(string(R.string.musicolet_done))
        assertEquals(ImportedTotal(songs = 2, plays = 8), total())

        pressBack()
        waitForText(string(R.string.rescan))
        pressBack()
        tapText(string(R.string.stats))
        waitForText(app.resources.getQuantityString(R.plurals.imported_in_month, 8, 8))
        tapText(string(R.string.playlists))
        waitForText(playlist)
    }

    @Test
    fun cancellingImportsNothing() {
        file.writeBytes(backupOf(plays = 7))
        openImport()
        tapText(string(R.string.musicolet_choose))
        waitForText(string(R.string.cancel))
        compose.onNode(hasText(string(R.string.cancel))).performScrollTo().performClick()
        waitForText(string(R.string.musicolet_choose))
        assertEquals(ImportedTotal(0, 0), total())
    }

    @Test
    fun importedCountsCanBeRemoved() {
        file.writeBytes(backupOf(plays = 7))
        openImport()
        tapText(string(R.string.musicolet_choose))
        waitForText(string(R.string.musicolet_confirm))
        compose.onNode(hasText(string(R.string.musicolet_confirm))).performScrollTo().performClick()
        waitForText(string(R.string.musicolet_done))
        pressBack()
        compose.waitForIdle()
        waitForText(string(R.string.musicolet_import))
        compose.onNode(hasText(string(R.string.musicolet_import))).performScrollTo().performClick()
        tapText(string(R.string.musicolet_remove))
        eventuallyEquals("the imported plays", ImportedTotal(0, 0), ::total)
    }

    @Test
    fun anotherFileIsRefused() {
        file.writeText("Not a backup")
        openImport()
        tapText(string(R.string.musicolet_choose))
        waitForText(string(R.string.musicolet_unknown_format))
    }
}
