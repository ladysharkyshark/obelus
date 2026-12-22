package io.github.ladysharkyshark.obelus.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.Player
import io.github.ladysharkyshark.obelus.R
import io.github.ladysharkyshark.obelus.library.Song
import io.github.ladysharkyshark.obelus.obelus
import io.github.ladysharkyshark.obelus.playback.play
import io.github.ladysharkyshark.obelus.playback.shuffle
import java.time.ZonedDateTime

/** All songs with a heart, newest first. Or only those that have not been played for long. */
@Composable
fun FavoritesScreen(
    startWithForgotten: Boolean,
    player: Player?,
    open: (Screen) -> Unit,
    back: () -> Unit,
) {
    val app = LocalContext.current.obelus
    var onlyForgotten by rememberSaveable { mutableStateOf(startWithForgotten) }
    val months by
        app.settings.forgottenMonths.collectAsStateWithLifecycle(
            app.settings.forgottenMonths.default
        )
    val favorites by
        remember { app.database.listening().favorites() }.collectAsStateWithLifecycle(null)
    val forgotten by rememberForgottenFavorites()
    val shown = if (onlyForgotten) forgotten else favorites
    val currentPath = rememberCurrentPath(player)

    Column {
        BackHeader(back, stringResource(R.string.favorites))
        SingleChoiceSegmentedButtonRow(
            Modifier.fillMaxWidth().padding(horizontal = pagePadding).padding(bottom = 12.dp)
        ) {
            listOf(R.string.all_favorites, R.string.forgotten).forEachIndexed { index, label ->
                SegmentedButton(
                    selected = onlyForgotten == (index == 1),
                    onClick = { onlyForgotten = index == 1 },
                    shape = SegmentedButtonDefaults.itemShape(index, 2),
                    icon = {},
                ) {
                    Text(stringResource(label))
                }
            }
        }
        val songs = shown ?: return@Column
        if (songs.isEmpty()) {
            EmptyPage(
                if (onlyForgotten) pluralStringResource(R.plurals.no_forgotten, months, months)
                else stringResource(R.string.no_favorites)
            )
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

/** Favorites that were not played for as long as the settings say. Null until they are loaded. */
@Composable
fun rememberForgottenFavorites(): State<List<Song>?> {
    val app = LocalContext.current.obelus
    val settings = app.settings
    val months by
        settings.forgottenMonths.collectAsStateWithLifecycle(settings.forgottenMonths.default)
    val rule by settings.playRule.collectAsStateWithLifecycle(settings.playRule.default)
    return remember(months, rule) {
            val before = ZonedDateTime.now().minusMonths(months.toLong()).toInstant()
            app.database
                .listening()
                .forgottenFavorites(before.toEpochMilli(), rule.ms, rule.percent)
        }
        .collectAsStateWithLifecycle(null)
}
