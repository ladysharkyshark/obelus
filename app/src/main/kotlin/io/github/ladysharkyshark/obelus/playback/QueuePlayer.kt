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

    /** Whether shuffling leaves the songs before the current one where they are. */
    var shuffleUpcomingOnly = false

    /**
     * The queue that Media3 is about to set again, because it was asked to play right after the
     * service started. That doesn't end shuffling.
     */
    var resuming: List<MediaItem>? = null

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
        // Shuffling was switched on for an empty queue, so it applies to all of the next one.
        val shuffle = originalOrder != null && player.mediaItemCount == 0
        if (mediaItems != resuming) originalOrder = null
        resuming = null
        super.handleSetMediaItems(mediaItems, startIndex, startPositionMs)
        if (shuffle) shuffle(upcomingOnly = false)
        return Futures.immediateVoidFuture()
    }

    override fun handleRemoveMediaItems(fromIndex: Int, toIndex: Int): ListenableFuture<*> {
        super.handleRemoveMediaItems(fromIndex, toIndex)
        if (player.mediaItemCount == 0) originalOrder = null
        return Futures.immediateVoidFuture()
    }

    /** Also pauses, because ExoPlayer would otherwise go on by itself once it is prepared again. */
    override fun handleStop(): ListenableFuture<*> {
        player.pause()
        return super.handleStop()
    }

    override fun handleSetShuffleModeEnabled(shuffleModeEnabled: Boolean): ListenableFuture<*> {
        val original = originalOrder
        if (shuffleModeEnabled && original == null) {
            shuffle(shuffleUpcomingOnly)
        } else if (!shuffleModeEnabled && original != null) {
            originalOrder = null
            val ids = List(player.mediaItemCount) { player.getMediaItemAt(it).mediaId }
            reorder(unshuffledOrder(ids, player.currentMediaItemIndex, original))
        }
        return Futures.immediateVoidFuture()
    }

    private fun shuffle(upcomingOnly: Boolean) {
        val queue = 0 until player.mediaItemCount
        val current = player.currentMediaItemIndex
        originalOrder = queue.map { player.getMediaItemAt(it).mediaId }
        reorder(
            if (upcomingOnly) queue.take(current + 1) + queue.drop(current + 1).shuffled()
            else listOf(current) + (queue - current).shuffled()
        )
    }

    /** Replaces everything around the current song, which keeps playing. */
    private fun reorder(order: List<Int>) {
        if (player.mediaItemCount == 0) return
        val queue = List(player.mediaItemCount) { player.getMediaItemAt(it) }
        val current = player.currentMediaItemIndex
        val split = order.indexOf(current)
        val after = order.drop(split + 1).map { queue[it] }
        val before = order.take(split).map { queue[it] }
        player.replaceMediaItems(current + 1, queue.size, after)
        player.replaceMediaItems(0, current, before)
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
