package io.github.ladysharkyshark.obelus.gain

import android.content.Context
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.AudioProcessor.StreamMetadata
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import io.github.ladysharkyshark.obelus.core.GainSettings
import io.github.ladysharkyshark.obelus.core.Levels
import io.github.ladysharkyshark.obelus.core.playbackGain

/** The levels of a song, and the album it belongs to. */
data class SongLevels(val album: String, val levels: Levels)

/**
 * Connects ReplayGain to a player: build it with [renderersFactory], and add this as a listener.
 *
 * The gain of a song is settled when it starts, so that new measurements never change the volume
 * in the middle of it. New [settings] do.
 */
@OptIn(UnstableApi::class)
class GainController : Player.Listener {
    internal val processor = GainProcessor(::gainOf)
    @Volatile private var shuffle = false

    /** By media ID. Empty until the library has been read. */
    @Volatile
    var songs: Map<String, SongLevels> = emptyMap()
        set(value) {
            val first = field.isEmpty()
            field = value
            if (first) processor.refresh()
        }

    @Volatile
    var settings: GainSettings? = null
        set(value) {
            field = value
            processor.refresh()
        }

    fun renderersFactory(context: Context) =
        object : DefaultRenderersFactory(context) {
            override fun buildAudioSink(
                context: Context,
                enableFloatOutput: Boolean,
                enableAudioOutputPlaybackParams: Boolean,
            ): AudioSink =
                DefaultAudioSink.Builder(context)
                    .setEnableAudioOutputPlaybackParameters(enableAudioOutputPlaybackParams)
                    .setAudioProcessorChain(chain)
                    .build()
        }

    /** Media3's own processors only take 16-bit audio, so they have to go before ours. */
    private val chain = object : DefaultAudioSink.DefaultAudioProcessorChain() {
        private val processors = super.getAudioProcessors() + processor

        override fun getAudioProcessors(): Array<AudioProcessor> = processors
    }

    override fun onShuffleModeEnabledChanged(shuffleModeEnabled: Boolean) {
        shuffle = shuffleModeEnabled
    }

    private fun gainOf(stream: StreamMetadata): Float {
        val settings = settings ?: return 0f
        val period = stream.periodUid ?: return 0f
        val timeline = stream.timeline
        val index = timeline.getPeriodByUid(period, Timeline.Period()).windowIndex
        val songs = songs
        fun songAt(index: Int): SongLevels? {
            if (index == C.INDEX_UNSET) return null
            return songs[timeline.getWindow(index, Timeline.Window()).mediaItem.mediaId]
        }

        val song = songAt(index)
        val neighbours =
            listOf(
                timeline.getPreviousWindowIndex(index, Player.REPEAT_MODE_OFF, shuffle),
                timeline.getNextWindowIndex(index, Player.REPEAT_MODE_OFF, shuffle),
            )
        val inAlbum = song != null && neighbours.any { songAt(it)?.album == song.album }
        return playbackGain(song?.levels ?: Levels(null, null), settings, inAlbum)
    }
}
