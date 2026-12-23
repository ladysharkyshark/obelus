package io.github.ladysharkyshark.obelus.playback

import android.app.PendingIntent
import android.content.Intent
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.CacheBitmapLoader
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaLibraryService
import com.google.common.util.concurrent.ListenableFuture
import io.github.ladysharkyshark.obelus.MainActivity
import io.github.ladysharkyshark.obelus.discord.DISCORD_APPLICATION_ID
import io.github.ladysharkyshark.obelus.discord.DISCORD_APPS
import io.github.ladysharkyshark.obelus.discord.DiscordConnection
import io.github.ladysharkyshark.obelus.discord.DiscordPresence
import io.github.ladysharkyshark.obelus.gain.GainController
import io.github.ladysharkyshark.obelus.library.ArtworkBitmapLoader
import io.github.ladysharkyshark.obelus.obelus
import io.github.ladysharkyshark.obelus.visualizer.MusicPosition
import io.github.ladysharkyshark.obelus.visualizer.MusicTap
import io.github.ladysharkyshark.obelus.visualizer.SmoothPosition
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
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
 *
 * It is a library service, although nothing can be browsed, because Android only offers to continue
 * the last song for those.
 */
class PlaybackService : MediaLibraryService() {
    private val scope: CoroutineScope = MainScope()
    private lateinit var exoPlayer: ExoPlayer
    private lateinit var player: QueuePlayer
    private lateinit var session: MediaLibrarySession
    private lateinit var interruptions: Interruptions
    private lateinit var sleepTimer: SleepTimer

    private var failures = 0

    @OptIn(UnstableApi::class)
    override fun onCreate() {
        super.onCreate()
        setShowNotificationForIdlePlayer(SHOW_NOTIFICATION_FOR_IDLE_PLAYER_NEVER)
        val settings = obelus.settings
        val gain = GainController(runBlocking { settings.gain.first() })
        exoPlayer =
            ExoPlayer.Builder(this, gain.renderersFactory(this, MusicTap(obelus.musicFrames)))
                .setAudioAttributes(MUSIC, /* handleAudioFocus = */ false) // Interruptions does.
                .setWakeMode(C.WAKE_MODE_LOCAL)
                .setDeviceVolumeControlEnabled(true) // Also reports when the volume changes.
                .build()
        val smoothPosition = SmoothPosition()
        obelus.musicFrames.heard = {
            exoPlayer.currentMediaItem?.let {
                val position =
                    MusicPosition(it.mediaId, exoPlayer.currentPosition.milliseconds.inWholeMicroseconds)
                if (!exoPlayer.isPlaying) position
                else smoothPosition.at(position, System.nanoTime(), exoPlayer.playbackParameters.speed)
            }
        }
        gain.start(exoPlayer, obelus.loudnessMeter, settings.gain, scope)
        player = QueuePlayer(exoPlayer)
        player.addListener(PlayerListener())
        player.addListener(ListeningRecorder(obelus.database, obelus.scope))
        player.addListener(TileUpdater(this))
        val discord =
            DiscordPresence(
                obelus.database.library(),
                obelus.coverArtArchive,
                DiscordConnection(
                    obelus,
                    DISCORD_APPLICATION_ID,
                    settings.discordApp.map { app -> app?.let(::listOf) ?: DISCORD_APPS },
                ),
                settings.showOnDiscord,
            )
        player.addListener(discord)
        scope.launch { discord.run() }
        val restoring = scope.launch { restoreQueue(player, obelus.database) }
        scope.launch {
            restoring.join()
            rememberQueue(player, obelus.database)
        }
        scope.launch { settings.shuffleUpcomingOnly.collect { player.shuffleUpcomingOnly = it } }

        interruptions = Interruptions(this, exoPlayer, settings, scope, ::triggerNotificationUpdate)
        sleepTimer =
            SleepTimer(
                this,
                player,
                obelus.sleepTimer,
                scope,
                stopMusic = {
                    interruptions.stopWaiting()
                    player.pause()
                },
                onSlept = { since, until ->
                    obelus.scope.launch { obelus.database.listening().markAsleep(since, until) }
                },
            )

        val openApp =
            PendingIntent.getActivity(
                this,
                0,
                Intent(this, MainActivity::class.java),
                PendingIntent.FLAG_IMMUTABLE,
            )
        val artwork = CacheBitmapLoader(ArtworkBitmapLoader(this, scope))
        session =
            MediaLibrarySession.Builder(
                    this,
                    player,
                    SessionCallback(obelus, player, restoring, artwork, scope, sleepTimer::onUse),
                )
                .setSessionActivity(openApp)
                .setBitmapLoader(artwork)
                .build()
        // Otherwise only a controller that connects does this. But Android restarts the service without
        // one after ending the process, and it could then not go to the foreground to play.
        addSession(session)
        scope.launch { offerOutsideButtons(this@PlaybackService, session) }
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo) = session

    override fun onDestroy() {
        interruptions.release()
        sleepTimer.release()
        scope.cancel()
        obelus.musicFrames.heard = { null }
        session.release()
        player.release()
        super.onDestroy()
    }

    /**
     * Media3 leaves the foreground ten minutes after a pause, and Android may then refuse to let us
     * back in. Staying there for as long as the music may resume by itself means that it can.
     */
    @OptIn(UnstableApi::class)
    override fun onUpdateNotificationAsync(
        session: MediaSession,
        startInForegroundRequired: Boolean,
    ): ListenableFuture<Void?> =
        super.onUpdateNotificationAsync(
            session,
            startInForegroundRequired || interruptions.isWaiting,
        )

    private inner class PlayerListener : Player.Listener {
        override fun onPlaybackStateChanged(playbackState: Int) {
            if (playbackState == Player.STATE_READY) failures = 0
        }

        /** Stopping takes the notification away, but after an error it stays, for trying again. */
        @OptIn(UnstableApi::class)
        override fun onPlayerErrorChanged(error: PlaybackException?) =
            setShowNotificationForIdlePlayer(
                if (error == null) SHOW_NOTIFICATION_FOR_IDLE_PLAYER_NEVER
                else SHOW_NOTIFICATION_FOR_IDLE_PLAYER_AFTER_STOP_OR_ERROR
            )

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
