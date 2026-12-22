package io.github.ladysharkyshark.obelus.ui

import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.isOn
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import io.github.ladysharkyshark.obelus.R
import io.github.ladysharkyshark.obelus.Visualizer
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class VisualizerTest : AppTest() {
    @Test
    fun holdingItsButtonLetsAnotherOneBeChosen() {
        queue(shortAlbum.title)
        openPlayer()
        val button = compose.onNodeWithContentDescription(string(R.string.visualizer))
        button.assertIsOff()
        button.performTouchInput { longClick() }
        tapText(string(R.string.visualizer_ink))
        eventuallyEquals("the visualizer", Visualizer.Ink) {
            runBlocking { app.settings.visualizer.first() }
        }
        eventuallyEquals("shown", true) { runBlocking { app.settings.showVisualizer.first() } }

        // The picture itself has the same description, so only look for the button.
        compose.onNode(hasContentDescription(string(R.string.visualizer)) and isOn()).performClick()
        eventuallyEquals("shown", false) { runBlocking { app.settings.showVisualizer.first() } }
    }

    /** The player's own position stands still for longer than this. */
    @Test
    fun keepsMovingWhileMusicPlays() {
        queue(shortAlbum.title)
        app.musicFrames.startWatching()
        try {
            onMain { player.play() }
            eventually("the music is analyzed") { onMain { app.musicFrames.current(0) } != null }
            val clocks = onMain {
                List(200) {
                    delay(10)
                    app.musicFrames.current(0)?.clock
                }
            }
            val moves = clocks.zipWithNext().count { (last, next) -> last != next }
            assertTrue("moved $moves times: $clocks", moves > 150)
            assertEquals("never moves back", clocks.filterNotNull().sorted(), clocks.filterNotNull())
        } finally {
            app.musicFrames.stopWatching()
            onMain { player.pause() }
        }
    }
}
