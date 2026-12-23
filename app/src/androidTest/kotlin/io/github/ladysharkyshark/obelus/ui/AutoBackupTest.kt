package io.github.ladysharkyshark.obelus.ui

import android.content.Intent
import android.os.Environment
import android.provider.DocumentsContract
import android.view.accessibility.AccessibilityNodeInfo
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.work.WorkInfo
import androidx.work.WorkManager
import io.github.ladysharkyshark.obelus.AutoBackupPeriod
import io.github.ladysharkyshark.obelus.R
import io.github.ladysharkyshark.obelus.backup.AutoBackupState
import io.github.ladysharkyshark.obelus.backup.BackupWorker
import io.github.ladysharkyshark.obelus.backup.readBackup
import io.github.ladysharkyshark.obelus.library.Favorite
import java.io.File
import java.time.LocalDate
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** Automatic backups into a real folder, chosen with Android's own folder picker. */
@RunWith(AndroidJUnit4::class)
class AutoBackupTest : AppTest() {
    private val settings = app.settings
    private val folder =
        File(
            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS),
            "Obelus test",
        )
    private val movedFolder = File(folder.path + " moved")
    private var changes = 0L

    private val files
        get() = folder.list().orEmpty().toSet()

    private val state
        get() = runBlocking { app.autoBackup.state.data.first() }

    @Before
    fun startWithAnEmptyFolder() {
        cleanUp()
        assertTrue(folder.mkdirs())
        // The settings are empty again, so the work of the test before this one ends.
        eventually("nothing is scheduled") { work() == null }
        for (permission in app.contentResolver.persistedUriPermissions) {
            app.contentResolver.releasePersistableUriPermission(
                permission.uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
            )
        }
        runBlocking { app.autoBackup.state.updateData { AutoBackupState() } }
    }

    @After
    fun cleanUp() {
        folder.deleteRecursively()
        movedFolder.deleteRecursively()
        runBlocking {
            for (favorite in app.database.listening().allFavorites()) {
                if (favorite.songKey.startsWith("auto backup")) {
                    app.database.listening().removeFavorite(favorite.songKey)
                }
            }
        }
    }

    /** Gives the next backup something new. */
    private fun changeSomething() = runBlocking {
        changes++
        app.database.listening().addFavorite(Favorite("auto backup $changes", changes))
    }

    private fun work(): WorkInfo? =
        WorkManager.getInstance(app).getWorkInfosForUniqueWork(BackupWorker.NAME).get()
            .singleOrNull { !it.state.isFinished }

    private fun backUp() = runBlocking { app.autoBackup.run() }

    private fun tapRow(title: Int) {
        waitForText(string(title))
        compose.onNode(hasText(string(title))).performScrollTo().performClick()
    }

    /** Taps a button of another app, which Compose's tests can't see. */
    private fun tapOutside(text: String) =
        eventually("“$text” was tapped") {
            val nodes =
                instrumentation.uiAutomation.rootInActiveWindow
                    ?.findAccessibilityNodeInfosByText(text)
                    .orEmpty()
            nodes.any {
                it.text?.toString().equals(text, ignoreCase = true) &&
                    it.isClickable &&
                    it.isEnabled &&
                    it.performAction(AccessibilityNodeInfo.ACTION_CLICK)
            }
        }

    /** Goes through the settings and Android's folder picker, which starts at the right place. */
    private fun chooseFolder() {
        val start =
            DocumentsContract.buildTreeDocumentUri(
                "com.android.externalstorage.documents",
                "primary:${folder.relativeTo(Environment.getExternalStorageDirectory())}",
            )
        runBlocking {
            settings.autoBackupFolder.set(start.toString())
            settings.autoBackup.set(AutoBackupPeriod.Weekly)
        }
        // Android starts one right away. After it, only the test itself does.
        eventually("a backup without permission fails") { state.failedAt != null }
        tap(R.string.settings)
        tapRow(R.string.auto_backup_folder)
        tapOutside("Use this folder")
        tapOutside("Allow")
        eventually("the first backup is saved") { state.savedAt != null && state.failedAt == null }
    }

    @Test
    fun switchingThemOnSavesABackup() {
        changeSomething()
        tap(R.string.settings)
        tapRow(R.string.auto_backup)
        tapText(string(R.string.auto_backup_weekly))
        waitForText(string(R.string.auto_backup_folder_none))
        pressBack()
        waitForDescription(string(R.string.auto_backup_attention))

        chooseFolder()
        assertEquals(setOf("obelus-auto-${LocalDate.now()}.json.gz"), files)
        val backup = File(folder, files.single()).inputStream().use(::readBackup)
        assertTrue(backup.favorites.any { it.songKey == "auto backup 1" })
        pressBack()
        eventually("the dot is gone") {
            compose
                .onAllNodes(hasContentDescription(string(R.string.auto_backup_attention)))
                .fetchSemanticsNodes()
                .isEmpty()
        }
    }

    @Test
    fun onlySavesWhatIsNewAndOnlyWhenDue() {
        chooseFolder()
        backUp()
        assertEquals("nothing is new", 1, files.size)

        val today = LocalDate.now()
        changeSomething()
        runBlocking { app.autoBackup.runIfDue(today.plusDays(6)) }
        assertEquals("not due yet", 1, files.size)
        runBlocking { app.autoBackup.runIfDue(today.plusDays(7)) }
        assertEquals("due", 2, files.size)

        folder.listFiles()!!.forEach(File::delete)
        backUp()
        assertEquals("the last one was deleted", 1, files.size)
    }

    @Test
    fun onlyDeletesItsOwnOldFiles() {
        val others = setOf("obelus-2026-01-01.json.gz", "obelus-auto-2026-01-01.json.gz")
        others.forEach { File(folder, it).writeText("from elsewhere") }
        runBlocking { settings.autoBackupKeep.set(2) }
        chooseFolder()
        val first = (files - others).single()
        changeSomething()
        backUp()
        assertEquals(2, (files - others).size)
        changeSomething()
        backUp()
        assertEquals(2, (files - others).size)
        assertFalse("the oldest is gone", first in files)
        assertTrue("the others are still there", files.containsAll(others))

        runBlocking { settings.autoBackupKeep.set(0) }
        changeSomething()
        backUp()
        assertEquals("all are kept", 3, (files - others).size)
    }

    @Test
    fun removesAFileThatWasInterrupted() {
        chooseFolder()
        val half = files.single()
        // As if the app had ended while it was writing this one.
        runBlocking {
            app.autoBackup.state.updateData {
                AutoBackupState(folder = it.folder, unfinished = it.files.single())
            }
        }
        File(folder, half).writeText("half")
        backUp()
        assertEquals(1, files.size)
        File(folder, files.single()).inputStream().use(::readBackup)
    }

    @Test
    fun saysWhenTheFolderIsGoneAndRecovers() {
        chooseFolder()
        assertTrue(folder.renameTo(movedFolder))
        // Also if nothing is new.
        backUp()
        assertTrue(state.failedAt != null)
        eventually("the settings say so") {
            val failed = string(R.string.auto_backup_failed, "|").substringAfter('|')
            compose.onAllNodes(hasText(failed, substring = true)).fetchSemanticsNodes().isNotEmpty()
        }
        pressBack()
        waitForDescription(string(R.string.auto_backup_attention))

        assertTrue(movedFolder.renameTo(folder))
        // Tries again before the week is over.
        runBlocking { app.autoBackup.runIfDue() }
        assertEquals(null, state.failedAt)
    }

    @Test
    fun androidIsAskedToStartThem() {
        chooseFolder()
        eventually("it is scheduled") { work()?.state == WorkInfo.State.ENQUEUED }
        assertFalse(work()!!.constraints.requiresCharging())
        runBlocking { settings.autoBackupCharging.set(true) }
        eventually("it waits for the charger") { work()!!.constraints.requiresCharging() }
        runBlocking { settings.autoBackup.set(AutoBackupPeriod.Never) }
        eventually("it is cancelled") { work() == null }
    }
}
