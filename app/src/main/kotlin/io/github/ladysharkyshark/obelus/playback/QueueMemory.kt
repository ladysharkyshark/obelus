package io.github.ladysharkyshark.obelus.playback

import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import io.github.ladysharkyshark.obelus.library.LibraryDatabase
import io.github.ladysharkyshark.obelus.library.QueueItem
import io.github.ladysharkyshark.obelus.library.QueueState
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Stores every change to the queue. Runs until cancelled. */
suspend fun rememberQueue(player: QueuePlayer, database: LibraryDatabase) = coroutineScope {
    // Conflated, so that several quick changes are stored once.
    val songsChanged = Channel<Unit>(Channel.CONFLATED)
    val stateChanged = Channel<Unit>(Channel.CONFLATED)
    player.addListener(
        object : Player.Listener {
            override fun onTimelineChanged(timeline: Timeline, reason: Int) {
                if (reason == Player.TIMELINE_CHANGE_REASON_PLAYLIST_CHANGED) {
                    songsChanged.trySend(Unit)
                }
            }

            override fun onEvents(player: Player, events: Player.Events) {
                stateChanged.trySend(Unit)
            }
        }
    )
    launch {
        for (change in songsChanged) {
            delay(200.milliseconds)
            val songs = List(player.mediaItemCount) { player.getMediaItemAt(it).mediaId }
            val original = player.originalOrder.orEmpty()
            database.queue().saveSongs(songs.toItems(false) + original.toItems(true))
        }
    }
    launch {
        for (change in stateChanged) {
            delay(200.milliseconds)
            saveState(player, database)
        }
    }
    launch {
        while (true) {
            delay(10.seconds)
            if (player.isPlaying) saveState(player, database)
        }
    }
}

private fun List<String>.toItems(original: Boolean) = mapIndexed { position, path ->
    QueueItem(original, position, path)
}

private suspend fun saveState(player: Player, database: LibraryDatabase) {
    database
        .queue()
        .saveState(
            QueueState(
                index = player.currentMediaItemIndex,
                positionMs = player.currentPosition,
                repeatMode = player.repeatMode,
            )
        )
}

/**
 * Puts the queue back that was playing last. Doesn't prepare the player, because Media3 only tells
 * Android about the last song while it isn't.
 */
suspend fun restoreQueue(player: QueuePlayer, database: LibraryDatabase) {
    val state = database.queue().state() ?: return
    val paths = database.queue().songs(original = false)
    val original = database.queue().songs(original = true)
    val songs = database.library().findSongs(paths.distinct()).associateBy { it.path }
    // Something else may have started playing in the meantime.
    if (songs.isEmpty() || player.mediaItemCount > 0) return

    val currentExists = paths.getOrNull(state.index) in songs
    player.repeatMode = state.repeatMode
    player.restore(
        items = paths.mapNotNull { songs[it]?.toMediaItem() },
        // Songs that no longer exist are left out, which moves the others up.
        index =
            paths.take(state.index).count { it in songs }.coerceAtMost(paths.count { it in songs } - 1),
        positionMs = if (currentExists) state.positionMs else C.TIME_UNSET,
        originalOrder = original.ifEmpty { null },
    )
}
