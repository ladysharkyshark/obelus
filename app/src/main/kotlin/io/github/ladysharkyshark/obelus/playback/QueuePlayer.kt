package io.github.ladysharkyshark.obelus.playback

import androidx.annotation.OptIn
import androidx.media3.common.ForwardingSimpleBasePlayer
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture

/**
 * Shuffles by really reordering the queue. ExoPlayer would instead keep the queue as it is and jump
 * around in it, so that "play next" and dragging songs would not do what the queue screen shows.
 */
@OptIn(UnstableApi::class)
class QueuePlayer(player: Player) : ForwardingSimpleBasePlayer(player) {
    /** The media IDs in the order from before shuffling. Null while not shuffled. */
    var originalOrder: List<String>? = null
        private set

    fun restore(items: List<MediaItem>, index: Int, positionMs: Long, originalOrder: List<String>?) {
        setMediaItems(items, index, positionMs)
        this.originalOrder = originalOrder
        invalidateState()
    }

    override fun getState(): State =
        super.getState().buildUpon().setShuffleModeEnabled(originalOrder != null).build()

    override fun handleSetMediaItems(
        mediaItems: List<MediaItem>,
        startIndex: Int,
        startPositionMs: Long,
    ): ListenableFuture<*> {
        originalOrder = null
        return super.handleSetMediaItems(mediaItems, startIndex, startPositionMs)
    }

    override fun handleSetShuffleModeEnabled(shuffleModeEnabled: Boolean): ListenableFuture<*> {
        val original = originalOrder
        if (shuffleModeEnabled == (original != null)) return Futures.immediateVoidFuture()

        val queue = List(player.mediaItemCount) { player.getMediaItemAt(it) }
        val ids = queue.map { it.mediaId }
        val current = player.currentMediaItemIndex
        originalOrder = if (shuffleModeEnabled) ids else null
        if (queue.isNotEmpty()) {
            val order =
                if (original == null) listOf(current) + (queue.indices - current).shuffled()
                else unshuffledOrder(ids, current, original)
            // Replaces everything around the current song, which keeps playing.
            val split = order.indexOf(current)
            val after = order.drop(split + 1).map { queue[it] }
            val before = order.take(split).map { queue[it] }
            player.replaceMediaItems(current + 1, queue.size, after)
            player.replaceMediaItems(0, current, before)
        }
        return Futures.immediateVoidFuture()
    }
}

/**
 * The indices of [queue] in the order that undoes shuffling. Songs that were not in the [original]
 * queue play next, because they were added since. Songs can occur more than once.
 */
fun unshuffledOrder(queue: List<String>, current: Int, original: List<String>): List<Int> {
    val places = original.withIndex().groupByTo(HashMap(), { it.value }, { it.index })
    val placeOf = queue.map { places[it]?.removeFirstOrNull() }
    val known = queue.indices.filter { placeOf[it] != null }.sortedBy { placeOf[it] }
    val added = queue.indices.filter { placeOf[it] == null && it != current }

    val split = known.indexOf(current)
    return if (split >= 0) known.take(split + 1) + added + known.drop(split + 1)
    else listOf(current) + added + known
}
