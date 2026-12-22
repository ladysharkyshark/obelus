package io.github.ladysharkyshark.obelus.playback

import android.app.StatusBarManager
import android.content.ComponentName
import android.content.Context
import android.graphics.drawable.Icon
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import android.widget.Toast
import androidx.annotation.OptIn
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.common.util.Util
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import io.github.ladysharkyshark.obelus.R
import io.github.ladysharkyshark.obelus.obelus
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.delay
import kotlinx.coroutines.guava.await
import kotlinx.coroutines.launch

private data class TileContent(val title: String?, val isPlaying: Boolean)

/** Only used on the main thread, by the player's service and by the tile's. */
private var content = TileContent(null, false)

/** The tile in Android's quick settings that plays and pauses. */
@OptIn(UnstableApi::class)
class PlayTile : TileService() {
    override fun onTileAdded() = show()

    override fun onStartListening() = show()

    private fun show() {
        val tile = qsTile ?: return
        tile.state = if (content.isPlaying) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        tile.subtitle = content.title
        tile.stateDescription = getString(if (content.isPlaying) R.string.playing else R.string.paused)
        tile.updateTile()
    }

    override fun onClick() {
        val app = obelus
        // The app's scope, because Android can end this service right after the tap.
        app.scope.launch {
            val token = SessionToken(app, ComponentName(app, PlaybackService::class.java))
            val connection = MediaController.Builder(app, token).buildAsync()
            try {
                val player = connection.await()
                if (Util.shouldShowPlayButton(player)) {
                    player.play()
                    // The connection keeps the player's service alive until it does so itself.
                    delay(10.seconds)
                } else {
                    player.pause()
                }
            } finally {
                MediaController.releaseFuture(connection)
            }
        }
    }
}

/** Tells the tile what is playing. */
@OptIn(UnstableApi::class)
class TileUpdater(private val context: Context) : Player.Listener {
    override fun onEvents(player: Player, events: Player.Events) {
        val current =
            TileContent(
                player.mediaMetadata.title?.toString(),
                !Util.shouldShowPlayButton(player),
            )
        if (current == content) return
        content = current
        TileService.requestListeningState(context, ComponentName(context, PlayTile::class.java))
    }
}

/** Lets Android ask whether to add the tile. */
fun askToAddTile(context: Context) {
    context
        .getSystemService(StatusBarManager::class.java)
        .requestAddTileService(
            ComponentName(context, PlayTile::class.java),
            context.getString(R.string.app_name),
            Icon.createWithResource(context, R.drawable.ic_music_note),
            context.mainExecutor,
        ) { result ->
            if (result == StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ALREADY_ADDED) {
                Toast.makeText(context, R.string.tile_already_added, Toast.LENGTH_SHORT).show()
            }
        }
}
