package io.github.ladysharkyshark.obelus.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.Player
import io.github.ladysharkyshark.obelus.R
import io.github.ladysharkyshark.obelus.library.Playlist
import io.github.ladysharkyshark.obelus.library.PlaylistEntry
import io.github.ladysharkyshark.obelus.library.Song
import io.github.ladysharkyshark.obelus.obelus
import io.github.ladysharkyshark.obelus.playback.addToQueue
import io.github.ladysharkyshark.obelus.playback.play
import io.github.ladysharkyshark.obelus.playback.playNext
import io.github.ladysharkyshark.obelus.playback.shuffle
import kotlinx.coroutines.launch

/** A playlist that was made by hand, where songs can be moved and removed. */
@Composable
fun PlaylistScreen(id: Long, player: Player?, open: (Screen) -> Unit, back: () -> Unit) {
    val dao = LocalContext.current.obelus.database.playlists()
    val playlist by remember(id) { dao.playlist(id) }.collectAsStateWithLifecycle(null)
    val entries by remember(id) { dao.entries(id) }.collectAsStateWithLifecycle(null)
    val currentPlaylist = playlist
    val currentEntries = entries
    // The list only exists once it has songs, or it would forget its scroll position.
    if (currentPlaylist == null || currentEntries == null) BackHeader(back)
    else PlaylistPage(currentPlaylist, currentEntries, player, open, back)
}

private fun keyOf(entry: PlaylistEntry) = entry.place.id.toString()

@Composable
private fun PlaylistPage(
    playlist: Playlist,
    entries: List<PlaylistEntry>,
    player: Player?,
    open: (Screen) -> Unit,
    back: () -> Unit,
) {
    val app = LocalContext.current.obelus
    val list =
        rememberMovableList(entries, ::keyOf) { before, after ->
            app.scope.launch {
                app.database
                    .playlists()
                    .rearrange(
                        playlist.id,
                        before.map { it.place.id },
                        after.map { it.place.id },
                        System.currentTimeMillis(),
                    )
            }
        }
    val listState = rememberLazyListState()
    val reorderState = rememberReorderState(list, listState)
    val currentPath = rememberCurrentPath(player)
    val selected = list.selected
    val songs = list.items.mapNotNull { it.song }
    var addingToPlaylist by remember { mutableStateOf<List<Song>?>(null) }

    Column {
        if (selected.isEmpty()) {
            BackHeader(back) {
                PageMenu(playlist, songs, player, { addingToPlaylist = songs }, back)
            }
        } else {
            // As high as the other one, so that the songs stay where they are.
            SelectionHeader(list, Modifier.statusBarsPadding().heightIn(min = 64.dp))
        }
        LazyColumn(
            state = listState,
            // Otherwise the finger that drags a song can also scroll.
            userScrollEnabled = !list.isDragging,
            contentPadding = PaddingValues(start = 12.dp, end = 12.dp, bottom = pagePadding),
            modifier = Modifier.weight(1f),
        ) {
            item { PlaylistHeader(playlist, songs, player) }
            movableItems(list, ::keyOf, reorderState) { entry, dragged, handle ->
                val song = entry.song
                MovableRow(
                    title = song?.title ?: entry.place.lastTitle,
                    subtitle =
                        song?.artist
                            ?: stringResource(R.string.missing_song, entry.place.lastArtist),
                    artwork = song?.artwork,
                    isSelected = list.isSelected(entry),
                    dragged = dragged,
                    onClick = {
                        if (selected.isNotEmpty()) {
                            list.toggle(entry)
                        } else if (song != null) {
                            val index = list.items.filter { it.song != null }.indexOf(entry)
                            player?.play(songs, index)
                        }
                    },
                    onLongClick = { list.toggle(entry) },
                    handle = handle,
                    isCurrent = song != null && song.path == currentPath,
                    isFaded = song == null,
                ) {
                    if (selected.isEmpty()) {
                        EntryMenu(song, player, open) { list.change(list.items - entry) }
                    }
                }
            }
        }
        if (selected.isNotEmpty()) {
            val selectedSongs = selected.mapNotNull { it.song }
            SelectionActions {
                SelectionAction(R.drawable.ic_playlist_play, R.string.play_next) {
                    player?.playNext(selectedSongs)
                    list.stopSelecting()
                }
                SelectionAction(R.drawable.ic_queue_music, R.string.queue) {
                    player?.addToQueue(selectedSongs)
                    list.stopSelecting()
                }
                SelectionAction(R.drawable.ic_playlist_add, R.string.playlist) {
                    addingToPlaylist = selectedSongs
                }
                SelectionAction(R.drawable.ic_favorite, R.string.favorite) {
                    list.stopSelecting()
                    app.scope.launch { for (song in selectedSongs) app.setFavorite(song, true) }
                }
                SelectionAction(R.drawable.ic_playlist_remove, R.string.remove) {
                    list.change(list.items - selected.toSet())
                }
            }
        }
    }
    addingToPlaylist?.let {
        AddToPlaylist({ it }, onAdded = list::stopSelecting) { addingToPlaylist = null }
    }
}

@Composable
private fun PageMenu(
    playlist: Playlist,
    songs: List<Song>,
    player: Player?,
    onAddToPlaylist: () -> Unit,
    back: () -> Unit,
) {
    var isOpen by remember { mutableStateOf(false) }
    val close = { isOpen = false }
    Box {
        IconButton(onClick = { isOpen = true }) {
            Icon(painterResource(R.drawable.ic_more_vert), stringResource(R.string.playlist_menu))
        }
        PlaylistMenu(playlist, isOpen, close, onDeleted = back) {
            MenuItem(R.string.play_next, close) { player?.playNext(songs) }
            MenuItem(R.string.add_to_queue, close) { player?.addToQueue(songs) }
            MenuItem(R.string.add_to_playlist, close, onAddToPlaylist)
        }
    }
}

@Composable
private fun PlaylistHeader(playlist: Playlist, songs: List<Song>, player: Player?) {
    Column(Modifier.padding(start = 8.dp, end = 8.dp, bottom = 16.dp)) {
        Text(playlist.name, style = MaterialTheme.typography.headlineMedium)
        Text(
            if (songs.isEmpty()) stringResource(R.string.playlist_empty)
            else "${songCount(songs.size)}, ${longTime(songs.sumOf { it.durationMs })}",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        PlayButtons(
            onPlay = { player?.play(songs) },
            onShuffle = { player?.shuffle(songs) },
            enabled = player != null && songs.isNotEmpty(),
            modifier = Modifier.padding(top = 16.dp),
        )
    }
}

/** [song] is null if its file is missing, which leaves only removing it. */
@Composable
private fun EntryMenu(
    song: Song?,
    player: Player?,
    open: (Screen) -> Unit,
    onRemove: () -> Unit,
) {
    if (song == null) {
        IconButton(onClick = onRemove) {
            Icon(
                painterResource(R.drawable.ic_playlist_remove),
                stringResource(R.string.remove_from_playlist),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        return
    }
    var isOpen by remember { mutableStateOf(false) }
    val close = { isOpen = false }
    Box {
        IconButton(onClick = { isOpen = true }) {
            Icon(
                painterResource(R.drawable.ic_more_vert),
                stringResource(R.string.more),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        SongMenu(song, player, isOpen, close, open) {
            MenuItem(R.string.remove_from_playlist, close, onRemove)
        }
    }
}
