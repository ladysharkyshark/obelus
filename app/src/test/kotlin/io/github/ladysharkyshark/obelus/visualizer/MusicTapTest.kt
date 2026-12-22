package io.github.ladysharkyshark.obelus.visualizer

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessingPipeline
import androidx.media3.common.audio.AudioProcessor.AudioFormat
import androidx.media3.common.audio.AudioProcessor.StreamMetadata
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.source.SinglePeriodTimeline
import androidx.media3.common.MediaItem
import com.google.common.collect.ImmutableList
import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

private const val RATE = 48_000

/** Drives the tap through Media3's own pipeline, in the way that its audio sink does. */
@OptIn(UnstableApi::class)
class MusicTapTest {
    private val frames = MusicFrames()
    private val pipeline =
        AudioProcessingPipeline(ImmutableList.of(MusicTap(frames, ::OnePerCentisecond)))

    /** Has a frame for every 10 ms, and numbers them all with its clock. */
    private class OnePerCentisecond(override val format: AudioFormat) : MusicAnalyzer {
        private var samples = 0
        private var made = 0
        private var total = 0

        override fun push(samples: ByteArray) = buildList {
            this@OnePerCentisecond.samples += samples.size / format.bytesPerFrame
            while ((made + 1) * RATE / 100 <= this@OnePerCentisecond.samples) {
                add(stillFrame.copy(sample = (made++ * RATE / 100).toULong(), clock = total++ / 100f))
            }
        }

        override fun restart() {
            samples = 0
            made = 0
        }

        override fun close() = Unit
    }

    private fun start(song: String, atMs: Long = 0) {
        pipeline.configure(AudioFormat(RATE, 2, C.ENCODING_PCM_FLOAT))
        val item = MediaItem.Builder().setMediaId(song).build()
        val timeline = SinglePeriodTimeline(C.TIME_UNSET, true, false, false, null, item)
        pipeline.flush(
            StreamMetadata.Builder()
                .setTimeline(timeline)
                .setPeriodUid(timeline.getUidOfPeriod(0))
                .setPositionOffsetUs(atMs * 1000)
                .build()
        )
    }

    /** Returns what comes out. */
    private fun play(ms: Int): List<Float> {
        val input =
            ByteBuffer.allocateDirect(ms * RATE / 1000 * 8).order(ByteOrder.nativeOrder())
        while (input.hasRemaining()) input.putFloat(input.position() / 1e6f)
        input.flip()
        val output = mutableListOf<Float>()
        while (input.hasRemaining()) {
            pipeline.queueInput(input)
            val buffer = pipeline.output
            while (buffer.hasRemaining()) output += buffer.float
        }
        return output
    }

    private fun clockAt(song: String, ms: Long) = 
        frames.at(MusicPosition(song, ms * 1000))?.clock

    @Test
    fun passesMusicThroughUnchanged() {
        val expected = List(4 * RATE / 1000 * 2) { it * 4 / 1e6f }
        start("a")
        assertEquals(expected, play(4))
        frames.startWatching()
        assertEquals(expected, play(4))
    }

    @Test
    fun framesAreFoundByPlaceInTheSong() {
        frames.startWatching()
        start("a", atMs = 60_000)
        repeat(5) { play(33) }
        assertEquals(0f, clockAt("a", 60_000))
        // Halfway between two frames.
        assertEquals(0.105f, clockAt("a", 60_105)!!, 1e-5f)
        assertNull(clockAt("a", 0))
        assertNull(clockAt("b", 60_000))
    }

    @Test
    fun theNextSongDoesNotReplaceTheEndOfTheLast() {
        frames.startWatching()
        start("a")
        play(500)
        start("b")
        play(500)
        assertEquals(0.4f, clockAt("a", 400))
        assertEquals(0.9f, clockAt("b", 400))
    }

    @Test
    fun afterJumpingBackTheLaterFrameCounts() {
        frames.startWatching()
        start("a")
        play(500)
        start("a", atMs = 200)
        play(100)
        assertEquals(0.55f, clockAt("a", 250))
    }

    @Test
    fun watchingCanStartInTheMiddleOfASong() {
        start("a")
        play(300)
        frames.startWatching()
        play(200)
        assertNull(clockAt("a", 100))
        assertEquals(0.05f, clockAt("a", 350))

        frames.stopWatching()
        assertNull(clockAt("a", 350))
        play(100)
        frames.startWatching()
        play(100)
        assertEquals(0.2f, clockAt("a", 600))
    }

    @Test
    fun aDelayShowsWhatWasHeardBefore() {
        frames.startWatching()
        start("a")
        play(500)
        frames.heard = { MusicPosition("a", 300_000) }
        assertEquals(0.3f, frames.current(delayMs = 0)?.clock)
        assertEquals(0.1f, frames.current(delayMs = 200)?.clock)
        assertNotNull(frames.current(delayMs = -100))
        assertNull(frames.current(delayMs = -1000))
    }
}
