package io.github.ladysharkyshark.obelus.ui

import android.app.UiModeManager
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.test.swipeUp
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.ladysharkyshark.obelus.CoverTap
import io.github.ladysharkyshark.obelus.Level
import io.github.ladysharkyshark.obelus.LibraryOrder
import io.github.ladysharkyshark.obelus.PlayRule
import io.github.ladysharkyshark.obelus.QueuePosition
import io.github.ladysharkyshark.obelus.R
import io.github.ladysharkyshark.obelus.core.GainMode
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Settings do what they say, at once. */
@RunWith(AndroidJUnit4::class)
class SettingsTest : AppTest() {
    private val uiMode = app.getSystemService(UiModeManager::class.java)

    @After
    fun followTheSystemAgain() = uiMode.setApplicationNightMode(UiModeManager.MODE_NIGHT_AUTO)

    @Test
    fun queuePositionIsChosenInSettings() {
        tap(R.string.settings)
        tapText(string(R.string.level_advanced))
        waitForText(string(R.string.queue_position_below))
        compose
            .onNode(hasText(string(R.string.queue_position_below)))
            .performScrollTo()
            .performClick()
        tapText(string(R.string.queue_position_right))
        eventuallyEquals("the setting", QueuePosition.Right) {
            runBlocking { app.settings.queuePosition.first() }
        }
        pressBack()

        queue(shortAlbum.title)
        openPlayer()
        compose.onRoot().performTouchInput {
            swipe(Offset(width * 0.9f, centerY), Offset(width * 0.1f, centerY))
        }
        waitForQueuePage()
    }

    @Test
    fun swipingToTheQueueCanBeTurnedOff() {
        queue(shortAlbum.title)
        openPlayer()
        swipeUpThePage()
        waitForQueuePage()
        tap(R.string.back_to_player)
        waitForPlayerPage()

        runBlocking { app.settings.queueSwipe.set(false) }
        eventually("the page can't be swiped") {
            compose.onAllNodes(hasScrollAction()).fetchSemanticsNodes().isEmpty()
        }
        swipeUpThePage()
        waitForPlayerPage()
        openQueuePage()
    }

    @Test
    fun tappingTheCoverCanShowLyrics() {
        runBlocking { app.settings.coverTap.set(CoverTap.Lyrics) }
        queue(shortAlbum.title)
        openPlayer()
        waitForPlayerPage()
        compose.onRoot().performTouchInput { click(Offset(centerX, height * 0.3f)) }
        waitForText("Second line")
    }

    @Test
    fun pureBlackOnlyChangesTheDarkTheme() {
        assertNotEquals("light", Color.Black, backgroundWith(dark = false, pureBlack = true))
        assertNotEquals("dark", Color.Black, backgroundWith(dark = true, pureBlack = false))
        assertEquals("pure black", Color.Black, backgroundWith(dark = true, pureBlack = true))
    }

    @Test
    fun higherLevelsOnlyAddSettings() {
        tap(R.string.settings)
        waitForText(string(R.string.pure_black))
        assertFalse(isShown(string(R.string.springy_motion)))

        // The button below the last setting leads to the next level.
        val name = string(R.string.level_advanced)
        compose
            .onNode(hasText(name, substring = true) and !hasText(name))
            .performScrollTo()
            .performClick()
        waitForText(string(R.string.springy_motion))
        assertTrue(isShown(string(R.string.pure_black)))
        assertFalse(isShown(string(R.string.visualizer_delay)))

        tapText(string(R.string.level_expert))
        waitForText(string(R.string.visualizer_delay))
        assertTrue(isShown(string(R.string.pure_black)))
        assertTrue(isShown(string(R.string.springy_motion)))

        // It is still chosen the next time.
        pressBack()
        waitForDescription(string(R.string.settings))
        tap(R.string.settings)
        waitForText(string(R.string.visualizer_delay))
    }

    @Test
    fun settingsWithoutAnEffectAreHidden() {
        runBlocking { app.settings.level.set(Level.Advanced) }
        tap(R.string.settings)
        waitForText(string(R.string.gain_preamp))
        runBlocking { app.settings.gainMode.set(GainMode.OFF) }
        eventually("the preamp is hidden") { !isShown(string(R.string.gain_preamp)) }
    }

    @Test
    fun searchFindsAndChangesSettingsOfEveryLevel() {
        runBlocking { app.settings.gainMode.set(GainMode.OFF) }
        tap(R.string.settings)
        tap(R.string.search)
        // An option of an expert setting, in another order.
        search("whole down")
        waitForText(string(R.string.gain_clipping))
        waitForText(string(R.string.no_effect_while_off, string(R.string.gain_mode)))
        assertFalse(isShown(string(R.string.pure_black)))

        search("springy")
        tapText(string(R.string.springy_motion))
        eventuallyEquals("the setting", false) {
            runBlocking { app.settings.springyMotion.first() }
        }

        search("qqq")
        waitForText(string(R.string.nothing_found, "qqq"))
    }

    @Test
    fun resettingOnlyChangesWhatIsPicked() {
        val settings = app.settings
        runBlocking {
            settings.pureBlack.set(true)
            settings.playRule.set(PlayRule.Half)
            settings.libraryOrder.set(LibraryOrder.Year)
        }
        tap(R.string.settings)
        waitForText(string(R.string.reset))
        compose.onNode(hasText(string(R.string.reset))).performScrollTo().performClick()
        waitForText(string(R.string.reset_title))
        tapInDialog(string(R.string.pure_black))
        tapInDialog(string(R.string.reset_button))

        eventuallyEquals("the picked one", PlayRule.HalfOrThirtySeconds) {
            runBlocking { settings.playRule.first() }
        }
        runBlocking {
            assertTrue(settings.pureBlack.first())
            assertEquals(LibraryOrder.Year, settings.libraryOrder.first())
            assertEquals(testLibrary.path, settings.libraryFolder.first())
        }
    }

    private fun search(text: String) {
        eventually("the search is open") {
            compose.onAllNodes(hasSetTextAction()).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNode(hasSetTextAction()).performTextReplacement(text)
    }

    /** Starts above the edge of the screen, which belongs to Android. */
    private fun swipeUpThePage() {
        compose.onRoot().performTouchInput { swipeUp(startY = height * 0.8f, endY = height * 0.2f) }
    }

    /** The color of the library's left edge, where nothing else is. */
    private fun backgroundWith(dark: Boolean, pureBlack: Boolean): Color {
        uiMode.setApplicationNightMode(
            if (dark) UiModeManager.MODE_NIGHT_YES else UiModeManager.MODE_NIGHT_NO
        )
        runBlocking { app.settings.pureBlack.set(pureBlack) }
        // The app restarts its activity for the first one.
        eventuallyEquals("dark mode", dark) {
            var isDark = false
            activity.onActivity { isDark = it.resources.configuration.isNightModeActive }
            isDark
        }
        waitForDescription(shortAlbum.title)
        compose.mainClock.advanceTimeBy(1_000)
        compose.waitForIdle()
        val image = compose.onRoot().captureToImage().asAndroidBitmap()
        return Color(image.getPixel(2, image.height / 2))
    }
}
