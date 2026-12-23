package io.github.ladysharkyshark.obelus.ui

import android.app.Activity
import android.app.Instrumentation.ActivityMonitor
import android.app.Instrumentation.ActivityResult
import android.content.Intent
import android.net.Uri
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.ladysharkyshark.obelus.CoverTap
import io.github.ladysharkyshark.obelus.R
import io.github.ladysharkyshark.obelus.library.Song
import java.io.File
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** Backing up and restoring from the settings. */
@RunWith(AndroidJUnit4::class)
class BackupScreenTest : AppTest() {
    private val file = File(app.cacheDir, "backup-test.json.gz")

    /** Android's file picker is another app. This answers in its place. */
    private val filePicker =
        object : ActivityMonitor() {
            override fun onStartActivity(intent: Intent) =
                when (intent.action) {
                    Intent.ACTION_CREATE_DOCUMENT,
                    Intent.ACTION_OPEN_DOCUMENT ->
                        ActivityResult(Activity.RESULT_OK, Intent().setData(Uri.fromFile(file)))
                    else -> null
                }
        }

    private val song: Song
        get() = runBlocking {
            val folder = app.albums.value!!.single { it.title == shortAlbum.title }.folder
            app.database.library().songsOfAlbum(folder).first().first()
        }

    @Before fun answerForTheFilePicker() = instrumentation.addMonitor(filePicker)

    @After
    fun cleanUp() {
        instrumentation.removeMonitor(filePicker)
        file.delete()
        runBlocking { app.setFavorite(song, false) }
    }

    private fun tapRow(title: Int) {
        compose.onNode(hasText(string(title))).performScrollTo().performClick()
    }

    @Test
    fun aRestoredFavoriteIsListedAgain() {
        runBlocking { app.setFavorite(song, true) }
        val plays = runBlocking { app.database.listening().allPlays() }
        tap(R.string.settings)
        waitForText(string(R.string.back_up))
        tapRow(R.string.back_up)
        eventually("the backup is saved") { !isShown(string(R.string.back_up_summary)) }

        runBlocking { app.setFavorite(song, false) }
        tapRow(R.string.restore)
        waitForText(
            string(
                R.string.restored,
                app.resources.getQuantityString(R.plurals.plays, 0, 0),
                app.resources.getQuantityString(R.plurals.favorites_count, 1, 1),
                app.resources.getQuantityString(R.plurals.playlists_count, 0, 0),
            )
        )
        assertEquals(plays, runBlocking { app.database.listening().allPlays() })

        tapRow(R.string.restore)
        waitForText(string(R.string.restored_nothing))
        pressBack()
        // Before that, Back would close the page that the tap opens.
        waitForDescription(string(R.string.settings))
        tapText(string(R.string.playlists))
        tapText(string(R.string.favorites))
        waitForText(shortAlbum.songs[0])
    }

    @Test
    fun settingsFromABackupAreOnlyUsedIfPicked() {
        val settings = app.settings
        runBlocking {
            settings.coverTap.set(CoverTap.Lyrics)
            settings.gainPreamp.set(-3f)
        }
        tap(R.string.settings)
        waitForText(string(R.string.back_up))
        tapRow(R.string.back_up)
        eventually("the backup is saved") { !isShown(string(R.string.back_up_summary)) }

        runBlocking {
            settings.coverTap.set(CoverTap.Nothing)
            settings.gainPreamp.set(0f)
            settings.pureBlack.set(true)
        }
        tapRow(R.string.restore)
        waitForText(string(R.string.restore_settings_title))
        tapInDialog(string(R.string.pure_black))
        tapInDialog(string(R.string.restore_settings_button))
        eventuallyEquals("the settings", Triple(CoverTap.Lyrics, -3f, true)) {
            runBlocking {
                Triple(
                    settings.coverTap.first(),
                    settings.gainPreamp.first(),
                    settings.pureBlack.first(),
                )
            }
        }

        // Only the one that wasn't picked is still different.
        tapRow(R.string.restore)
        waitForText(string(R.string.restore_settings_title))
        val inDialog = hasAnyAncestor(isDialog())
        compose.onAllNodes(isToggleable() and inDialog).assertCountEquals(1)
        tapInDialog(string(R.string.restore_settings_dismiss))
        eventually("the dialog closes") { !isShown(string(R.string.restore_settings_title)) }
        assertTrue(runBlocking { settings.pureBlack.first() })
    }

    @Test
    fun anotherFileIsRefused() {
        file.writeText("Not a backup")
        tap(R.string.settings)
        waitForText(string(R.string.restore))
        tapRow(R.string.restore)
        waitForText(string(R.string.restore_failed))
    }
}
