package io.github.ladysharkyshark.obelus.visualizer

import androidx.compose.ui.util.lerp
import io.github.ladysharkyshark.obelus.core.Frame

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

    /** Between two frames, this is something in between, because displays have other rates. */
    @Synchronized
    fun at(position: MusicPosition): Frame? {
        fun Entry.isIn(range: LongRange) =
            this.position.mediaId == position.mediaId && this.position.us in range
        // After a jump back, the same part is there twice. The later one counts.
        val index = entries.indexOfLast { it.isIn(position.us - TOLERANCE_US..position.us) }
        if (index < 0) {
            return entries.find { it.isIn(position.us..position.us + TOLERANCE_US) }?.frame
        }
        val last = entries[index]
        val next =
            entries.getOrNull(index + 1)?.takeIf {
                it.isIn(position.us + 1..position.us + TOLERANCE_US)
            } ?: return last.frame
        val passed = position.us - last.position.us
        return last.frame.towards(
            next.frame,
            part = passed.toFloat() / (next.position.us - last.position.us),
            seconds = passed / 1e6f,
        )
    }

    /** The wave stays as it is, because mixing two of them would flatten it. */
    private fun Frame.towards(next: Frame, part: Float, seconds: Float) =
        copy(
            bass = lerp(bass, next.bass, part),
            mids = lerp(mids, next.mids, part),
            highs = lerp(highs, next.highs, part),
            loudness = lerp(loudness, next.loudness, part),
            clock = lerp(clock, next.clock, part),
            energyClock = lerp(energyClock, next.energyClock, part),
            beats = beats.map { it.copy(age = it.age + seconds) },
        )

    private companion object {
        /** Five seconds. */
        const val CAPACITY = 500
        const val TOLERANCE_US = 30_000
    }
}
