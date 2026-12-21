package io.github.ladysharkyshark.obelus.gain

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessingPipeline
import androidx.media3.common.audio.AudioProcessor.AudioFormat
import androidx.media3.common.audio.AudioProcessor.StreamMetadata
import androidx.media3.common.util.UnstableApi
import com.google.common.collect.ImmutableList
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

private const val HALF = -6.0206f
private const val DOUBLE = 6.0206f

/** Drives the processor through Media3's own pipeline, in the way that its audio sink does. */
@OptIn(UnstableApi::class)
class GainProcessorTest {
    private var gain = 0f
    private val processor = GainProcessor { gain }
    private val pipeline = AudioProcessingPipeline(ImmutableList.of(processor))
    private val output = mutableListOf<Float>()

    private fun start(gain: Float) {
        this.gain = gain
        val format = pipeline.configure(AudioFormat(48000, 2, C.ENCODING_PCM_16BIT))
        assertEquals(AudioFormat(48000, 2, C.ENCODING_PCM_FLOAT), format)
        pipeline.flush(StreamMetadata.DEFAULT)
    }

    private fun play(frames: Int, sample: (Int) -> Int) {
        val input = ByteBuffer.allocateDirect(frames * 4).order(ByteOrder.nativeOrder())
        repeat(frames * 2) { input.putShort(sample(it).toShort()) }
        input.flip()
        while (input.hasRemaining()) {
            pipeline.queueInput(input)
            read()
        }
    }

    private fun end() {
        // Announced before the last output is read, as the sink may do.
        pipeline.queueEndOfStream()
        repeat(3) { read() }
        assertTrue(pipeline.isEnded)
    }

    private fun read() {
        while (true) {
            val buffer = pipeline.output
            if (!buffer.hasRemaining()) return
            while (buffer.hasRemaining()) output += buffer.float
        }
    }

    @Test
    fun withoutGainEverySampleComesOutUnchanged() {
        start(0f)
        repeat(5) { block -> play(960) { (block * 1920 + it) * 3 - 16000 } }
        end()
        assertEquals(List(9600) { (it * 3 - 16000) / 32768f }, output)
    }

    @Test
    fun volumeChangesExactlyBetweenSongs() {
        start(HALF)
        play(1000) { 8000 }
        end()
        start(DOUBLE)
        play(1000) { 8000 }
        end()
        assertEquals(4000, output.size)
        output.take(2000).forEach { assertEquals(4000 / 32768f, it, 1e-5f) }
        output.drop(2000).forEach { assertEquals(16000 / 32768f, it, 1e-5f) }
    }

    @Test
    fun songsShorterThanTheLimiterDelaySurvive() {
        start(0f)
        play(10) { it + 1 }
        end()
        assertEquals(List(20) { (it + 1) / 32768f }, output)
    }

    @Test
    fun loudSongsAreLimited() {
        start(DOUBLE)
        play(4800) { if (it % 200 < 100) 30000 else -30000 }
        end()
        assertEquals(9600, output.size)
        assertTrue(output.all { abs(it) <= 1.00001f })
        assertTrue(output.drop(1000).all { abs(it) > 0.9f })
    }

    @Test
    fun refreshMovesToTheNewGainSmoothly() {
        start(0f)
        play(960) { 16384 }
        gain = HALF
        processor.refresh()
        play(4800) { 16384 }
        end()
        assertEquals(0.5f, output.first(), 0f)
        assertEquals(0.25f, output.last(), 1e-5f)
        assertTrue(output.zipWithNext { a, b -> abs(a - b) }.max() < 0.001f)
    }

    @Test
    fun seekingDropsWhatIsInTheLimiter() {
        start(0f)
        play(960) { 1000 }
        output.clear()
        pipeline.flush(StreamMetadata.DEFAULT)
        play(960) { 2000 }
        end()
        assertEquals(List(1920) { 2000 / 32768f }, output)
    }
}
