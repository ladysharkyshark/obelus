package io.github.ladysharkyshark.obelus.visualizer

import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SmoothPositionTest {
    private val smooth = SmoothPosition()

    private fun at(us: Long, nowUs: Long, song: String = "a", speed: Float = 1f) =
        smooth.at(MusicPosition(song, us), nowUs * 1000, speed).us

    /** Media3 may only report where it is every few hundred milliseconds. */
    @Test
    fun movesEvenlyBetweenReports() {
        var last = at(0, 0)
        for (now in 8_333L..5_000_000L step 8_333) {
            val position = at(now / 170_000 * 170_000, now)
            assertTrue("at $now: $position", abs(position - now) < 10_000)
            assertTrue("from $last to $position", position - last in 5_000..17_000)
            last = position
        }
    }

    @Test
    fun followsJumpsAndNewSongs() {
        at(1_000_000, 0)
        assertEquals(30_000_000, at(30_000_000, 10_000))
        assertEquals(2_000_000, at(2_000_000, 20_000))
        assertEquals(0, at(0, 30_000, song = "b"))
    }

    @Test
    fun aPauseDoesNotCount() {
        at(1_000_000, 0)
        assertEquals(1_010_000, at(1_010_000, 60_000_000))
    }

    @Test
    fun followsTheSpeed() {
        at(0, 0)
        assertEquals(20_000, at(0, 10_000, speed = 2f))
    }
}
