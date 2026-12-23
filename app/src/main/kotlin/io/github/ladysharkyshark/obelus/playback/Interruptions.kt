package io.github.ladysharkyshark.obelus.playback

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.AudioPlaybackConfiguration
import android.os.SystemClock
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import io.github.ladysharkyshark.obelus.Setting
import io.github.ladysharkyshark.obelus.Settings
import io.github.ladysharkyshark.obelus.ShortSounds
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.dropWhile
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.plus
import kotlinx.coroutines.runBlocking

private val MUSIC =
    AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_MEDIA)
        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
        .build()

/** A video that has to load for a moment has not ended. */
private val QUIET_BEFORE_RESUMING = 5.seconds

private val HEADPHONES =
    setOf(
        AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
        AudioDeviceInfo.TYPE_WIRED_HEADSET,
        AudioDeviceInfo.TYPE_USB_HEADSET,
        AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
        AudioDeviceInfo.TYPE_BLE_HEADSET,
        AudioDeviceInfo.TYPE_HEARING_AID,
    )

/**
 * Decides when something else pauses the music, and when it goes on by itself.
 *
 * Android's "audio focus" belongs to one app at a time, and Android tells it when another one takes
 * it. ExoPlayer can handle that itself, but always in the same way, so here it doesn't.
 */
