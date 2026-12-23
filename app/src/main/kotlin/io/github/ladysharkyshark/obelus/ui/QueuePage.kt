package io.github.ladysharkyshark.obelus.ui

import androidx.compose.foundation.MutatePriority
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.ScrollScope
import androidx.compose.foundation.gestures.ScrollableState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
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
import io.github.ladysharkyshark.obelus.playback.replaceSongs
import kotlinx.coroutines.launch

private val CURRENT_SONG_HEIGHT = 80.dp

/** A song in the queue. The same song can be in it several times, so [key] counts them. */
private data class Queued(val item: MediaItem, val isCurrent: Boolean, val key: String = "")

private fun List<Queued>.withKeys(): List<Queued> {
    val seen = HashMap<String, Int>()
    return map { it.copy(key = "${seen.merge(it.item.mediaId, 1, Int::plus)} ${it.item.mediaId}") }
}

/** Keeps songs that are dragged to the top from scrolling to those before the [current] one. */
private class UpcomingScroll(private val list: LazyListState, private val current: () -> Int) :
    ScrollableState by list {
    override val canScrollBackward
        get() = list.firstVisibleItemIndex > current() || (isAtCurrent && offset > 0)

    private val isAtCurrent
        get() = list.firstVisibleItemIndex == current()

    private val offset
        get() = list.firstVisibleItemScrollOffset

    override suspend fun scroll(
        scrollPriority: MutatePriority,
        block: suspend ScrollScope.() -> Unit,
    ) =
        list.scroll(scrollPriority) {
            val unlimited = this
            val limited =
                object : ScrollScope {
                    override fun scrollBy(pixels: Float) =
                        unlimited.scrollBy(
                            if (isAtCurrent) pixels.coerceAtLeast(-offset.toFloat()) else pixels
                        )
                }
            limited.block()
        }
}

/**
 * The whole queue, opened at the current song, with the songs before it above. In the list, songs up
 * to the current one have the same index as in the queue, except while a selection is dragged.
 *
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
            List(playlist.mediaItemCount) { Queued(playlist.getMediaItemAt(it), it == current) }
                .withKeys()
        }
    val list =
        rememberMovableList(
            songs,
            key = Queued::key,
            withNewKeys = { it.withKeys() },
            canSelect = { !it.isCurrent },
        ) { before, after ->
            val from = before.indexOfFirst { it.isCurrent }
            val to = after.indexOfFirst { it.isCurrent }
            val (old, new) = before.map { it.item } to after.map { it.item }
            player?.replaceSongs(from + 1, old.drop(from + 1), new.drop(to + 1))
            player?.replaceSongs(0, old.take(from), new.take(to))
        }
    // While a selection is dragged, some of the songs are missing here.
    val rows = list.rows
    val currentRow = rows.indexOfFirst { it.isCurrent }
    val upcoming = list.items.drop(list.items.indexOfFirst { it.isCurrent } + 1)
    val selected = list.selected
    // Not saved, so that the page always opens at the current song. The queue can arrive later.
    val listState =
        remember(player, playlist.mediaItemCount == 0) { LazyListState(current.coerceAtLeast(0)) }
    val upcomingScroll =
        remember(listState) {
            UpcomingScroll(listState) { list.rows.indexOfFirst { it.isCurrent } }
        }
    val reorderState =
        rememberReorderState(
            list,
            listState,
            // The current song stays at the top, and the others scroll behind it.
            scrollThresholdPadding = PaddingValues(top = CURRENT_SONG_HEIGHT),
            scrollableState = upcomingScroll,
        )
    val scope = rememberCoroutineScope()
    var addingToPlaylist by remember { mutableStateOf<List<Queued>?>(null) }

    fun play(entry: Queued) {
        val index = list.items.indexOf(entry)
        player?.seekToDefaultPosition(index)
        player?.play()
        // From there on, the list follows the current song.
        scope.launch { listState.animateScrollToItem(index) }
    }

    fun onClick(entry: Queued) {
        if (selected.isEmpty()) play(entry) else list.toggle(entry)
    }

    suspend fun songsOf(entries: List<Queued>): List<Song> {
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
        LazyColumn(
            state = listState,
            // Otherwise the finger that drags a song can also scroll.
            userScrollEnabled = !list.isDragging,
            contentPadding = PaddingValues(start = 12.dp, end = 12.dp, bottom = 16.dp),
            modifier = Modifier.weight(1f),
        ) {
            if (currentRow >= 0) {
                items(rows.take(currentRow), key = Queued::key) { entry ->
                    val isSelected = list.isSelected(entry)
                    // Fainter than what comes next.
                    Box(Modifier.alpha(if (isSelected) 1f else 0.6f)) {
                        QueueRow(entry, isSelected, 0, { onClick(entry) }, { list.toggle(entry) }, null)
                    }
                }
                stickyHeader(key = "current") { CurrentSong(rows[currentRow].item) }
            }
            item(key = "next") {
                SectionTitle(
                    stringResource(
                        if (upcoming.isEmpty()) R.string.queue_ends else R.string.playing_next
                    ),
                    Modifier.padding(horizontal = 8.dp),
                )
            }
            movableItems(
                list,
                Queued::key,
                reorderState,
                onDragging,
                rows.drop(currentRow + 1),
            ) { entry, dragged, handle ->
                QueueRow(
                    entry,
                    list.isSelected(entry),
                    dragged,
                    onClick = { onClick(entry) },
                    onLongClick = { list.toggle(entry) },
                    handle,
                )
            }
        }
        if (selected.isNotEmpty()) {
            val others = list.items - selected.toSet()
            SelectionActions {
                SelectionAction(R.drawable.ic_playlist_play, R.string.play_next) {
                    val next = others.indexOfFirst { it.isCurrent } + 1
                    list.change(others.take(next) + selected + others.drop(next))
                    list.stopSelecting()
                }
                SelectionAction(R.drawable.ic_vertical_align_bottom, R.string.move_to_end) {
                    list.change(others + selected)
                    list.stopSelecting()
                }
                SelectionAction(R.drawable.ic_playlist_add, R.string.playlist) {
                    addingToPlaylist = selected
                }
                FavoriteAction(selected, { songsOf(selected) }, onDone = list::stopSelecting)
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
private fun QueueHeader(upcoming: List<Queued>, player: Player?) {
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

/** Without a [handle], its place stays empty. */
@Composable
private fun QueueRow(
    entry: Queued,
    isSelected: Boolean,
    dragged: Int,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    handle: Modifier?,
) {
    val song = entry.item.mediaMetadata
    MovableRow(
        title = song.title?.toString().orEmpty(),
        subtitle = song.artist?.toString(),
        covers = listOfNotNull(song.artworkUri?.toString()),
        isSelected = isSelected,
        dragged = dragged,
        onClick = onClick,
        onLongClick = onLongClick,
        handle = handle,
    ) {
        Text(
            trackLength(song.durationMs ?: 0),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(end = if (handle == null) 60.dp else 0.dp),
        )
    }
}

@Composable
private fun CurrentSong(item: MediaItem) {
    Surface(
        color = MaterialTheme.colorScheme.secondaryContainer,
        shape = MaterialTheme.shapes.extraLarge,
        // Hides the songs that scroll behind its corners.
        modifier = Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainer),
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.heightIn(min = CURRENT_SONG_HEIGHT).padding(10.dp),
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
