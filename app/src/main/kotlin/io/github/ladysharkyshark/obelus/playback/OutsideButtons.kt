package io.github.ladysharkyshark.obelus.playback

import android.content.Context
import androidx.annotation.OptIn
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.CommandButton
import androidx.media3.session.MediaSession
import io.github.ladysharkyshark.obelus.OutsideButton
import io.github.ladysharkyshark.obelus.R
import io.github.ladysharkyshark.obelus.obelus
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map

private data class Modes(val path: String?, val shuffle: Boolean, val repeat: Int)

/**
 * Keeps the buttons up to date that the notification, the lock screen, watches and cars show beside
 * play, previous and next. Runs until cancelled.
 */
@kotlin.OptIn(ExperimentalCoroutinesApi::class)
@OptIn(UnstableApi::class)
suspend fun offerOutsideButtons(context: Context, session: MediaSession) {
    val app = context.obelus
    val player = session.player
    val modes =
        callbackFlow {
                fun send() {
                    val path = player.currentMediaItem?.mediaId
                    trySend(Modes(path, player.shuffleModeEnabled, player.repeatMode))
                }
                val listener =
                    object : Player.Listener {
                        override fun onEvents(player: Player, events: Player.Events) = send()
                    }
                player.addListener(listener)
                send()
                awaitClose { player.removeListener(listener) }
            }
            .conflate()
            .distinctUntilChanged()
    val isFavorite =
        modes
            .map { it.path }
            .distinctUntilChanged()
            .flatMapLatest { path -> path?.let { app.database.library().song(it) } ?: flowOf(null) }
            .flatMapLatest { song ->
                song?.let { app.database.listening().isFavorite(it.key) } ?: flowOf(false)
            }
    combine(app.settings.outsideButtons, modes, isFavorite) { buttons, modes, isFavorite ->
            buttons.mapNotNull { it.toCommandButton(context, modes, isFavorite) }
        }
        .collect(session::setMediaButtonPreferences)
}

@OptIn(UnstableApi::class)
private fun OutsideButton.toCommandButton(
    context: Context,
    modes: Modes,
    isFavorite: Boolean,
): CommandButton? {
    val button =
        when (this) {
            OutsideButton.Shuffle ->
                CommandButton.Builder(
                        if (modes.shuffle) CommandButton.ICON_SHUFFLE_ON
                        else CommandButton.ICON_SHUFFLE_OFF
                    )
                    .setDisplayName(context.getString(R.string.shuffle))
                    .setPlayerCommand(Player.COMMAND_SET_SHUFFLE_MODE, !modes.shuffle)
            OutsideButton.Favorite ->
                CommandButton.Builder(
                        if (isFavorite) CommandButton.ICON_HEART_FILLED
                        else CommandButton.ICON_HEART_UNFILLED
                    )
                    .setDisplayName(
                        context.getString(
                            if (isFavorite) R.string.remove_favorite else R.string.add_favorite
                        )
                    )
                    .setSessionCommand(TOGGLE_FAVORITE)
            OutsideButton.Repeat -> {
                // The same order as in the player.
                val (icon, next) =
                    when (modes.repeat) {
                        Player.REPEAT_MODE_OFF ->
                            CommandButton.ICON_REPEAT_OFF to Player.REPEAT_MODE_ONE
                        Player.REPEAT_MODE_ONE ->
                            CommandButton.ICON_REPEAT_ONE to Player.REPEAT_MODE_ALL
                        else -> CommandButton.ICON_REPEAT_ALL to Player.REPEAT_MODE_OFF
                    }
                CommandButton.Builder(icon)
                    .setDisplayName(context.getString(R.string.repeat))
                    .setPlayerCommand(Player.COMMAND_SET_REPEAT_MODE, next)
            }
            OutsideButton.Stop ->
                CommandButton.Builder(CommandButton.ICON_STOP)
                    .setDisplayName(context.getString(R.string.stop))
                    .setPlayerCommand(Player.COMMAND_STOP)
            OutsideButton.None -> return null
        }
    // Beside previous and next, instead of replacing them.
    return button.setSlots(CommandButton.SLOT_OVERFLOW).build()
}
