package io.github.ladysharkyshark.obelus.gain

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import kotlin.random.Random
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

private const val RATE = 48000

class LimiterTest {
    private fun limit(input: FloatArray): FloatArray {
        val limiter = Limiter(RATE, channels = 1)
        val frame = FloatArray(1)
        val padded = input + FloatArray(limiter.delayFrames)
        return FloatArray(padded.size) {
            frame[0] = padded[it]
            limiter.process(frame)
            frame[0]
        }.drop(limiter.delayFrames).toFloatArray()
    }

    private fun sine(frames: Int, volume: (Int) -> Float) =
        FloatArray(frames) { (sin(2 * PI * 441 * it / RATE) * volume(it)).toFloat() }

    @Test
    fun leavesAudioWithoutPeaksAlone() {
        val input = sine(RATE) { 1f }
        assertArrayEquals(input, limit(input), 0f)
    }

    /** The limiter ends in a hard clip for rounding errors, which must not do the actual work. */
    @Test
    fun turnsPeaksDownWithoutClippingThem() {
        val input = sine(RATE) { if (it in 10_000..20_000) 3f else 0.5f }
        val output = limit(input)
        val gains = input.indices.filter { abs(input[it]) > 0.1f }.map { output[it] / input[it] }

        assertTrue(output.all { abs(it) <= 1f })
        assertTrue(output.count { abs(it) > 0.9999f } < 300)
        assertEquals(1f, gains.first(), 0f)
        // Neighbouring samples get nearly the same volume, so the wave keeps its shape.
        assertTrue(gains.zipWithNext { a, b -> abs(a - b) }.max() < 0.05f)
        assertEquals("recovers", 1f, gains.last(), 0.01f)
    }

    @Test
    fun neverNeedsTheHardClip() {
        val random = Random(1)
        val limiter = Limiter(RATE, channels = 2)
        val inputs = List(RATE) { FloatArray(2) { random.nextFloat() * if (random.nextInt(50) == 0) 8f else 1f } }
        // Slightly quieter than full scale, so that anything at full scale must have been clipped.
        val clipped = inputs.count { input ->
            val frame = input.copyOf()
            limiter.process(frame)
            frame.any { it > 1f }
        }
        assertEquals(0, clipped)
    }
}
