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

        val gain = GainController(runBlocking { obelus.gainPreferences.settings.first() })
        exoPlayer =
            ExoPlayer.Builder(this, gain.renderersFactory(this))
                .setAudioAttributes(MUSIC, /* handleAudioFocus = */ !playAlongside)
                .setHandleAudioBecomingNoisy(true) // Pause when headphones are unplugged.
                .setWakeMode(C.WAKE_MODE_LOCAL)
                .build()
        gain.start(exoPlayer, obelus.loudnessMeter, obelus.gainPreferences, scope)
        player = QueuePlayer(exoPlayer)
        player.addListener(PlayerListener())
        player.addListener(ListeningRecorder(obelus.database, obelus.scope))
        scope.launch { rememberQueue(player, obelus.database) }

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
                .setBitmapLoader(CacheBitmapLoader(ArtworkBitmapLoader(this, scope)))
                .build()

        audioManager.addOnModeChangedListener(mainExecutor, callListener)
        scope.launch { settings.playAlongside.collect(::applyPlayAlongside) }
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession = session

    override fun onDestroy() {
        audioManager.removeOnModeChangedListener(callListener)
        scope.cancel()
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

    /**
     * Media3 leaves the foreground ten minutes after a pause, and Android may then refuse to let us
     * back in. Staying there during a call means music can resume after a long one.
     */
    @OptIn(UnstableApi::class)
    override fun onUpdateNotificationAsync(
        session: MediaSession,
        startInForegroundRequired: Boolean,
    ): ListenableFuture<Void?> =
        super.onUpdateNotificationAsync(session, startInForegroundRequired || pausedForCall)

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
