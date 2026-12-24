package io.github.ladysharkyshark.obelus.discord

import androidx.media3.common.Player
import io.github.ladysharkyshark.obelus.Log
import io.github.ladysharkyshark.obelus.library.LibraryDao
import io.github.ladysharkyshark.obelus.library.Song
import java.io.IOException
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.mapLatest
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject

/** Obelus as Discord knows it, from https://discord.com/developers/applications. Not a secret. */
const val DISCORD_APPLICATION_ID = 1585287171961786533

/** Shows the song that is playing on Discord, while [isAllowed]. */
class DiscordPresence(
    private val library: LibraryDao,
    private val covers: CoverArtArchive,
    private val connection: DiscordConnection,
    private val isAllowed: Flow<Boolean>,
) : Player.Listener {
    private data class Playing(val path: String, val startedAt: Long)

    /** Null while paused. */
    private val playing = MutableStateFlow<Playing?>(null)
    /** By album folder. Null for albums without one. */
    private val knownCovers = mutableMapOf<String, String?>()

    override fun onEvents(player: Player, events: Player.Events) {
        if (
            !events.containsAny(
                Player.EVENT_IS_PLAYING_CHANGED,
                Player.EVENT_PLAY_WHEN_READY_CHANGED,
                Player.EVENT_MEDIA_ITEM_TRANSITION,
                Player.EVENT_POSITION_DISCONTINUITY,
            )
        ) {
            return
        }
        val isLoading = player.playWhenReady && player.playbackState == Player.STATE_BUFFERING
        if (player.isPlaying) {
            val startedAt = System.currentTimeMillis() - player.currentPosition
            playing.value = player.currentMediaItem?.let { Playing(it.mediaId, startedAt) }
        } else if (!isLoading) {
            playing.value = null
        }
    }

    /** Runs until it is canceled, which also takes the song away from Discord. */
    @OptIn(FlowPreview::class, ExperimentalCoroutinesApi::class)
    suspend fun run() =
        connection.show(
            combine(isAllowed, playing) { isAllowed, playing -> playing.takeIf { isAllowed } }
                .distinctUntilChanged()
                // Skipping through songs isn't worth a message each. But a pause can't wait, because
                // the phone may fall asleep right after it.
                .debounce { if (it == null) Duration.ZERO else 1.seconds }
                .mapLatest { playing ->
                    playing?.let { library.findSong(it.path) }?.let {
                        activity(it, playing.startedAt, findCover(it))
                    }
                }
        )

    private suspend fun findCover(song: Song): String? {
        val folder = song.albumFolder
        if (folder !in knownCovers) {
            val album = library.findAlbum(folder) ?: return null
            try {
                knownCovers[folder] = covers.findCover(album.releaseId, album.releaseGroupId)
            } catch (e: IOException) {
                Log.w("DiscordPresence", "No cover this time: $e")
            }
        }
        return knownCovers[folder]
    }
}

/** What Discord shows about a [song] that started at [startedAt], in milliseconds since 1970. */
fun activity(song: Song, startedAt: Long, cover: String?): JsonObject = buildJsonObject {
    put("type", 2) // "Listening to".
    put("name", "Obelus")
    put("status_display_type", 1) // Which text follows that in lists of people: the state.
    if (song.title.isNotBlank()) put("details", text(song.title))
    if (song.artist.isNotBlank()) put("state", text(song.artist))
    putJsonObject("timestamps") {
        put("start", startedAt)
        if (song.durationMs > 0) put("end", startedAt + song.durationMs)
    }
    putJsonObject("assets") {
        if (cover != null) put("large_image", cover)
        if (song.album.isNotBlank()) put("large_text", text(song.album))
    }
}

/** Discord refuses everything if one text is longer than 128 characters, or shorter than 2. */
private fun text(text: String): String {
    val short = text.take(128)
    // Not half of a character, such as an emoji.
    val whole = if (short.last().isHighSurrogate()) short.dropLast(1) else short
    return whole.padEnd(2, '\u200B') // Invisible.
}
