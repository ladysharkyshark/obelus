package io.github.ladysharkyshark.obelus.ui

import androidx.compose.foundation.combinedClickable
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.ui.compose.state.rememberPlaylistState
import io.github.ladysharkyshark.obelus.R
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState

/** A song in the queue. The same song can be in it several times, so [key] counts them. */
private data class Upcoming(val key: String, val item: MediaItem)

@Composable
fun QueuePage(player: Player?) {
    val playlist = rememberPlaylistState(player)
    val current = playlist.currentMediaItemIndex
    val upcoming =
        remember(playlist.timeline, current) {
            val seen = HashMap<String, Int>()
            (current + 1 until playlist.mediaItemCount).map {
                val item = playlist.getMediaItemAt(it)
                Upcoming("${seen.merge(item.mediaId, 1, Int::plus)} ${item.mediaId}", item)
            }
        }
    // Follows the finger at once. The player hears about it when the song is dropped.
    var shown by remember(upcoming) { mutableStateOf(upcoming) }
    val listState = rememberLazyListState()
    val reorderState =
        rememberReorderableLazyListState(listState) { from, to ->
            val fromIndex = shown.indexOfFirst { it.key == from.key }
            val toIndex = shown.indexOfFirst { it.key == to.key }
            if (fromIndex >= 0 && toIndex >= 0) {
                shown = shown.toMutableList().apply { add(toIndex, removeAt(fromIndex)) }
            }
        }

    Column(Modifier.fillMaxSize()) {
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
        if (current in 0 until playlist.mediaItemCount) {
            CurrentSong(playlist.getMediaItemAt(current))
        }
        LazyColumn(
            state = listState,
            contentPadding = PaddingValues(start = 12.dp, end = 12.dp, bottom = 16.dp),
        ) {
            item {
                SectionTitle(
                    stringResource(
                        if (upcoming.isEmpty()) R.string.queue_ends else R.string.playing_next
                    ),
                    Modifier.padding(horizontal = 8.dp),
                )
            }
            items(shown, key = { it.key }) { entry ->
                ReorderableItem(reorderState, key = entry.key) { isDragging ->
                    // Where the player has it, which only differs from here during a drag.
                    val index = current + 1 + upcoming.indexOf(entry)
                    QueueRow(
                        item = entry.item,
                        isDragging = isDragging,
                        onClick = {
                            player?.seekToDefaultPosition(index)
                            player?.play()
                        },
                        onRemove = { player?.removeMediaItem(index) },
                        handle =
                            Modifier.draggableHandle(
                                onDragStopped = {
                                    val target = current + 1 + shown.indexOf(entry)
                                    if (target != index) player?.moveMediaItem(index, target)
                                }
                            ),
                    )
                }
            }
        }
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

@Composable
private fun QueueRow(
    item: MediaItem,
    isDragging: Boolean,
    onClick: () -> Unit,
    onRemove: () -> Unit,
    handle: Modifier,
) {
    var isMenuOpen by remember { mutableStateOf(false) }
    val colors = MaterialTheme.colorScheme
    Surface(
        color = if (isDragging) colors.surfaceContainerHighest else colors.surfaceContainer,
        shape = MaterialTheme.shapes.large,
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            modifier =
                Modifier.clip(MaterialTheme.shapes.large)
                    .combinedClickable(onLongClick = { isMenuOpen = true }, onClick = onClick)
                    .padding(start = 8.dp, top = 4.dp, bottom = 4.dp),
        ) {
            Cover(item.mediaMetadata.artworkUri?.toString(), Modifier.size(48.dp), corner = 10.dp)
            SongText(
                item.mediaMetadata.title?.toString().orEmpty(),
                item.mediaMetadata.artist?.toString(),
                Modifier.weight(1f),
            )
            Text(
                trackLength(item.mediaMetadata.durationMs ?: 0),
                style = MaterialTheme.typography.bodyMedium,
                color = colors.onSurfaceVariant,
            )
            Box {
                IconButton(onClick = {}, modifier = handle) {
                    Icon(
                        painterResource(R.drawable.ic_drag_handle),
                        stringResource(R.string.move),
                        tint = colors.onSurfaceVariant,
                    )
                }
                DropdownMenu(
                    expanded = isMenuOpen,
                    onDismissRequest = { isMenuOpen = false },
                    containerColor = colors.surfaceContainerHigh,
                ) {
                    MenuItem(R.string.remove_from_queue, { isMenuOpen = false }, onRemove)
                }
            }
        }
    }
}
