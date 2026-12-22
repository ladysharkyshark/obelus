package io.github.ladysharkyshark.obelus.playback

import android.app.PendingIntent
import android.content.Intent
import android.media.AudioManager
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.CacheBitmapLoader
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.google.common.util.concurrent.ListenableFuture
import io.github.ladysharkyshark.obelus.MainActivity
import io.github.ladysharkyshark.obelus.gain.GainController
import io.github.ladysharkyshark.obelus.library.ArtworkBitmapLoader
import io.github.ladysharkyshark.obelus.obelus
import io.github.ladysharkyshark.obelus.visualizer.MusicPosition
import io.github.ladysharkyshark.obelus.visualizer.MusicTap
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.minutes
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking

private val MUSIC =
    AudioAttributes.Builder()
        .setUsage(C.USAGE_MEDIA)
        .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
        .build()

/**
 * Owns the player, so music outlives the activity. Media3 runs this as a foreground service while
 * music plays, and publishes the session that the lock screen and headphones control.
 */
class PlaybackService : MediaSessionService() {
    private val scope: CoroutineScope = MainScope()
    private val audioManager by lazy { getSystemService(AudioManager::class.java) }
    private lateinit var exoPlayer: ExoPlayer
    private lateinit var player: QueuePlayer
    private lateinit var session: MediaSession
    private lateinit var silencePause: SilencePause

    private var playAlongside = false
    private var pausedForCall = false
    private var failures = 0

    private val callListener = AudioManager.OnModeChangedListener(::onAudioModeChanged)

    @OptIn(UnstableApi::class)
    override fun onCreate() {
        super.onCreate()
        val settings = obelus.settings
        // Known before the first play command, which would otherwise pause a running video.
        playAlongside = runBlocking { settings.playAlongside.first() }

        val gain = GainController(runBlocking { settings.gain.first() })
        exoPlayer =
            ExoPlayer.Builder(this, gain.renderersFactory(this, MusicTap(obelus.musicFrames)))
                .setAudioAttributes(MUSIC, /* handleAudioFocus = */ !playAlongside)
                .setHandleAudioBecomingNoisy(true) // Pause when headphones are unplugged.
                .setWakeMode(C.WAKE_MODE_LOCAL)
                .setDeviceVolumeControlEnabled(true) // Also reports when the volume changes.
                .build()
        obelus.musicFrames.heard = {
            exoPlayer.currentMediaItem?.let {
                MusicPosition(it.mediaId, exoPlayer.currentPosition.milliseconds.inWholeMicroseconds)
            }
        }
        gain.start(exoPlayer, obelus.loudnessMeter, settings.gain, scope)
        player = QueuePlayer(exoPlayer)
        player.addListener(PlayerListener())
        player.addListener(ListeningRecorder(obelus.database, obelus.scope))
        scope.launch { rememberQueue(player, obelus.database) }
        scope.launch { settings.shuffleUpcomingOnly.collect { player.shuffleUpcomingOnly = it } }

        silencePause = SilencePause(exoPlayer, scope, ::isQuiet, ::triggerNotificationUpdate)
        exoPlayer.addListener(silencePause)
        scope.launch { settings.pauseWhenSilent.collect { silencePause.isEnabled = it } }
        scope.launch { settings.silenceMinutes.collect { silencePause.resumeWithin = it.minutes } }

        val openApp =
            PendingIntent.getActivity(
                this,
                0,
                Intent(this, MainActivity::class.java),
                PendingIntent.FLAG_IMMUTABLE,
            )
        session =
            MediaSession.Builder(this, player)
                .setSessionActivity(openApp)
                .setCallback(FavoriteCallback(obelus))
                .setBitmapLoader(CacheBitmapLoader(ArtworkBitmapLoader(this, scope)))
                .build()
        scope.launch { offerOutsideButtons(this@PlaybackService, session) }

        audioManager.addOnModeChangedListener(mainExecutor, callListener)
        scope.launch { settings.playAlongside.collect(::applyPlayAlongside) }
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession = session

    override fun onDestroy() {
        audioManager.removeOnModeChangedListener(callListener)
        scope.cancel()
        obelus.musicFrames.heard = { null }
        session.release()
        player.release()
        super.onDestroy()
    }

    /**
     * Android pauses whichever app holds "audio focus" when another one asks for it. Playing
     * alongside means never holding it.
     */
    private fun applyPlayAlongside(enabled: Boolean) {
        if (enabled == playAlongside) return
        playAlongside = enabled
        exoPlayer.setAudioAttributes(MUSIC, /* handleAudioFocus = */ !enabled)
    }

    /** Without audio focus Android doesn't pause us for calls, so we watch for them ourselves. */
    private fun onAudioModeChanged(mode: Int) {
        val inCall = mode != AudioManager.MODE_NORMAL
        if (inCall && playAlongside && player.playWhenReady) {
            pausedForCall = true
            player.pause()
        } else if (!inCall && pausedForCall) {
            player.play()
        }
    }

    /** Whether resuming would not talk over a call, or stop what another app started since. */
    private fun isQuiet(): Boolean =
        audioManager.mode == AudioManager.MODE_NORMAL &&
            (playAlongside ||
                audioManager.activePlaybackConfigurations.none {
                    it.audioAttributes.usage == android.media.AudioAttributes.USAGE_MEDIA
                })

    /**
     * Media3 leaves the foreground ten minutes after a pause, and Android may then refuse to let us
     * back in. Staying there during a call, or while waiting for the volume to be turned up, means
     * music can resume after a long one.
     */
    @OptIn(UnstableApi::class)
    override fun onUpdateNotificationAsync(
        session: MediaSession,
        startInForegroundRequired: Boolean,
    ): ListenableFuture<Void?> =
        super.onUpdateNotificationAsync(
            session,
            startInForegroundRequired || pausedForCall || silencePause.isWaiting,
        )

    private inner class PlayerListener : Player.Listener {
        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
            if (playWhenReady) pausedForCall = false
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            if (playbackState == Player.STATE_READY) failures = 0
        }

        /** Skips a song that cannot be played, unless it looks like none of them can. */
        override fun onPlayerError(error: PlaybackException) {
            failures++
            if (failures < 3 && player.hasNextMediaItem()) {
                player.seekToNextMediaItem()
                player.prepare()
            }
        }
    }
}
