package io.github.ladysharkyshark.obelus.playback

import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.os.Bundle
import androidx.annotation.OptIn
import androidx.core.os.bundleOf
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.util.BitmapLoader
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaButtonReceiver
import androidx.media3.session.MediaConstants
import androidx.media3.session.MediaLibraryService.MediaLibrarySession
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSession.MediaItemsWithStartPosition
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionError
import androidx.media3.session.SessionResult
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import io.github.ladysharkyshark.obelus.ObelusApp
import io.github.ladysharkyshark.obelus.obelus
import java.io.ByteArrayOutputStream
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.guava.await
import kotlinx.coroutines.guava.future
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking

val TOGGLE_FAVORITE = SessionCommand("toggle_favorite", Bundle.EMPTY)

/** How many songs play in random order when there is no queue: over a day, but quick to handle. */
const val RANDOM_SONGS = 500

/**
 * What Media3 can't answer by itself: who may control the player, what it may play, what to play
 * after a restart, and what favorites are.
 */
@OptIn(UnstableApi::class)
class SessionCallback(
    private val app: ObelusApp,
    private val player: QueuePlayer,
    /** Puts back the queue that was playing last. */
    private val restoring: Job,
    private val artwork: BitmapLoader,
    private val scope: CoroutineScope,
    /** Called after someone has controlled the player, from wherever that is possible. */
    private val onUse: () -> Unit,
) : MediaLibrarySession.Callback {
    /**
     * Only Android itself, Obelus and apps that the user gave access to notifications: the media
     * controls, the tile, headphones, Bluetooth and watches. Other apps can't even read the queue,
     * which names the files.
     */
    override fun onConnect(
        session: MediaSession,
        controller: MediaSession.ControllerInfo,
    ): MediaSession.ConnectionResult {
        if (!controller.isTrusted) return MediaSession.ConnectionResult.reject()
        return MediaSession.ConnectionResult.AcceptedResultBuilder(session, controller)
            .setAvailableSessionCommands(
                MediaSession.ConnectionResult.DEFAULT_SESSION_AND_LIBRARY_COMMANDS.buildUpon()
                    .add(TOGGLE_FAVORITE)
                    .build()
            )
            .build()
    }

    /**
     * Plays only files. The player could also stream from the internet, which would ignore the
     * setting that keeps Obelus offline.
     */
    override fun onAddMediaItems(
        mediaSession: MediaSession,
        controller: MediaSession.ControllerInfo,
        mediaItems: List<MediaItem>,
    ): ListenableFuture<List<MediaItem>> =
        if (mediaItems.all { it.localConfiguration?.uri?.scheme == ContentResolver.SCHEME_FILE }) {
            Futures.immediateFuture(mediaItems)
        } else {
            Futures.immediateFailedFuture(UnsupportedOperationException("Only files can be played"))
        }

    /** The app itself shows how long the song is, which the player only knows once it is prepared. */
    override fun onPostConnect(session: MediaSession, controller: MediaSession.ControllerInfo) {
        if (
            controller.packageName != app.packageName ||
                session.isMediaNotificationController(controller)
        ) {
            return
        }
        scope.launch {
            restoring.join()
            if (player.playbackState == Player.STATE_IDLE && player.mediaItemCount > 0) {
                player.prepare()
            }
        }
    }

    /**
     * Called when something wants to play before there is a queue. Or, if not [isForPlayback], when
     * Android wants to show the last song after the phone was restarted.
     */
    override fun onPlaybackResumption(
        mediaSession: MediaSession,
        controller: MediaSession.ControllerInfo,
        isForPlayback: Boolean,
    ): ListenableFuture<MediaItemsWithStartPosition> =
        scope.future {
            restoring.join()
            val queue = List(player.mediaItemCount, player::getMediaItemAt)
            if (queue.isNotEmpty()) {
                if (isForPlayback) {
                    player.resuming = queue
                    MediaItemsWithStartPosition(
                        queue,
                        player.currentMediaItemIndex,
                        player.currentPosition,
                    )
                } else {
                    MediaItemsWithStartPosition(
                        listOf(describe(queue[player.currentMediaItemIndex])),
                        0,
                        player.currentPosition,
                    )
                }
            } else {
                check(isForPlayback) { "Nothing was played yet" }
                val songs = app.database.library().randomSongs(RANDOM_SONGS)
                MediaItemsWithStartPosition(songs.map { it.toMediaItem() }, 0, C.TIME_UNSET)
            }
        }

    /** Adds what Android can't look up itself: it may not read our files. */
    private suspend fun describe(item: MediaItem): MediaItem {
        val metadata = item.mediaMetadata
        val bitmap =
            metadata.artworkUri?.let { runCatching { artwork.loadBitmap(it).await() }.getOrNull() }
        val picture =
            bitmap?.let {
                ByteArrayOutputStream().apply { it.compress(Bitmap.CompressFormat.JPEG, 90, this) }
            }
        val progress = player.currentPosition.toDouble() / (metadata.durationMs ?: Long.MAX_VALUE)
        return item
            .buildUpon()
            .setMediaMetadata(
                metadata
                    .buildUpon()
                    .setArtworkData(
                        picture?.toByteArray(),
                        MediaMetadata.PICTURE_TYPE_FRONT_COVER,
                    )
                    .setExtras(
                        bundleOf(
                            MediaConstants.EXTRAS_KEY_COMPLETION_STATUS to
                                MediaConstants.EXTRAS_VALUE_COMPLETION_STATUS_PARTIALLY_PLAYED,
                            MediaConstants.EXTRAS_KEY_COMPLETION_PERCENTAGE to
                                progress.coerceIn(0.0, 1.0),
                        )
                    )
                    .build()
            )
            .build()
    }

    override fun onPlayerInteractionFinished(
        session: MediaSession,
        controllerInfo: MediaSession.ControllerInfo,
        playerCommands: Player.Commands,
    ) = onUse()

    override fun onCustomCommand(
        session: MediaSession,
        controller: MediaSession.ControllerInfo,
        customCommand: SessionCommand,
        args: Bundle,
    ): ListenableFuture<SessionResult> {
        onUse()
        val path = session.player.currentMediaItem?.mediaId
        if (customCommand != TOGGLE_FAVORITE || path == null) {
            return Futures.immediateFuture(SessionResult(SessionError.ERROR_NOT_SUPPORTED))
        }
        app.scope.launch {
            val song = app.database.library().findSong(path) ?: return@launch
            app.setFavorite(song, !app.database.listening().isFavorite(song.key).first())
        }
        return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
    }
}

/** Starts the player for a play button that is pressed while it isn't running. */
@OptIn(UnstableApi::class)
class PlayButtonReceiver : MediaButtonReceiver() {
    /** Android ends apps that are started like this, but then don't play anything. */
    override fun shouldStartForegroundService(context: Context, intent: Intent): Boolean =
        runBlocking {
            context.obelus.database.library().hasSongs()
        }
}
