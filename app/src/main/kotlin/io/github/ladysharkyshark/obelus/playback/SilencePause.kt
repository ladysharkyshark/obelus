package io.github.ladysharkyshark.obelus.playback

import android.os.SystemClock
import androidx.media3.common.Player
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Pauses when the volume is turned down to zero. Resumes when it is turned up again, but only if
 * zero volume was the reason for the pause, and only within [resumeWithin].
 */
class SilencePause(
    private val player: Player,
    private val scope: CoroutineScope,
    /** Asked before resuming, because something else may be playing by then. */
    private val mayResume: () -> Boolean,
    private val onStoppedWaiting: () -> Unit,
) : Player.Listener {
    var isEnabled = false
        set(value) {
            field = value
            if (!value) stopWaiting()
        }

    var resumeWithin = Duration.ZERO

    private var waiting: Job? = null
    private var pausedAt = 0L

    val isWaiting: Boolean
        get() = waiting != null

    override fun onDeviceVolumeChanged(volume: Int, muted: Boolean) {
        val isSilent = volume == 0 || muted
        if (isSilent && isEnabled && player.playWhenReady) {
            pausedAt = SystemClock.elapsedRealtime()
            waiting =
                scope.launch {
                    delay(resumeWithin)
                    stopWaiting()
                }
            player.pause()
        } else if (!isSilent && isWaiting) {
            // The delay stands still while the phone sleeps, so it can be too late already.
            val elapsed = (SystemClock.elapsedRealtime() - pausedAt).milliseconds
            stopWaiting()
            if (elapsed <= resumeWithin && mayResume()) player.play()
        }
    }

    override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
        if (playWhenReady) stopWaiting()
    }

    private fun stopWaiting() {
        val job = waiting ?: return
        waiting = null
        job.cancel()
        onStoppedWaiting()
    }
}
