package io.github.ladysharkyshark.obelus.ui

import android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_BACK
import android.content.ComponentName
import android.content.Intent
import android.os.ParcelFileDescriptor.AutoCloseInputStream
import androidx.annotation.StringRes
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.datastore.preferences.core.edit
import androidx.lifecycle.Lifecycle
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import io.github.ladysharkyshark.obelus.MainActivity
import io.github.ladysharkyshark.obelus.R
import io.github.ladysharkyshark.obelus.dataStore
import io.github.ladysharkyshark.obelus.gain.Measure
import io.github.ladysharkyshark.obelus.library.ScanState
import io.github.ladysharkyshark.obelus.obelus
import io.github.ladysharkyshark.obelus.playback.PlaybackService
import io.github.ladysharkyshark.obelus.playback.toMediaItem
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.guava.await
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule

/**
 * Starts the whole app with default settings, an empty queue and [testLibrary]. Tests then use it
 * like a person would: they look for text and descriptions on the screen, and tap, swipe and drag.
 *
 * This resets the settings and the queue of the debug app.
 */
abstract class AppTest {
    // The app starts by itself below, once its settings are in place.
    @get:Rule val compose = createEmptyComposeRule()

    protected val instrumentation = InstrumentationRegistry.getInstrumentation()
    protected val app = instrumentation.targetContext.obelus
    protected lateinit var activity: ActivityScenario<MainActivity>

    /** What the app's own player shows, seen from outside. */
    protected lateinit var player: Player

    @Before
    fun startApp() {
        shell("appops set ${app.packageName} MANAGE_EXTERNAL_STORAGE allow")
        runBlocking {
            app.dataStore.edit { it.clear() }
            app.settings.gainMeasure.set(Measure.NOTHING_NEW)
            // Tests must never bother real servers.
            app.settings.internet.set(false)
            app.musicBrainz.server = "http://127.0.0.1:1"
            app.listenBrainz.server = "http://127.0.0.1:1"
            app.coverArtArchive.server = "http://127.0.0.1:1"
            app.catalogs.deezer = "http://127.0.0.1:1"
            app.catalogs.apple = "http://127.0.0.1:1"
            app.settings.libraryFolder.set(testLibrary.path)
        }
        activity = ActivityScenario.launch(Intent(app, MainActivity::class.java))
        // Android only lets a visible app start the service.
        val token = SessionToken(app, ComponentName(app, PlaybackService::class.java))
        player = onMain { MediaController.Builder(app, token).buildAsync().await() }
        onMain {
            // Otherwise the next queue plays by itself after a test that played something.
            player.pause()
            player.shuffleModeEnabled = false
            player.repeatMode = Player.REPEAT_MODE_OFF
            player.clearMediaItems()
        }
        eventually("the library is scanned") {
            app.scanner.state.value == ScanState.Idle && app.albums.value?.size == testAlbums.size
        }
    }

    @After
    fun stopApp() {
        activity.close()
        // The app's own work ends on the next frame. Without one, Compose would end it later, and
        // on a thread where the player can't be used.
        compose.mainClock.advanceTimeByFrame()
        onMain {
            player.stop()
            player.clearMediaItems()
            player.release()
        }
    }

    /** Puts an album in the queue, paused at its first song. */
    protected fun queue(album: String) = onMain {
        val folder = app.albums.value!!.single { it.title == album }.folder
        val songs = app.database.library().songsOfAlbum(folder).first()
        player.setMediaItems(songs.map { it.toMediaItem() })
        player.prepare()
    }

    /** Opens the player from the small one at the bottom. */
    protected fun openPlayer() {
        // The player only has metadata of its own once the service has answered.
        tapText(onMain { player.currentMediaItem!!.mediaMetadata.title.toString() })
        waitForPlayerPage()
    }

    /** Turns the player's page with its button. */
    protected fun openQueuePage() {
        tap(R.string.queue)
        waitForQueuePage()
    }

    protected fun waitForQueuePage() {
        eventually("the queue is open") {
            isOnScreen(hasContentDescription(string(R.string.back_to_player)))
        }
        compose.waitForIdle()
    }

    protected fun waitForPlayerPage() =
        eventually("the player's page is open") {
            isOnScreen(hasContentDescription(string(R.string.position)))
        }

    /** Whether something is where it can be touched. Pages also exist while they are swiped away. */
    protected fun isOnScreen(matcher: SemanticsMatcher): Boolean {
        val screen = compose.onRoot().fetchSemanticsNode().boundsInRoot
        return compose.onAllNodes(matcher).fetchSemanticsNodes().any {
            val bounds = it.boundsInRoot
            bounds.width > 0 && bounds.height > 0 && screen.contains(bounds.center)
        }
    }

    protected fun string(@StringRes id: Int, vararg arguments: Any) = app.getString(id, *arguments)

    protected fun tap(@StringRes description: Int) {
        compose.onNodeWithContentDescription(string(description)).performClick()
    }

    protected fun tapText(text: String) {
        waitForText(text)
        compose.onNode(hasText(text)).performClick()
    }

    protected fun tapInDialog(text: String) {
        compose.onNode(hasText(text) and hasAnyAncestor(isDialog())).performClick()
    }

    protected fun isShown(text: String, substring: Boolean = false) =
        compose.onAllNodes(hasText(text, substring)).fetchSemanticsNodes().isNotEmpty()

    protected fun waitForText(text: String) = eventually("“$text” is shown") { isShown(text) }

    protected fun waitForDescription(text: String) =
        eventually("“$text” is shown") {
            compose.onAllNodes(hasContentDescription(text)).fetchSemanticsNodes().isNotEmpty()
        }

    /** An album in the library, which only shows its title as text if it has no cover. */
    protected fun album(title: String) = hasContentDescription(title) or hasText(title)

    /** Android's own Back, which arrives a moment later. */
    protected fun pressBack() {
        assertTrue(instrumentation.uiAutomation.performGlobalAction(GLOBAL_ACTION_BACK))
    }

    /** Leaves for another app and comes back. */
    protected fun switchAppAndBack() {
        activity.moveToState(Lifecycle.State.CREATED)
        activity.moveToState(Lifecycle.State.RESUMED)
    }

    /** The app gets its data from a database and another process, which Compose doesn't wait for. */
    protected fun eventually(what: String, condition: () -> Boolean) =
        compose.waitUntil(what, timeoutMillis = 10_000, condition)

    protected fun <T> eventuallyEquals(what: String, expected: T, actual: () -> T) {
        runCatching { eventually(what) { actual() == expected } }
        assertEquals(what, expected, actual())
    }

    protected fun <T> onMain(block: suspend () -> T): T =
        runBlocking(Dispatchers.Main) { withTimeout(10.seconds) { block() } }

    protected fun shell(command: String): String =
        AutoCloseInputStream(instrumentation.uiAutomation.executeShellCommand(command))
            .bufferedReader()
            .use { it.readText() }
}
