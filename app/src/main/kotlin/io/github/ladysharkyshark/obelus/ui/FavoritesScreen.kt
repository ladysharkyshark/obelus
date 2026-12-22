package io.github.ladysharkyshark.obelus.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.Player
import io.github.ladysharkyshark.obelus.R
import io.github.ladysharkyshark.obelus.obelus
import io.github.ladysharkyshark.obelus.playback.play
import io.github.ladysharkyshark.obelus.playback.shuffle

/** All songs with a heart, newest first. */
@Composable
fun FavoritesScreen(player: Player?, open: (Screen) -> Unit) {
    val app = LocalContext.current.obelus
    val favorites by
        remember { app.database.listening().favorites() }.collectAsStateWithLifecycle(null)
    val currentPath = rememberCurrentPath(player)

    Column {
        PageHeader(stringResource(R.string.favorites))
        val songs = favorites ?: return@Column
        if (songs.isEmpty()) {
            EmptyPage(stringResource(R.string.no_favorites))
            return@Column
        }
        LazyColumn(contentPadding = PaddingValues(start = 8.dp, end = 8.dp, bottom = pagePadding)) {
            item {
                Column(Modifier.padding(horizontal = 8.dp)) {
                    Text(
                        "${songCount(songs.size)}, ${longTime(songs.sumOf { it.durationMs })}",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    PlayButtons(
                        onPlay = { player?.play(songs) },
                        onShuffle = { player?.shuffle(songs) },
                        enabled = player != null,
                        modifier = Modifier.padding(vertical = 16.dp),
                    )
                }
            }
            itemsIndexed(songs, key = { _, song -> song.key }) { index, song ->
                SongRow(
                    song = song,
                    subtitle = song.artist,
                    trailing = trackLength(song.durationMs),
                    player = player,
                    onClick = { player?.play(songs, index) },
                    open = open,
                    isCurrent = song.path == currentPath,
                )
            }
        }
    }
}