class Interruptions(
    context: Context,
    private val player: ExoPlayer,
    settings: Settings,
    private val scope: CoroutineScope,
    /** Called whenever [isWaiting] changes. */
    private val onWaitingChanged: () -> Unit,
) : Player.Listener {
    private enum class Cause { ZeroVolume, CallOrSound, OtherApp, Unplugged }

    private val audioManager = context.getSystemService(AudioManager::class.java)

    private val playAlongside = settings.playAlongside.now()
    private val otherAppMinutes = settings.otherAppMinutes.now()
    private val shortSounds = settings.shortSounds.now()
    private val resumeAfterCalls = settings.resumeAfterCalls.now()
    private val pauseWhenUnplugged = settings.pauseWhenUnplugged.now()
    private val unpluggedMinutes = settings.unpluggedMinutes.now()
    private val pauseWhenSilent = settings.pauseWhenSilent.now()
    private val silenceMinutes = settings.silenceMinutes.now()

    private var waitingFor: Cause? = null
    private var waiting: Job? = null
    private var pausedAt = 0L
    private var resumeWithin = Duration.ZERO

    private var hasFocus = false
    private var requesting: Job? = null
    private var focusRequest: AudioFocusRequest? = null

    // Android recognizes a request by its listener, so it has to stay the same object.
    private val focusListener = AudioManager.OnAudioFocusChangeListener(::onFocusChanged)
    private val callListener = AudioManager.OnModeChangedListener(::onAudioModeChanged)
    private val deviceCallback =
        object : AudioDeviceCallback() {
            override fun onAudioDevicesAdded(added: Array<AudioDeviceInfo>) {
                if (added.any { it.isSink && it.type in HEADPHONES }) onOver(Cause.Unplugged)
            }
        }

    /** Whether the music is paused, but may go on by itself. */
    val isWaiting: Boolean
        get() = waitingFor != null

    init {
        player.addListener(this)
        audioManager.addOnModeChangedListener(context.mainExecutor, callListener)
        audioManager.registerAudioDeviceCallback(deviceCallback, null)
        scope.launch { pauseWhenUnplugged.collect(player::setHandleAudioBecomingNoisy) }
        scope.launch {
            pauseWhenSilent.collect { if (!it && waitingFor == Cause.ZeroVolume) stopWaiting() }
        }
        scope.launch {
            playAlongside.drop(1).collect {
                // What was waited for is noticed in different ways with and without focus.
                if (waitingFor == Cause.CallOrSound) stopWaiting()
                giveUpFocus()
                updateFocus()
            }
        }
        scope.launch {
            // Android has to know in advance who takes care of short sounds.
            shortSounds.drop(1).collect {
                hasFocus = false
                updateFocus()
            }
        }
    }

    fun release() {
        player.removeListener(this)
        audioManager.removeOnModeChangedListener(callListener)
        audioManager.unregisterAudioDeviceCallback(deviceCallback)
        giveUpFocus()
    }

    override fun onEvents(player: Player, events: Player.Events) {
        if (
            events.containsAny(
                Player.EVENT_PLAY_WHEN_READY_CHANGED,
                Player.EVENT_PLAYBACK_STATE_CHANGED,
            )
        ) {
            updateFocus()
        }
    }

    override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
        if (playWhenReady) {
            stopWaiting()
        } else {
            requesting?.cancel()
            if (reason == Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_BECOMING_NOISY) {
                pauseFor(Cause.Unplugged, unpluggedMinutes.value.minutes)
            }
        }
    }

    override fun onDeviceVolumeChanged(volume: Int, muted: Boolean) {
        val isSilent = volume == 0 || muted
        if (!isSilent) {
            onOver(Cause.ZeroVolume)
        } else if (pauseWhenSilent.value && player.playWhenReady) {
            pauseFor(Cause.ZeroVolume, silenceMinutes.value.minutes)
        }
    }

    /** Without audio focus Android doesn't pause us for calls, so we watch for them ourselves. */
    private fun onAudioModeChanged(mode: Int) {
        if (!playAlongside.value) return
        if (mode == AudioManager.MODE_NORMAL) onOver(Cause.CallOrSound)
        else if (player.playWhenReady) pauseForCall()
    }

    private fun onFocusChanged(change: Int) {
        when (change) {
            AudioManager.AUDIOFOCUS_GAIN -> {
                hasFocus = true
                onOver(Cause.CallOrSound)
            }
            // Another app plays something of its own. Android doesn't tell when it stops.
            AudioManager.AUDIOFOCUS_LOSS -> {
                val wasPlaying = player.playWhenReady || waitingFor == Cause.CallOrSound
                giveUpFocus()
                if (wasPlaying) pauseFor(Cause.OtherApp, otherAppMinutes.value.minutes)
            }
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> {
                hasFocus = false
                if (player.playWhenReady) pauseForCall()
            }
            // Only told if we asked for it, else Android lowers the volume.
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK ->
                if (shortSounds.value == ShortSounds.Pause && player.playWhenReady) {
                    hasFocus = false
                    pauseFor(Cause.CallOrSound, Duration.INFINITE)
                }
        }
    }

    private fun updateFocus() {
        if (player.playbackState == Player.STATE_IDLE) {
            // Stopped, so the end of a call must not bring the music back.
            stopWaiting()
            giveUpFocus()
        } else if (
            player.playWhenReady &&
                !playAlongside.value &&
                !hasFocus &&
                requesting?.isActive != true
        ) {
            requestFocus()
        }
    }

    private fun requestFocus() {
        val request =
            AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                .setAudioAttributes(MUSIC)
                .setAcceptsDelayedFocusGain(true)
                .setWillPauseWhenDucked(shortSounds.value != ShortSounds.Lower)
                .setOnAudioFocusChangeListener(focusListener)
                .build()
        focusRequest = request
        requesting =
            scope.launch(start = CoroutineStart.UNDISPATCHED) {
                // Android refuses while the app is in the background, which it still is for a moment
                // when the music was started from outside.
                repeat(30) {
                    when (audioManager.requestAudioFocus(request)) {
                        AudioManager.AUDIOFOCUS_REQUEST_GRANTED -> {
                            hasFocus = true
                            return@launch
                        }
                        // During a call. We get the focus when it ends.
                        AudioManager.AUDIOFOCUS_REQUEST_DELAYED -> {
                            pauseFor(Cause.CallOrSound, Duration.INFINITE)
                            return@launch
                        }
                    }
                    delay(100.milliseconds)
                }
                player.pause()
            }
    }

    private fun giveUpFocus() {
        requesting?.cancel()
        hasFocus = false
        focusRequest?.let(audioManager::abandonAudioFocusRequest)
        focusRequest = null
    }

    private fun pauseForCall() =
        pauseFor(
            Cause.CallOrSound,
            if (resumeAfterCalls.value) Duration.INFINITE else Duration.ZERO,
        )

    /** Pauses, and resumes if [onOver] is called for the same [cause] [within] that time. */
    private fun pauseFor(cause: Cause, within: Duration) {
        stopWaiting()
        if (within > Duration.ZERO) {
            waitingFor = cause
            resumeWithin = within
            pausedAt = SystemClock.elapsedRealtime()
            waiting =
                scope.launch {
                    if (cause == Cause.OtherApp) launch { watchOtherApps() }
                    delay(within)
                    stopWaiting()
                }
            onWaitingChanged()
        }
        player.pause()
    }

    private fun onOver(cause: Cause) {
        if (waitingFor != cause) return
        // The delay stands still while the phone sleeps, so it can be too late already.
        val elapsed = (SystemClock.elapsedRealtime() - pausedAt).milliseconds
        stopWaiting()
        if (elapsed <= resumeWithin && (cause == Cause.CallOrSound || isQuiet())) player.play()
    }

    /** Leaves the music paused, whatever happens. */
    fun stopWaiting() {
        if (waitingFor == null) return
        waitingFor = null
        waiting?.cancel()
        onWaitingChanged()
    }

    private suspend fun watchOtherApps() {
        // Until then, it could be the end of our own music that is heard.
        delay(1.seconds)
        callbackFlow {
                val callback =
                    object : AudioManager.AudioPlaybackCallback() {
                        override fun onPlaybackConfigChanged(
                            configs: List<AudioPlaybackConfiguration>
                        ) {
                            trySend(isQuiet())
                        }
                    }
                audioManager.registerAudioPlaybackCallback(callback, null)
                send(isQuiet())
                awaitClose { audioManager.unregisterAudioPlaybackCallback(callback) }
            }
            .distinctUntilChanged()
            // The other app may take a while to start.
            .dropWhile { it }
            .collectLatest { quiet ->
                if (quiet) {
                    delay(QUIET_BEFORE_RESUMING)
                    onOver(Cause.OtherApp)
                }
            }
    }

    /** Whether resuming would not talk over a call, or stop what another app is playing. */
    private fun isQuiet(): Boolean =
        audioManager.mode == AudioManager.MODE_NORMAL &&
            (playAlongside.value ||
                audioManager.activePlaybackConfigurations.none {
                    it.audioAttributes.usage == AudioAttributes.USAGE_MEDIA ||
                        it.audioAttributes.usage == AudioAttributes.USAGE_GAME
                })

    /** Known at once, because the first play command would otherwise pause a running video. */
    private fun <T> Setting<T>.now(): StateFlow<T> = runBlocking {
        stateIn(scope + Dispatchers.Default)
    }
}
