package io.github.ladysharkyshark.obelus.visualizer

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Timeline
import androidx.media3.common.audio.AudioProcessor.AudioFormat
import androidx.media3.common.audio.AudioProcessor.StreamMetadata
import androidx.media3.common.audio.AudioProcessor.UnhandledAudioFormatException
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import io.github.ladysharkyshark.obelus.core.Analyzer
import io.github.ladysharkyshark.obelus.core.Frame
import java.nio.ByteBuffer

/**
 * Passes music through unchanged, and has it analyzed for [frames] while somebody is watching.
 *
 * Media3 has a TeeAudioProcessor for listening in, but that doesn't tell which part of which song
 * the samples are.
 */
@OptIn(UnstableApi::class)
class MusicTap(
    private val frames: MusicFrames,
    private val createAnalyzer: (AudioFormat) -> MusicAnalyzer = ::RustAnalyzer,
) : BaseAudioProcessor() {
    private var analyzer: MusicAnalyzer? = null
    private var mediaId: String? = null
    private var startUs = 0L

    /** Sample frames since [startUs]. */
    private var passed = 0L
    /** The value of [passed] where the analyzer started, or null while nobody is watching. */
    private var analyzedFrom: Long? = null

    override fun onConfigure(inputAudioFormat: AudioFormat): AudioFormat {
        if (inputAudioFormat.encoding != C.ENCODING_PCM_FLOAT) {
            throw UnhandledAudioFormatException(inputAudioFormat)
        }
        return inputAudioFormat
    }

    /** Called at the start of every song, and after every jump. */
    override fun onFlush(streamMetadata: StreamMetadata) {
        if (inputAudioFormat == AudioFormat.NOT_SET) return
        if (analyzer?.format != inputAudioFormat) {
            analyzer?.close()
            analyzer = createAnalyzer(inputAudioFormat)
        }
        mediaId = mediaIdOf(streamMetadata)
        startUs = streamMetadata.positionOffsetUs
        passed = 0
        analyzedFrom = null
    }

    override fun onReset() {
        analyzer?.close()
        analyzer = null
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        if (!inputBuffer.hasRemaining()) return
        val sampleFrames = inputBuffer.remaining() / inputAudioFormat.bytesPerFrame
        if (frames.isWatched) analyze(inputBuffer.duplicate()) else analyzedFrom = null
        passed += sampleFrames
        replaceOutputBuffer(inputBuffer.remaining()).put(inputBuffer).flip()
    }

    private fun analyze(samples: ByteBuffer) {
        val analyzer = analyzer ?: return
        val mediaId = mediaId ?: return
        val from = analyzedFrom ?: passed.also {
            analyzer.restart()
            analyzedFrom = it
        }
        val bytes = ByteArray(samples.remaining()).also(samples::get)
        for (frame in analyzer.push(bytes)) {
            val sample = from + frame.sample.toLong()
            val us = startUs + sample * C.MICROS_PER_SECOND / inputAudioFormat.sampleRate
            frames.add(MusicPosition(mediaId, us), frame)
        }
    }

    private fun mediaIdOf(stream: StreamMetadata): String? {
        val period = stream.periodUid ?: return null
        val window = stream.timeline.getPeriodByUid(period, Timeline.Period()).windowIndex
        return stream.timeline.getWindow(window, Timeline.Window()).mediaItem.mediaId
    }
}

/** The Rust [Analyzer], which tests on a PC can't load. */
interface MusicAnalyzer : AutoCloseable {
    val format: AudioFormat

    fun push(samples: ByteArray): List<Frame>

    fun restart()
}

@OptIn(UnstableApi::class)
private class RustAnalyzer(override val format: AudioFormat) : MusicAnalyzer {
    private val analyzer = Analyzer(format.sampleRate.toUInt(), format.channelCount.toUInt())

    override fun push(samples: ByteArray) = analyzer.push(samples)

    override fun restart() = analyzer.restart()

    override fun close() = analyzer.close()
}
