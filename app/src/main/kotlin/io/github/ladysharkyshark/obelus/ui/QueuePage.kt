package io.github.ladysharkyshark.obelus.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.ui.compose.state.rememberPlaylistState
import io.github.ladysharkyshark.obelus.R
import io.github.ladysharkyshark.obelus.library.Song
import io.github.ladysharkyshark.obelus.obelus
import io.github.ladysharkyshark.obelus.playback.replaceUpcoming
import kotlinx.coroutines.launch

/** A song in the queue. The same song can be in it several times, so [key] counts them. */
private data class Upcoming(val key: String, val item: MediaItem)

/** Counts from the end, so that keys stay the same while the queue plays. */
private fun List<MediaItem>.withKeys(): List<Upcoming> {
    val seen = HashMap<String, Int>()
    return asReversed()
        .map { Upcoming("${seen.merge(it.mediaId, 1, Int::plus)} ${it.mediaId}", it) }
        .asReversed()
}

/**
 * [onDragging] hears when a song starts and stops being dragged. [cornerButtons] are in the
 * bottom corner, except while songs are selected.
 */
@Composable
fun QueuePage(
    player: Player?,
    onDragging: (Boolean) -> Unit,
    cornerButtons: @Composable () -> Unit,
) {
    val app = LocalContext.current.obelus
    val playlist = rememberPlaylistState(player)
    val current = playlist.currentMediaItemIndex
    val songs =
        remember(playlist.timeline, current) {
            (current + 1 until playlist.mediaItemCount).map(playlist::getMediaItemAt).withKeys()
        }
    val list =
        rememberMovableList(
            songs,
            key = Upcoming::key,
            withNewKeys = { order -> order.map { it.item }.withKeys() },
        ) { before, after ->
            player?.replaceUpcoming(before.map { it.item }, after.map { it.item })
        }
    val upcoming = list.items
    val selected = list.selected
    val listState = rememberLazyListState()
    val reorderState = rememberReorderState(list, listState)
    var addingToPlaylist by remember { mutableStateOf<List<Upcoming>?>(null) }

    suspend fun songsOf(entries: List<Upcoming>): List<Song> {
        val paths = entries.map { it.item.mediaId }
        val found = app.database.library().findSongs(paths.distinct()).associateBy { it.path }
        return paths.mapNotNull { found[it] }
    }

    Column(Modifier.fillMaxSize()) {
        if (selected.isEmpty()) {
            QueueHeader(upcoming, player)
        } else {
            SelectionHeader(list)
        }
        if (current in 0 until playlist.mediaItemCount) {
            CurrentSong(playlist.getMediaItemAt(current))
        }
        LazyColumn(
            state = listState,
            // Otherwise the finger that drags a song can also scroll.
            userScrollEnabled = !list.isDragging,
            contentPadding = PaddingValues(start = 12.dp, end = 12.dp, bottom = 16.dp),
            modifier = Modifier.weight(1f),
        ) {
            item {
                SectionTitle(
                    stringResource(
                        if (upcoming.isEmpty()) R.string.queue_ends else R.string.playing_next
                    ),
                    Modifier.padding(horizontal = 8.dp),
                )
            }
            movableItems(list, Upcoming::key, reorderState, onDragging) { entry, dragged, handle ->
                val song = entry.item.mediaMetadata
                MovableRow(
                    title = song.title?.toString().orEmpty(),
                    subtitle = song.artist?.toString(),
                    covers = listOfNotNull(song.artworkUri?.toString()),
                    isSelected = list.isSelected(entry),
                    dragged = dragged,
                    onClick = {
                        if (selected.isNotEmpty()) {
                            list.toggle(entry)
                        } else {
                            player?.seekToDefaultPosition(current + 1 + upcoming.indexOf(entry))
                            player?.play()
                        }
                    },
                    onLongClick = { list.toggle(entry) },
                    handle = handle,
                ) {
                    Text(
                        trackLength(song.durationMs ?: 0),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        if (selected.isNotEmpty()) {
            val others = upcoming - selected.toSet()
            SelectionActions {
                SelectionAction(R.drawable.ic_playlist_play, R.string.play_next) {
                    list.change(selected + others)
                    list.stopSelecting()
                }
                SelectionAction(R.drawable.ic_vertical_align_bottom, R.string.move_to_end) {
                    list.change(others + selected)
                    list.stopSelecting()
                }
                SelectionAction(R.drawable.ic_playlist_add, R.string.playlist) {
                    addingToPlaylist = selected
                }
                SelectionAction(R.drawable.ic_favorite, R.string.favorite) {
                    list.stopSelecting()
                    app.scope.launch {
                        for (song in songsOf(selected)) app.setFavorite(song, true)
                    }
                }
                SelectionAction(R.drawable.ic_playlist_remove, R.string.remove) {
                    list.change(others)
                    list.stopSelecting()
                }
            }
        } else {
            Box(Modifier.align(Alignment.End)) { cornerButtons() }
        }
    }
    addingToPlaylist?.let { entries ->
        AddToPlaylist({ songsOf(entries) }, onAdded = list::stopSelecting) {
            addingToPlaylist = null
        }
    }
}

@Composable
private fun QueueHeader(upcoming: List<Upcoming>, player: Player?) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.padding(start = 20.dp, end = 12.dp, bottom = 8.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Text(stringResource(R.string.queue), style = MaterialTheme.typography.headlineMedium)
            val time = longTime(upcoming.sumOf { it.item.mediaMetadata.durationMs ?: 0 })
            Text(
                pluralStringResource(R.plurals.songs_left, upcoming.size, upcoming.size, time),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        ShuffleButton(player)
    }
}

@Composable
private fun CurrentSong(item: MediaItem) {
    Surface(
        color = MaterialTheme.colorScheme.secondaryContainer,
        shape = MaterialTheme.shapes.extraLarge,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp),
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(10.dp),
        ) {
            Cover(item.mediaMetadata.artworkUri?.toString(), Modifier.size(60.dp))
            SongText(
                item.mediaMetadata.title?.toString().orEmpty(),
                item.mediaMetadata.artist?.toString(),
                Modifier.weight(1f),
            )
            Icon(
                painterResource(R.drawable.ic_graphic_eq),
                contentDescription = null,
                modifier = Modifier.padding(end = 12.dp),
            )
        }
    }
}
