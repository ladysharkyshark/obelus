package io.github.ladysharkyshark.obelus.visualizer

/** More than reports are ever off by, so the player must have jumped. */
private const val JUMP_US = 100_000

/** After this long without being asked, the music may have been paused. */
private const val LONGEST_GAP_NS = 250_000_000

/**
 * Fills in where the player is between its reports.
 *
 * To save power, Media3 only wakes up when it is time to refill the audio buffer, and its position
 * stands still in between, for up to half of what the buffer holds.
 */
class SmoothPosition {
    private var reported: MusicPosition? = null
    private var us = 0L
    private var askedAtNs = 0L

    /** False until the sound has started, which takes a moment after the player says it plays. */
    private var isMoving = false

    /** Where the player is at [nowNs], when it says [position]. Only for while it plays. */
    fun at(position: MusicPosition, nowNs: Long, speed: Float): MusicPosition {
        val last = reported
        val passedNs = nowNs - askedAtNs
        val expectedUs = us + (passedNs / 1000 * speed).toLong()
        val aheadUs = position.us - expectedUs
        val isNew = last?.mediaId != position.mediaId || passedNs > LONGEST_GAP_NS
        val wasMoving = isMoving && !isNew
        isMoving = wasMoving || !isNew && last?.us != position.us
        us =
            when {
                !wasMoving -> position.us
                last?.us == position.us -> expectedUs
                // Reports can only be late, so one that is ahead is right.
                aheadUs > 0 || aheadUs < -JUMP_US -> position.us
                // This one was probably late, by the time since it was made. Never moves back for it.
                else -> maxOf(us, expectedUs + aheadUs / 4)
            }
        reported = position
        askedAtNs = nowNs
        return position.copy(us = us)
    }
}
