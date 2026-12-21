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
private const val FULL_SCALE = 1.00001f // With room for rounding errors.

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

    @Test
    fun turnsLoudPassagesDownSmoothly() {
        val input = sine(RATE) { if (it in 10_000..20_000) 3f else 0.5f }
        val output = limit(input)
        val gains = input.indices.filter { abs(input[it]) > 0.1f }.map { output[it] / input[it] }

        assertTrue(output.all { abs(it) <= FULL_SCALE })
        assertEquals(1f, gains.first(), 0f)
        // Neighbouring samples get nearly the same volume, so the wave keeps its shape.
        assertTrue(gains.zipWithNext { a, b -> abs(a - b) }.max() < 0.05f)
        assertEquals("recovers", 1f, gains.last(), 0.01f)
    }

    @Test
    fun catchesEveryPeakInNoise() {
        val random = Random(1)
        val input =
            FloatArray(RATE) {
                val volume = if (random.nextInt(50) == 0) 8f else 1f
                (random.nextFloat() * 2 - 1) * volume
            }
        assertTrue(input.count { abs(it) > 1 } > 500)
        assertTrue(limit(input).all { abs(it) <= FULL_SCALE })
    }
}
