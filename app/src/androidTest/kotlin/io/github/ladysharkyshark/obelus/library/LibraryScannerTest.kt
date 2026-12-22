package io.github.ladysharkyshark.obelus.library

import android.os.ParcelFileDescriptor.AutoCloseInputStream
import androidx.room3.Room
import androidx.sqlite.driver.AndroidSQLiteDriver
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class LibraryScannerTest {
    /** There is nothing to read, so these scans are over at once. */
    @Test
    fun tellsAboutEveryScanHoweverQuick() = runBlocking {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val allow = "appops set ${context.packageName} MANAGE_EXTERNAL_STORAGE allow"
        // It is done once there is nothing left to read.
        AutoCloseInputStream(instrumentation.uiAutomation.executeShellCommand(allow)).use {
            it.readBytes()
        }
        val folder = File(context.cacheDir, "empty library").apply { mkdirs() }
        val database =
            Room.inMemoryDatabaseBuilder<LibraryDatabase>(context)
                .setDriver(AndroidSQLiteDriver())
                .build()
        val scope = CoroutineScope(Dispatchers.Main)
        try {
            val scans = Channel<Unit>(Channel.UNLIMITED)
            val scanner = LibraryScanner(database.library(), scope) { scans.send(Unit) }
            repeat(20) {
                scanner.start(folder.path)
                withTimeout(10.seconds) { scans.receive() }
            }
        } finally {
            scope.cancel()
            database.close()
            folder.delete()
        }
    }
}
