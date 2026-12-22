package io.github.ladysharkyshark.obelus.ui

import io.github.ladysharkyshark.obelus.R
import io.github.ladysharkyshark.obelus.Visualizer
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Test

class VisualizerTest : AppTest() {
    @Test
    fun anotherOneCanBeChosenInThePlayer() {
        queue(shortAlbum.title)
        openPlayer()
        tap(R.string.visualizer)
        waitForDescription(string(R.string.change_visualizer))
        tap(R.string.change_visualizer)
        tapText(string(R.string.visualizer_ink))
        eventuallyEquals("the visualizer", Visualizer.Ink) {
            runBlocking { app.settings.visualizer.first() }
        }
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
        } finally {
            app.musicFrames.stopWatching()
            onMain { player.pause() }
        }
    }
}
