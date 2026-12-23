package io.github.ladysharkyshark.obelus.playback

import android.net.Uri
import android.os.Bundle
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaLibraryInfo
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSession.ControllerInfo
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.ladysharkyshark.obelus.library.ArtworkBitmapLoader
import io.github.ladysharkyshark.obelus.obelus
import java.io.File
import java.util.concurrent.ExecutionException
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** Who may connect to the player, and what it accepts from them. */
@OptIn(UnstableApi::class)
@RunWith(AndroidJUnit4::class)
class SessionCallbackTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val scope = MainScope()
    private lateinit var exoPlayer: ExoPlayer
    private lateinit var session: MediaSession
    private lateinit var callback: SessionCallback

    @Before
    fun createSession() =
        instrumentation.runOnMainSync {
            exoPlayer = ExoPlayer.Builder(context).build()
            val player = QueuePlayer(exoPlayer)
            callback =
                SessionCallback(
                    context.obelus,
                    player,
                    Job().apply { complete() },
                    ArtworkBitmapLoader(context, scope),
                    scope,
                    onUse = {},
                )
            // An ID of its own, beside the one of the real service.
            session = MediaSession.Builder(context, player).setId("SessionCallbackTest").build()
        }

    @After
    fun releaseSession() =
        instrumentation.runOnMainSync {
            session.release()
            exoPlayer.release()
            scope.cancel()
        }

    @Test
    fun otherAppsAreTurnedAway() {
        val result = callback.onConnect(session, controller("com.example.other", trusted = false))
        assertFalse(result.isAccepted)
    }

    @Test
    fun androidAndObelusMayControlEverything() {
        val result = callback.onConnect(session, controller("com.android.systemui", trusted = true))
        assertTrue(result.isAccepted)
        assertTrue(result.availablePlayerCommands.contains(Player.COMMAND_PLAY_PAUSE))
        assertTrue(result.availablePlayerCommands.contains(Player.COMMAND_CHANGE_MEDIA_ITEMS))
        assertTrue(result.availableSessionCommands.contains(TOGGLE_FAVORITE))
    }

    @Test
    fun playsFiles() {
        val songs = listOf(fileItem("a.opus"), fileItem("b.flac"))
        val trusted = controller(context.packageName, trusted = true)
        assertEquals(songs, callback.onAddMediaItems(session, trusted, songs).get())
    }

    @Test
    fun doesNotStreamFromTheInternet() {
        val trusted = controller(context.packageName, trusted = true)
        for (address in listOf("https://example.com/song.mp3", "http://example.com/song.mp3")) {
            val items = listOf(fileItem("a.opus"), MediaItem.fromUri(address))
            assertThrows(ExecutionException::class.java) {
                callback.onAddMediaItems(session, trusted, items).get()
            }
        }
    }

    private fun fileItem(name: String) =
        MediaItem.Builder()
            .setMediaId(File(context.cacheDir, name).path)
            .setUri(Uri.fromFile(File(context.cacheDir, name)))
            .build()

    private fun controller(packageName: String, trusted: Boolean): ControllerInfo =
        ControllerInfo.createTestOnlyControllerInfo(
            packageName,
            /* pid = */ 0,
            /* uid = */ 0,
            MediaLibraryInfo.VERSION_INT,
            MediaLibraryInfo.INTERFACE_VERSION,
            trusted,
            Bundle.EMPTY,
            /* isPackageNameVerified = */ true,
        )
}
