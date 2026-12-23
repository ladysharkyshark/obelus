package io.github.ladysharkyshark.obelus.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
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
import io.github.ladysharkyshark.obelus.playback.addToQueue
import io.github.ladysharkyshark.obelus.playback.play
import io.github.ladysharkyshark.obelus.playback.playNext
import io.github.ladysharkyshark.obelus.playback.shuffle
import java.time.ZonedDateTime
import kotlinx.coroutines.launch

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
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    var addingToPlaylist by remember { mutableStateOf<List<Song>?>(null) }
    // Nothing here can be moved, so there is nothing to save.
    val list = rememberMovableList(shown.orEmpty(), Song::key) { _, _ -> }
    val selected = list.selected

    fun removeSelected() {
        list.stopSelecting()
        scope.launch {
            val dao = app.database.listening()
            val removed = dao.removeFavorites(selected.map { it.key }.toSet())
            val count = removed.size
            val text = app.resources.getQuantityString(R.plurals.removed_favorites, count, count)
            // Otherwise this one would wait for the one before it.
            snackbar.currentSnackbarData?.dismiss()
            val undo = app.getString(R.string.undo)
            val result = snackbar.showSnackbar(text, undo, duration = SnackbarDuration.Long)
            if (result == SnackbarResult.ActionPerformed) dao.addFavorites(removed)
        }
    }

    Column {
        if (selected.isEmpty()) {
            BackHeader(back, stringResource(R.string.favorites))
        } else {
            // As high as the other one, so that the songs stay where they are.
            SelectionHeader(list, Modifier.statusBarsPadding().heightIn(min = 64.dp))
        }
        SingleChoiceSegmentedButtonRow(
            Modifier.fillMaxWidth().padding(horizontal = pagePadding).padding(bottom = 12.dp)
        ) {
            listOf(R.string.all_favorites, R.string.forgotten).forEachIndexed { index, label ->
                SegmentedButton(
                    selected = onlyForgotten == (index == 1),
                    onClick = {
                        list.stopSelecting()
                        onlyForgotten = index == 1
                    },
                    shape = SegmentedButtonDefaults.itemShape(index, 2),
                    icon = {},
                ) {
                    Text(stringResource(label))
                }
            }
        }
        val songs = shown ?: return@Column
        Box(Modifier.weight(1f)) {
            if (songs.isEmpty()) {
                EmptyPage(
                    if (onlyForgotten) pluralStringResource(R.plurals.no_forgotten, months, months)
                    else stringResource(R.string.no_favorites)
                )
            } else {
                LazyColumn(
                    contentPadding = PaddingValues(start = 8.dp, end = 8.dp, bottom = pagePadding)
                ) {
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
                        MovableRow(
                            title = song.title,
                            subtitle = song.artist,
                            covers = listOfNotNull(song.artwork),
                            isSelected = list.isSelected(song),
                            dragged = 0,
                            onClick = {
                                if (selected.isEmpty()) player?.play(songs, index)
                                else list.toggle(song)
                            },
                            onLongClick = { list.toggle(song) },
                            handle = null,
                            isCurrent = song.path == currentPath,
                        ) {
                            Text(
                                trackLength(song.durationMs),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                // Without the menu, it would touch the edge.
                                modifier =
                                    Modifier.padding(end = if (selected.isEmpty()) 0.dp else 16.dp),
                            )
                            if (selected.isEmpty()) {
                                var isMenuOpen by remember { mutableStateOf(false) }
                                Box {
                                    MoreButton { isMenuOpen = true }
                                    SongMenu(song, player, isMenuOpen, { isMenuOpen = false }, open)
                                }
                            }
                        }
                    }
                }
            }
            // Also over the empty page, after removing everything.
            SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter))
        }
        if (selected.isNotEmpty()) {
            SelectionActions {
                SelectionAction(R.drawable.ic_playlist_play, R.string.play_next) {
                    player?.playNext(selected)
                    list.stopSelecting()
                }
                SelectionAction(R.drawable.ic_queue_music, R.string.queue) {
                    player?.addToQueue(selected)
                    list.stopSelecting()
                }
                SelectionAction(R.drawable.ic_playlist_add, R.string.playlist) {
                    addingToPlaylist = selected
                }
                SelectionAction(R.drawable.ic_playlist_remove, R.string.remove) { removeSelected() }
            }
        }
    }
    addingToPlaylist?.let {
        AddToPlaylist({ it }, onAdded = list::stopSelecting) { addingToPlaylist = null }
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
    val asleep by
        settings.countAsleep.collectAsStateWithLifecycle(settings.countAsleep.default)
    return remember(months, rule, asleep) {
            val before = ZonedDateTime.now().minusMonths(months.toLong()).toInstant()
            app.database
                .listening()
                .forgottenFavorites(before.toEpochMilli(), rule.ms, rule.percent, asleep)
        }
        .collectAsStateWithLifecycle(null)
}
