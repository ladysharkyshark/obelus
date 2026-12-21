package io.github.ladysharkyshark.obelus.gain

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor.AudioFormat
import androidx.media3.common.audio.AudioProcessor.StreamMetadata
import androidx.media3.common.audio.AudioProcessor.UnhandledAudioFormatException
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/**
 * Plays each song at its own volume, and limits the peaks of those that get louder.
 *
 * The volume changes exactly where the next song starts, because Media3 flushes the processor
 * there. The output is floating point: turning 16-bit samples down would otherwise lose detail.
 *
 * @param gainOf the gain in dB for the song that [StreamMetadata] describes. Called on the playback
 *   thread, at the start of a song and after [refresh].
 */
@OptIn(UnstableApi::class)
class GainProcessor(private val gainOf: (StreamMetadata) -> Float) : BaseAudioProcessor() {
    @Volatile private var stale = false
    private var song = StreamMetadata.DEFAULT

    private var volume = 1f
    private var targetVolume = 1f
    private var volumeStep = 0f

    private var frame = FloatArray(0)
    private lateinit var limiter: Limiter
    /** Frames that the limiter has yet to be filled with before real ones come out. */
    private var framesToSkip = 0
    private var framesInLimiter = 0

    /** Asks for the gain again, and moves to it smoothly. Can be called from any thread. */
    fun refresh() {
        stale = true
    }

    override fun onConfigure(inputAudioFormat: AudioFormat): AudioFormat {
        if (inputAudioFormat.encoding != C.ENCODING_PCM_16BIT) {
            throw UnhandledAudioFormatException(inputAudioFormat)
        }
        return AudioFormat(
            inputAudioFormat.sampleRate,
            inputAudioFormat.channelCount,
            C.ENCODING_PCM_FLOAT,
        )
    }

    override fun onFlush(streamMetadata: StreamMetadata) {
        if (inputAudioFormat == AudioFormat.NOT_SET) return
        song = streamMetadata
        stale = false
        volume = volumeOf(song)
        targetVolume = volume

        frame = FloatArray(inputAudioFormat.channelCount)
        limiter = Limiter(inputAudioFormat.sampleRate, inputAudioFormat.channelCount)
        framesToSkip = limiter.delayFrames
        framesInLimiter = 0
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        if (!inputBuffer.hasRemaining()) return
        if (stale) {
            stale = false
            targetVolume = volumeOf(song)
            volumeStep = (targetVolume - volume) / (inputAudioFormat.sampleRate * RAMP_MS / 1000)
        }
        val frames = inputBuffer.remaining() / inputAudioFormat.bytesPerFrame
        val output = replaceOutputBuffer(frames * outputAudioFormat.bytesPerFrame)
        repeat(frames) {
            if (volume != targetVolume) {
                val next = volume + volumeStep
                volume = if (volumeStep > 0) min(next, targetVolume) else max(next, targetVolume)
            }
            for (channel in frame.indices) frame[channel] = inputBuffer.short / 32768f * volume
            process(output)
            framesInLimiter = min(framesInLimiter + 1, limiter.delayFrames)
        }
        output.flip()
    }

    /**
     * Brings out the end of the song, which is still in the limiter. This has to wait until now,
     * because earlier output may not have been read yet when the end of the stream is announced.
     */
    override fun getOutput(): ByteBuffer {
        if (super.isEnded() && framesInLimiter > 0) {
            val output = replaceOutputBuffer(framesInLimiter * outputAudioFormat.bytesPerFrame)
            // A song shorter than the delay still has to be moved through all of it.
            repeat(framesToSkip + framesInLimiter) {
                frame.fill(0f)
                process(output)
            }
            framesInLimiter = 0
            output.flip()
        }
        return super.getOutput()
    }

    override fun isEnded(): Boolean = super.isEnded() && framesInLimiter == 0

    private fun process(output: ByteBuffer) {
        limiter.process(frame)
        if (framesToSkip > 0) framesToSkip-- else for (sample in frame) output.putFloat(sample)
    }

    private fun volumeOf(song: StreamMetadata): Float = 10f.pow(gainOf(song) / 20)

    private companion object {
        const val RAMP_MS = 50
    }
}
