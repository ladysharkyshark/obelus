package io.github.ladysharkyshark.obelus.library

import android.os.ParcelFileDescriptor.AutoCloseInputStream
import androidx.room3.Room
import androidx.sqlite.driver.AndroidSQLiteDriver
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.ladysharkyshark.obelus.core.findAlbums
import java.io.File
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class LibraryScannerTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val folder = File(context.cacheDir, "scanned library")
    private val attempts = File(context.cacheDir, "attempts")

    /** There is nothing to read, so these scans are over at once. */
    @Test
    fun tellsAboutEveryScanHoweverQuick() = withScanner { _, scan -> repeat(20) { scan() } }

    /** Running out of memory ends the app at once, which only the next scan can notice. */
    @Test
    fun givesUpOnAlbumsThatEndedTheAppTwice() = withScanner { dao, scan ->
        for (album in listOf("Once", "Twice", "Never")) {
            File(folder, "Artist/$album").mkdirs()
            File(folder, "Artist/$album/01 - Song.mp3").writeText("not music")
        }
        val fingerprints = findAlbums(folder.path).albums.associate {
            File(it.path).name to it.fingerprint
        }
        attempts.writeText(
            listOf("Twice", "Once", "Twice").joinToString("\n") { "${fingerprints[it]}" }
        )

        repeat(2) {
            scan()
            val reasons = dao.findings().first().associate { File(it.path).name to it.detail }
            assertEquals(setOf("Twice", "01 - Song.mp3"), reasons.keys)
            assertTrue(reasons["Twice"], "Obelus closed" in reasons.getValue("Twice"))
            assertEquals(2, dao.findings().first().count { "not recognizable" in it.detail })
            assertEquals(3, dao.knownAlbums().size)
            assertEquals("", attempts.readText())
        }
    }

    /** Not every song of a reissue has to have the original date. */
    @Test
    fun datesReissuesByTheirOriginalRelease() = withScanner { dao, scan ->
        val album = File(folder, "AC_DC/Back in Black").apply { mkdirs() }
        File(album, "01 - Hells Bells.mp3").writeBytes(mp3("TDRC" to "2003-02-18"))
        File(album, "02 - Shoot to Thrill.mp3")
            .writeBytes(mp3("TDRC" to "2003-02-18", "TDOR" to "1980-07-25"))
        scan()
        assertEquals("1980-07-25", dao.albums().first().single().date)
    }

    /** Silence with an ID3v2.4 tag. */
    private fun mp3(vararg texts: Pair<String, String>): ByteArray {
        // Sizes have 7 bits per byte, and these all fit into the last one.
        fun size(bytes: Int) = byteArrayOf(0, 0, 0, bytes.toByte())
        val frames =
            texts.fold(byteArrayOf()) { frames, (id, text) ->
                // Two bytes of flags, and 3 for UTF-8.
                val start = id.toByteArray() + size(text.length + 1) + byteArrayOf(0, 0, 3)
                frames + start + text.toByteArray()
            }
        val tag = "ID3".toByteArray() + byteArrayOf(4, 0, 0) + size(frames.size) + frames
        // MPEG-1 layer III, 128 kbit/s at 44.1 kHz, which makes 417 bytes.
        val header = byteArrayOf(0xFF.toByte(), 0xFB.toByte(), 0x90.toByte(), 0)
        return tag + (1..10).fold(byteArrayOf()) { sound, _ -> sound + header.copyOf(417) }
    }

    private fun withScanner(test: suspend (LibraryDao, scan: suspend () -> Unit) -> Unit) = runBlocking {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val allow = "appops set ${context.packageName} MANAGE_EXTERNAL_STORAGE allow"
        // It is done once there is nothing left to read.
        AutoCloseInputStream(instrumentation.uiAutomation.executeShellCommand(allow)).use {
            it.readBytes()
        }
        folder.mkdirs()
        val database =
            Room.inMemoryDatabaseBuilder<LibraryDatabase>(context)
                .setDriver(AndroidSQLiteDriver())
                .build()
        val scope = CoroutineScope(Dispatchers.Main)
        try {
            val scans = Channel<Unit>(Channel.UNLIMITED)
            val scanner = LibraryScanner(database.library(), attempts, scope) { scans.send(Unit) }
            test(database.library()) {
                scanner.start(folder.path)
                withTimeout(10.seconds) { scans.receive() }
            }
        } finally {
            scope.cancel()
            database.close()
            folder.deleteRecursively()
            attempts.delete()
        }
    }
}
