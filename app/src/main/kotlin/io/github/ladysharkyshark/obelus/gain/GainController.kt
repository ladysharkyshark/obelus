package io.github.ladysharkyshark.obelus.gain

import android.content.Context
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.AudioProcessor.StreamMetadata
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.RenderersFactory
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import io.github.ladysharkyshark.obelus.core.GainSettings
import io.github.ladysharkyshark.obelus.core.Levels
import io.github.ladysharkyshark.obelus.core.playbackGain
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch

/** The levels of a song, and the album it belongs to. */
data class SongLevels(val album: String, val levels: Levels)

/**
 * Applies ReplayGain to a player that is built with [renderersFactory].
 *
 * The gain of a song is settled when it starts, so that new measurements never change the volume
 * in the middle of it. New [settings] do.
 */
@OptIn(UnstableApi::class)
class GainController(settings: GainSettings) {
    internal val processor = GainProcessor(::gainOf)

    /** By media ID. Empty until the library has been read. */
    @Volatile
    var songs: Map<String, SongLevels> = emptyMap()
        set(value) {
            val first = field.isEmpty()
            field = value
            if (first) processor.refresh()
        }

    @Volatile
    var settings: GainSettings = settings
        set(value) {
            field = value
            processor.refresh()
        }

    /** The processors in [after] get the music as it will be heard. */
    fun renderersFactory(context: Context, vararg after: AudioProcessor): RenderersFactory {
        val chain = processorChain(after)
        return object : DefaultRenderersFactory(context) {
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
    }

    /** Media3's own processors only take 16-bit audio, so they have to go before ours. */
    private fun processorChain(after: Array<out AudioProcessor>) =
        object : DefaultAudioSink.DefaultAudioProcessorChain() {
            private val processors = super.getAudioProcessors() + processor + after

            override fun getAudioProcessors(): Array<AudioProcessor> = processors
        }

    /** Follows the settings and measurements, and has the albums measured that play next. */
    fun start(
        player: Player,
        meter: LoudnessMeter,
        settings: Flow<GainSettings>,
        scope: CoroutineScope,
    ) {
        scope.launch { settings.collect { this@GainController.settings = it } }
        scope.launch { meter.levels.collect { songs = it } }
        player.addListener(
            object : Player.Listener {
                override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                    val next = player.nextMediaItemIndex
                    val nextItem = if (next == C.INDEX_UNSET) null else player.getMediaItemAt(next)
                    val albums = listOfNotNull(mediaItem, nextItem)
                        .mapNotNull { songs[it.mediaId]?.album }
                        .distinct()
                    scope.launch { albums.forEach { meter.measureAlbumIn(it) } }
                }
            }
        )
    }

    private fun gainOf(stream: StreamMetadata): Float {
        val period = stream.periodUid ?: return 0f
        val timeline = stream.timeline
        val index = timeline.getPeriodByUid(period, Timeline.Period()).windowIndex
        val songs = songs
        fun songAt(index: Int): SongLevels? {
            if (index == C.INDEX_UNSET) return null
            return songs[timeline.getWindow(index, Timeline.Window()).mediaItem.mediaId]
        }

        // Shuffling reorders the queue itself, so these are also the neighbours in time.
        val song = songAt(index)
        val neighbours =
            listOf(
                timeline.getPreviousWindowIndex(index, Player.REPEAT_MODE_OFF, false),
                timeline.getNextWindowIndex(index, Player.REPEAT_MODE_OFF, false),
            )
        val inAlbum = song != null && neighbours.any { songAt(it)?.album == song.album }
        return playbackGain(song?.levels ?: Levels(null, null), settings, inAlbum)
    }
}
