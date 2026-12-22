package io.github.ladysharkyshark.obelus.visualizer

import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SmoothPositionTest {
    private val smooth = SmoothPosition()

    private fun at(us: Long, nowUs: Long, song: String = "a", speed: Float = 1f) =
        smooth.at(MusicPosition(song, us), nowUs * 1000, speed).us

    /** Media3 reports often at first, and then only every few hundred milliseconds. */
    @Test
    fun movesEvenlyBetweenReports() {
        var last = at(0, 0)
        for (now in 8_333L..5_000_000L step 8_333) {
            val report = maxOf(minOf(now, 50_000) / 10_000 * 10_000, now / 170_000 * 170_000)
            val position = at(report, now)
            assertTrue("at $now: $position", abs(position - now) < 10_000)
            if (now > 50_000) {
                assertTrue("from $last to $position", position - last in 5_000..17_000)
            }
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
    fun waitsForTheSoundToStart() {
        for (now in 0L..200_000L step 10_000) assertEquals(0, at(0, now))
        assertEquals(5_000, at(5_000, 210_000))
        assertEquals(15_000, at(5_000, 220_000))
    }

    @Test
    fun aPauseDoesNotCount() {
        at(1_000_000, 0)
        assertEquals(1_010_000, at(1_010_000, 60_000_000))
    }

    @Test
    fun followsTheSpeed() {
        at(0, 0)
        at(10_000, 5_000, speed = 2f)
        assertEquals(30_000, at(10_000, 15_000, speed = 2f))
    }
}
