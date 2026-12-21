package io.github.ladysharkyshark.obelus.playback

import android.app.PendingIntent
import android.content.ContentResolver
import android.content.Intent
import android.media.AudioManager
import android.net.Uri
import android.provider.OpenableColumns
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import io.github.ladysharkyshark.obelus.MainActivity
import io.github.ladysharkyshark.obelus.Settings
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext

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
    private lateinit var player: ExoPlayer
    private lateinit var session: MediaSession

    private var playAlongside = false
    private var pausedForCall = false

    private val callListener = AudioManager.OnModeChangedListener(::onAudioModeChanged)

    override fun onCreate() {
        super.onCreate()
        val settings = Settings(this)
        // Known before the first play command, which would otherwise pause a running video.
        playAlongside = runBlocking { settings.playAlongside.first() }

        player =
            ExoPlayer.Builder(this)
                .setAudioAttributes(MUSIC, /* handleAudioFocus = */ !playAlongside)
                .setHandleAudioBecomingNoisy(true) // Pause when headphones are unplugged.
                .setWakeMode(C.WAKE_MODE_LOCAL)
                .build()
        player.addListener(PlayerListener())

        val openApp =
            PendingIntent.getActivity(
                this,
                0,
                Intent(this, MainActivity::class.java),
                PendingIntent.FLAG_IMMUTABLE,
            )
        session = MediaSession.Builder(this, player).setSessionActivity(openApp).build()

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
        player.setAudioAttributes(MUSIC, /* handleAudioFocus = */ !enabled)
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
            if (playbackState == Player.STATE_READY) scope.launch { nameUntitledSong() }
        }
    }

    /** Shows the file name for a song that has no title tag. */
    private suspend fun nameUntitledSong() {
        if (player.mediaMetadata.title != null) return
        val item = player.currentMediaItem ?: return
        val uri = item.localConfiguration?.uri ?: return
        val name = withContext(Dispatchers.IO) { contentResolver.fileName(uri) } ?: return

        // The song may have changed while we were asking for the name.
        if (player.currentMediaItem != item) return
        val metadata = item.mediaMetadata.buildUpon().setTitle(name).build()
        player.replaceMediaItem(
            player.currentMediaItemIndex,
            item.buildUpon().setMediaMetadata(metadata).build(),
        )
    }
}

private fun ContentResolver.fileName(uri: Uri): String? {
    if (uri.scheme != ContentResolver.SCHEME_CONTENT) return uri.lastPathSegment
    return query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
        if (cursor.moveToFirst()) cursor.getString(0) else null
    }
}
