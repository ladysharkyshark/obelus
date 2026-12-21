package io.github.ladysharkyshark.obelus.gain

import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.audio.TeeAudioProcessor
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.ladysharkyshark.obelus.core.Format
import io.github.ladysharkyshark.obelus.core.Gain
import io.github.ladysharkyshark.obelus.core.GainMode
import io.github.ladysharkyshark.obelus.core.GainSettings
import io.github.ladysharkyshark.obelus.core.GainSource
import io.github.ladysharkyshark.obelus.core.Level
import io.github.ladysharkyshark.obelus.core.Levels
import io.github.ladysharkyshark.obelus.core.albumLevels
import io.github.ladysharkyshark.obelus.core.measureAlbum
import java.io.File
import java.nio.ByteBuffer
import kotlin.math.log10
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith

private val CHORDS =
    mapOf(
        "chord.flac" to Format.FLAC,
        "chord.mp3" to Format.MP3,
        "chord.opus" to Format.OPUS,
        // The same audio, with a header that tells players to lower it by 6 dB.
        "chord.quieter.opus" to Format.OPUS,
    )

/**
 * Plays the Rust core's test sounds with Android's own decoders, and checks how loud the result
 * is. Runs on a phone, but silently.
 */
@OptIn(UnstableApi::class)
@RunWith(AndroidJUnit4::class)
class GainTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val gain = GainController()

    @Test
    fun everyFormatPlaysEquallyLoud() {
        val songs = CHORDS.map { (name, format) ->
            val file = file(name)
            val measured = measureAlbum(listOf(file.path)).single()
            assertNull(measured.error)
            val source = GainSource(format, Gain(null, null, null, null, null, null), measured)
            file to SongLevels(name, albumLevels(listOf(source), false).single())
        }
        gain.settings = GainSettings(GainMode.TRACK, preamp = 0f, preservePeaks = false)
        val loudness = play(songs)

        loudness.forEach { assertEquals(loudness.first(), it, 0.2) }
    }

    @Test
    fun automaticUsesAlbumGainOnlyBesideSongsOfTheSameAlbum() {
        val levels = Levels(track = Level(-3f, 1f), album = Level(-9f, 1f))
        val file = file("chord.opus")
        val songs = listOf("A", "A", "B").map { file to SongLevels(it, levels) }
        gain.settings = GainSettings(GainMode.AUTOMATIC, preamp = 0f, preservePeaks = false)
        val (first, second, other) = play(songs)

        assertEquals(first, second, 0.1)
        assertEquals(first + 6, other, 0.1)
    }

    /** Plays the songs in a row, and returns how loud each of them came out, in dB. */
    private fun play(songs: List<Pair<File, SongLevels>>): List<Double> = runBlocking {
        gain.songs = songs.withIndex().associate { (index, song) -> "$index" to song.second }
        val meter = Meter()
        val finished = CompletableDeferred<Unit>()
        withContext(Dispatchers.Main) {
            val player = ExoPlayer.Builder(context, renderersFactory(meter)).build()
            try {
                player.volume = 0f // Comes after the meter.
                player.addListener(
                    object : Player.Listener {
                        override fun onPlaybackStateChanged(playbackState: Int) {
                            if (playbackState == Player.STATE_ENDED) finished.complete(Unit)
                        }

                        override fun onPlayerError(error: PlaybackException) {
                            finished.completeExceptionally(error)
                        }
                    }
                )
                player.setMediaItems(
                    songs.mapIndexed { index, (file, _) ->
                        MediaItem.Builder().setMediaId("$index").setUri(file.path).build()
                    }
                )
                player.prepare()
                player.play()
                withTimeout(120_000) { finished.await() }
            } finally {
                player.release()
            }
        }
        val loudness = meter.songs.filter { it.samples > 0 }.map { it.decibels }
        assertEquals(songs.size, loudness.size)
        loudness
    }

    private fun renderersFactory(meter: Meter) =
        object : DefaultRenderersFactory(context) {
            override fun buildAudioSink(
                context: android.content.Context,
                enableFloatOutput: Boolean,
                enableAudioOutputPlaybackParams: Boolean,
            ) =
                DefaultAudioSink.Builder(context)
                    .setAudioProcessorChain(
                        object : DefaultAudioSink.DefaultAudioProcessorChain() {
                            private val processors =
                                super.getAudioProcessors() +
                                    gain.processor +
                                    TeeAudioProcessor(meter)

                            override fun getAudioProcessors() = processors
                        }
                    )
                    .build()
        }

    private fun file(name: String): File {
        val file = File(context.cacheDir, name)
        instrumentation.context.assets.open(name).use { input ->
            file.outputStream().use { input.copyTo(it) }
        }
        return file
    }

    /** Adds up the energy of each song. Media3 flushes at the start of every one. */
    private class Meter : TeeAudioProcessor.AudioBufferSink {
        class Song {
            var energy = 0.0
            var samples = 0L
            val decibels
                get() = 10 * log10(energy / samples)
        }

        val songs = mutableListOf<Song>()

        override fun flush(sampleRateHz: Int, channelCount: Int, encoding: Int) {
            songs += Song()
        }

        override fun handleBuffer(buffer: ByteBuffer) {
            val song = songs.last()
            val samples = buffer.asFloatBuffer()
            while (samples.hasRemaining()) {
                val sample = samples.get().toDouble()
                song.energy += sample * sample
                song.samples++
            }
        }
    }
}
