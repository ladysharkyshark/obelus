package io.github.ladysharkyshark.obelus.visualizer

import io.github.ladysharkyshark.obelus.core.Frame
import kotlin.math.abs

/** A place in a song. */
data class MusicPosition(val mediaId: String, val us: Long)

/**
 * What the music that is about to be heard looks like.
 *
 * The player works ahead: by up to a second, plus the delay of Bluetooth headphones. So frames wait
 * here until the player says that their part of the song has reached the ears.
 */
class MusicFrames {
    private class Entry(val position: MusicPosition, val frame: Frame)

    private val entries = ArrayDeque<Entry>()
    private var watchers = 0

    /** Whether anybody looks at the frames. Nothing is analyzed otherwise. */
    @Volatile
    var isWatched = false
        private set

    /** What is being heard right now. Set by the player, and only to be called on its thread. */
    var heard: () -> MusicPosition? = { null }

    /** Has to be followed by [stopWatching]. */
    @Synchronized
    fun startWatching() {
        watchers++
        isWatched = true
    }

    @Synchronized
    fun stopWatching() {
        watchers--
        isWatched = watchers > 0
        if (!isWatched) entries.clear()
    }

    @Synchronized
    fun add(position: MusicPosition, frame: Frame) {
        if (!isWatched) return
        if (entries.size == CAPACITY) entries.removeFirst()
        entries.addLast(Entry(position, frame))
    }

    /** The frame of what was heard [delayMs] ago. Null if that part of the song wasn't analyzed. */
    fun current(delayMs: Int): Frame? {
        val now = heard() ?: return null
        return at(now.copy(us = now.us - delayMs * 1000L))
    }

    @Synchronized
    fun at(position: MusicPosition): Frame? =
        entries
            .asReversed() // After a jump back, the same part is there twice. The later one counts.
            .filter { it.position.mediaId == position.mediaId }
            .minByOrNull { abs(it.position.us - position.us) }
            ?.takeIf { abs(it.position.us - position.us) <= TOLERANCE_US }
            ?.frame

    private companion object {
        /** Five seconds. */
        const val CAPACITY = 500
        const val TOLERANCE_US = 30_000
    }
}
