package io.github.ladysharkyshark.obelus.gain

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min

/**
 * Keeps samples within full scale, give or take rounding errors, by turning the volume down smoothly around peaks. Doesn't change
 * audio that has none.
 *
 * It has to know about peaks before they arrive, so the output is [delayFrames] behind the input.
 */
class Limiter(sampleRate: Int, private val channels: Int) {
    val delayFrames = sampleRate * LOOKAHEAD_MS / 1000

    /** One more than the delay, so that the window holds both the newest and the oldest frame. */
    private val window = delayFrames + 1
    private val release = 1 - exp(-1000f / (RELEASE_MS * sampleRate))

    private val delayed = FloatArray(window * channels)
    private val smoothed = FloatArray(window) { 1f }
    private var sum = window.toDouble()
    private var gain = 1f
    private var frame = 0L

    /** The lowest volumes in the window, ascending, and the frames that need them. A ring. */
    private val lows = FloatArray(window)
    private val lowFrames = LongArray(window)
    private var firstLow = 0
    private var lowCount = 0

    /** Takes in one frame, and replaces it with the one from [delayFrames] ago. */
    fun process(samples: FloatArray) {
        var peak = 0f
        for (channel in 0 until channels) peak = max(peak, abs(samples[channel]))

        // Go down at once to the lowest volume that any frame in the window needs, but back up
        // slowly. The average over the window then turns each step down into a ramp, which ends
        // exactly when the frame that needs it comes out.
        gain = min(lowest(if (peak > 1f) 1 / peak else 1f), gain + (1 - gain) * release)
        val position = (frame % window).toInt()
        sum += gain - smoothed[position]
        smoothed[position] = gain
        val average = (sum / window).toFloat()

        val oldest = ((frame + 1) % window).toInt()
        for (channel in 0 until channels) {
            delayed[position * channels + channel] = samples[channel]
            samples[channel] = delayed[oldest * channels + channel] * average
        }
        frame++
    }

    private fun lowest(newest: Float): Float {
        if (lowCount > 0 && lowFrames[firstLow] <= frame - window) {
            firstLow = (firstLow + 1) % window
            lowCount--
        }
        // Earlier frames that need less than the newest one don't matter anymore.
        while (lowCount > 0 && lows[(firstLow + lowCount - 1) % window] >= newest) lowCount--
        val end = (firstLow + lowCount) % window
        lows[end] = newest
        lowFrames[end] = frame
        lowCount++
        return lows[firstLow]
    }

    private companion object {
        const val LOOKAHEAD_MS = 5
        const val RELEASE_MS = 100
    }
}
