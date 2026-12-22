package io.github.ladysharkyshark.obelus.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DontMemoize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.ui.compose.state.rememberPlaylistState
import io.github.ladysharkyshark.obelus.R
import io.github.ladysharkyshark.obelus.obelus
import io.github.ladysharkyshark.obelus.playback.replaceUpcoming
import kotlinx.coroutines.launch
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState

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
 * [onDragging] hears when a song starts and stops being dragged. [backButton] is in the bottom
 * corner, except while songs are selected.
 */
@Composable
fun QueuePage(player: Player?, onDragging: (Boolean) -> Unit, backButton: @Composable () -> Unit) {
    val app = LocalContext.current.obelus
    val playlist = rememberPlaylistState(player)
    val current = playlist.currentMediaItemIndex
    val upcoming =
        remember(playlist.timeline, current) {
            (current + 1 until playlist.mediaItemCount).map(playlist::getMediaItemAt).withKeys()
        }
    // Follows the finger at once. The player hears about it when the song is dropped.
    var shown by remember(upcoming) { mutableStateOf(upcoming) }
    var draggedKey by remember { mutableStateOf<String?>(null) }
    var selectedKeys by remember { mutableStateOf(emptySet<String>()) }
    // Without those that have started playing since.
    val selected = upcoming.filter { it.key in selectedKeys }

    /** [order] can also have fewer songs than before. */
    fun change(order: List<Upcoming>) {
        val changed = order.map { it.item }.withKeys()
        // Keys count, so moving a song that is there twice can swap them.
        selectedKeys =
            changed.indices.filter { order[it].key in selectedKeys }.map { changed[it].key }.toSet()
        shown = changed
        player?.replaceUpcoming(upcoming.map { it.item }, changed.map { it.item })
    }

    // The drag handle keeps its callbacks from when it was first shown, which would drop the song
    // into an old queue with an old selection. A reference to a local function equals the older
    // ones, and so would never replace them. A new lambda doesn't.
    val drop by
        rememberUpdatedState(
            @DontMemoize { key: String ->
                val entry = shown.find { it.key == key }
                if (entry != null && shown != upcoming) {
                    // The rest of the selection comes along if the song is part of it.
                    val moving = if (key in selectedKeys) selected.toSet() else setOf(entry)
                    change(moveTogether(upcoming, shown, moving, entry))
                }
            }
        )

    // While one of the selection is dragged, it stands for all of them.
    val rows =
        if (draggedKey in selectedKeys) {
            shown.filter { it.key == draggedKey || it.key !in selectedKeys }
        } else {
            shown
        }

    val listState = rememberLazyListState()
    val reorderState =
        rememberReorderableLazyListState(listState) { from, to ->
            val fromIndex = shown.indexOfFirst { it.key == from.key }
            val toIndex = shown.indexOfFirst { it.key == to.key }
            if (fromIndex >= 0 && toIndex >= 0) {
                shown = shown.toMutableList().apply { add(toIndex, removeAt(fromIndex)) }
            }
        }

    BackHandler(enabled = selected.isNotEmpty()) { selectedKeys = emptySet() }

    Column(Modifier.fillMaxSize()) {
        if (selected.isEmpty()) {
            QueueHeader(upcoming, player)
        } else {
            SelectionHeader(
                count = selected.size,
                onStop = { selectedKeys = emptySet() },
                onSelectBetween = {
                    val first = upcoming.indexOf(selected.first())
                    val last = upcoming.indexOf(selected.last())
                    selectedKeys = upcoming.subList(first, last + 1).map { it.key }.toSet()
                },
                onSelectAll = { selectedKeys = upcoming.map { it.key }.toSet() },
            )
        }
        if (current in 0 until playlist.mediaItemCount) {
            CurrentSong(playlist.getMediaItemAt(current))
        }
        LazyColumn(
            state = listState,
            // Otherwise the finger that drags a song can also scroll.
            userScrollEnabled = draggedKey == null,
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
            items(rows, key = { it.key }) { entry ->
                ReorderableItem(reorderState, key = entry.key) { isDragging ->
                    val isSelected = entry.key in selectedKeys
                    fun toggle() {
                        selectedKeys =
                            if (isSelected) selectedKeys - entry.key else selectedKeys + entry.key
                    }
                    QueueRow(
                        item = entry.item,
                        isSelected = isSelected,
                        dragged = if (!isDragging) 0 else if (isSelected) selected.size else 1,
                        onClick = {
                            if (selected.isNotEmpty()) {
                                toggle()
                            } else {
                                player?.seekToDefaultPosition(current + 1 + upcoming.indexOf(entry))
                                player?.play()
                            }
                        },
                        onLongClick = ::toggle,
                        handle =
                            Modifier.draggableHandle(
                                onDragStarted = {
                                    draggedKey = entry.key
                                    onDragging(true)
                                },
                                onDragStopped = {
                                    draggedKey = null
                                    onDragging(false)
                                    drop(entry.key)
                                },
                            ),
                    )
                }
            }
        }
        if (selected.isNotEmpty()) {
            val others = upcoming - selected.toSet()
            SelectionActions(
                onPlayNext = {
                    change(selected + others)
                    selectedKeys = emptySet()
                },
                onMoveToEnd = {
                    change(others + selected)
                    selectedKeys = emptySet()
                },
                onFavorite = {
                    selectedKeys = emptySet()
                    app.scope.launch {
                        val paths = selected.map { it.item.mediaId }.distinct()
                        for (song in app.database.library().findSongs(paths)) {
                            app.setFavorite(song, true)
                        }
                    }
                },
                onRemove = {
                    change(others)
                    selectedKeys = emptySet()
                },
            )
        } else {
            Box(Modifier.align(Alignment.End)) { backButton() }
        }
    }
}

