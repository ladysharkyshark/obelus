package io.github.ladysharkyshark.obelus.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.media3.common.Player
import androidx.media3.ui.compose.state.rememberCurrentMediaItemState
import androidx.media3.ui.compose.state.rememberNextButtonState
import androidx.media3.ui.compose.state.rememberPlayPauseButtonState
import io.github.ladysharkyshark.obelus.R

/** What is playing, above the bottom bar. Takes no space while the queue is empty. */
@Composable
fun MiniPlayer(player: Player?, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val current = rememberCurrentMediaItemState(player)
    if (current.mediaItem == null) return
    val metadata = current.mediaMetadata
    val artwork = metadata.artworkUri?.toString()

    CoverTheme(artwork) {
        Surface(
            color = MaterialTheme.colorScheme.secondaryContainer,
            shape = MaterialTheme.shapes.extraLarge,
            modifier = modifier.padding(start = 10.dp, end = 10.dp, top = 8.dp),
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
                modifier =
                    Modifier.clickable(
                            onClickLabel = stringResource(R.string.open_player),
                            onClick = onClick,
                        )
                        .padding(8.dp),
            ) {
                Cover(artwork, Modifier.size(46.dp))
                SongText(
                    metadata.title?.toString().orEmpty(),
                    metadata.artist?.toString(),
                    Modifier.weight(1f),
                )
                PlayPauseIcon(player)
                val next = rememberNextButtonState(player)
                IconButton(onClick = next::onClick, enabled = next.isEnabled) {
                    Icon(
                        painterResource(R.drawable.ic_skip_next_filled),
                        stringResource(R.string.next),
                    )
                }
            }
        }
    }
}

@Composable
private fun PlayPauseIcon(player: Player?) {
    val state = rememberPlayPauseButtonState(player)
    IconButton(onClick = state::onClick, enabled = state.isEnabled) {
        if (state.showPlay) {
            Icon(painterResource(R.drawable.ic_play_arrow_filled), stringResource(R.string.play))
        } else {
            Icon(painterResource(R.drawable.ic_pause_filled), stringResource(R.string.pause))
        }
    }
}

/** The path of the current song, for marking it in lists. */
@Composable
fun rememberCurrentPath(player: Player?): String? =
    rememberCurrentMediaItemState(player).mediaItem?.mediaId
