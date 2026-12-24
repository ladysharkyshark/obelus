package io.github.ladysharkyshark.obelus.playback

import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.PowerManager
import android.os.SystemClock
import androidx.media3.common.Player
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

/**
 * Stops the music once nobody has used the phone for as long as [duration] says, and then turns
 * itself off.
 *
 * Unlocking the phone and controlling the music from anywhere start the time over, and it stands
 * still while the phone is unlocked and awake. A screen that is lit but still locked means nothing,
 * because notifications do that too.
 */
class SleepTimer(
    private val context: Context,
    private val player: Player,
    /** Null while the timer is off. */
    private val duration: MutableStateFlow<Duration?>,
    private val scope: CoroutineScope,
    private val stopMusic: () -> Unit,
    /** Told from when to when the music played to a sleeper, in milliseconds since 1970. */
    private val onSlept: (since: Long, until: Long) -> Unit,
) : Player.Listener {
    private class Moment {
        val realtime = SystemClock.elapsedRealtime()
        val date = System.currentTimeMillis()
    }

    private val powerManager = context.getSystemService(PowerManager::class.java)
    private val keyguardManager = context.getSystemService(KeyguardManager::class.java)

    private var isPhoneInUse = false

    /** During a screen saver, which Android counts as being awake. */
    private var isDreaming = false

    /** When someone was last awake for certain. Null while they still are, or no music plays. */
    private var lastUse: Moment? = null
    private var countdown: Job? = null

    private val receiver =
        object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                if (intent.action == Intent.ACTION_DREAMING_STARTED) isDreaming = true
                if (intent.action == Intent.ACTION_DREAMING_STOPPED) isDreaming = false
                val isInUse =
                    when (intent.action) {
                        Intent.ACTION_USER_PRESENT -> true
                        else -> isAwakeAndUnlocked()
                    }
                if (isInUse == isPhoneInUse) return
                isPhoneInUse = isInUse
                onUse()
            }
        }

    init {
        player.addListener(this)
        scope.launch {
            duration.collectLatest {
                if (it == null) {
                    stopCounting()
                    return@collectLatest
                }
                isDreaming = false
                isPhoneInUse = isAwakeAndUnlocked()
                // Exported, because the lock screen is an app of its own, and it is the one that tells
                // when the phone is unlocked. Android lets no other app send any of these.
                context.registerReceiver(receiver, PHONE_USE, Context.RECEIVER_EXPORTED)
                try {
                    startOver()
                    awaitCancellation()
                } finally {
                    context.unregisterReceiver(receiver)
                }
            }
        }
    }

    fun release() {
        player.removeListener(this)
        duration.value = null
    }

    /** To be called after someone has used the phone or controlled the music. */
    fun onUse() {
        val duration = duration.value ?: return
        val lastUse = lastUse
        if (lastUse != null && lastUse.isOver(duration)) {
            // Something else had paused the music, and then the phone slept through the countdown.
            reportSleep(lastUse, duration)
            if (!player.playWhenReady) {
                this.duration.value = null
                return
            }
        }
        startOver()
    }

    override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
        // If it is counting already, the music only goes on after an interruption.
        if (playWhenReady && duration.value != null && lastUse == null) startOver()
    }

    /** The buttons on the phone and on headphones. */
    override fun onDeviceVolumeChanged(volume: Int, muted: Boolean) {
        // While paused, it is more likely that headphones ran out of battery.
        if (player.playWhenReady) onUse()
    }

    private fun startOver() {
        stopCounting()
        val duration = duration.value ?: return
        if (isPhoneInUse || !player.playWhenReady) return
        val start = Moment()
        lastUse = start
        countdown =
            scope.launch {
                delay(duration)
                // Better to miss a sleeper than to stop the music for someone who is awake.
                if (isAwakeAndUnlocked()) {
                    isPhoneInUse = true
                    lastUse = null
                    return@launch
                }
                stopMusic()
                // Up to now, because another song may have begun since the time was up.
                onSlept(start.date, System.currentTimeMillis())
                this@SleepTimer.duration.value = null
            }
    }

    private fun stopCounting() {
        countdown?.cancel()
        lastUse = null
    }

    private fun reportSleep(lastUse: Moment, duration: Duration) =
        onSlept(lastUse.date, lastUse.date + duration.inWholeMilliseconds)

    private fun Moment.isOver(duration: Duration) =
        (SystemClock.elapsedRealtime() - realtime).milliseconds >= duration

    private fun isAwakeAndUnlocked() =
        !isDreaming && powerManager.isInteractive && !keyguardManager.isKeyguardLocked

    private companion object {
        val PHONE_USE =
            IntentFilter().apply {
                addAction(Intent.ACTION_SCREEN_ON)
                addAction(Intent.ACTION_SCREEN_OFF)
                addAction(Intent.ACTION_USER_PRESENT)
                addAction(Intent.ACTION_DREAMING_STARTED)
                addAction(Intent.ACTION_DREAMING_STOPPED)
            }
    }
}