/**
 * The order after dropping [dragged] together with everything in [moving]. [after] has only the
 * dragged one in its new place. The others gather there, in the order they had [before].
 */
fun <T> moveTogether(before: List<T>, after: List<T>, moving: Set<T>, dragged: T): List<T> {
    val (group, others) = before.partition { it in moving }
    val split = after.takeWhile { it != dragged }.count { it !in moving }
    return others.take(split) + group + others.drop(split)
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
private fun SelectionHeader(
    count: Int,
    onStop: () -> Unit,
    onSelectBetween: () -> Unit,
    onSelectAll: () -> Unit,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.padding(start = 8.dp, end = 12.dp, bottom = 8.dp),
    ) {
        IconButton(onClick = onStop) {
            Icon(painterResource(R.drawable.ic_close), stringResource(R.string.stop_selecting))
        }
        Text(
            pluralStringResource(R.plurals.selected, count, count),
            style = MaterialTheme.typography.titleLarge,
            modifier = Modifier.weight(1f).padding(vertical = 12.dp),
        )
        IconButton(onClick = onSelectBetween, enabled = count > 1) {
            Icon(
                painterResource(R.drawable.ic_select_between),
                stringResource(R.string.select_between),
            )
        }
        IconButton(onClick = onSelectAll) {
            Icon(painterResource(R.drawable.ic_select_all), stringResource(R.string.select_all))
        }
    }
}

@Composable
private fun SelectionActions(
    onPlayNext: () -> Unit,
    onMoveToEnd: () -> Unit,
    onFavorite: () -> Unit,
    onRemove: () -> Unit,
) {
    Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp)) {
            SelectionAction(R.drawable.ic_playlist_play, R.string.play_next, onPlayNext)
            SelectionAction(R.drawable.ic_vertical_align_bottom, R.string.move_to_end, onMoveToEnd)
            SelectionAction(R.drawable.ic_favorite, R.string.favorite, onFavorite)
            SelectionAction(R.drawable.ic_playlist_remove, R.string.remove, onRemove)
        }
    }
}

@Composable
private fun RowScope.SelectionAction(icon: Int, label: Int, onClick: () -> Unit) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
        modifier =
            Modifier.weight(1f)
                .clip(MaterialTheme.shapes.large)
                .clickable(role = Role.Button, onClick = onClick)
                .padding(vertical = 12.dp),
    ) {
        Icon(painterResource(icon), contentDescription = null)
        Text(stringResource(label), style = MaterialTheme.typography.labelMedium)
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

/** [dragged] is how many songs move with this row, or 0 if it isn't being dragged. */
@Composable
private fun QueueRow(
    item: MediaItem,
    isSelected: Boolean,
    dragged: Int,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    handle: Modifier,
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        color =
            if (isSelected) colors.secondaryContainer
            else if (dragged > 0) colors.surfaceContainerHighest else colors.surfaceContainer,
        shape = MaterialTheme.shapes.large,
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            modifier =
                Modifier.clip(MaterialTheme.shapes.large)
                    .combinedClickable(
                        onLongClickLabel = stringResource(R.string.select),
                        onLongClick = onLongClick,
                        onClick = onClick,
                    )
                    .semantics { selected = isSelected }
                    .padding(start = 8.dp, top = 4.dp, bottom = 4.dp),
        ) {
            Box {
                Cover(
                    item.mediaMetadata.artworkUri?.toString(),
                    Modifier.size(48.dp),
                    corner = 10.dp,
                )
                if (isSelected) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier =
                            Modifier.size(48.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(colors.primary.copy(alpha = 0.8f)),
                    ) {
                        if (dragged > 1) {
                            Text(
                                "$dragged",
                                style = MaterialTheme.typography.titleMedium,
                                color = colors.onPrimary,
                            )
                        } else {
                            Icon(
                                painterResource(R.drawable.ic_check),
                                contentDescription = null,
                                tint = colors.onPrimary,
                            )
                        }
                    }
                }
            }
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
            IconButton(onClick = {}, modifier = handle) {
                Icon(
                    painterResource(R.drawable.ic_drag_handle),
                    stringResource(R.string.move),
                    tint = colors.onSurfaceVariant,
                )
            }
        }
    }
}
