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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.Player
import io.github.ladysharkyshark.obelus.PlaylistOrder
import io.github.ladysharkyshark.obelus.R
import io.github.ladysharkyshark.obelus.library.Playlist
import io.github.ladysharkyshark.obelus.library.PlaylistSummary
import io.github.ladysharkyshark.obelus.library.Song
import io.github.ladysharkyshark.obelus.library.nameOrder
import io.github.ladysharkyshark.obelus.obelus
import io.github.ladysharkyshark.obelus.playback.addToQueue
import io.github.ladysharkyshark.obelus.playback.play
import io.github.ladysharkyshark.obelus.playback.playNext
import io.github.ladysharkyshark.obelus.playback.shuffle
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/** The automatic playlists, and below them those made by hand. */
@Composable
fun PlaylistsScreen(player: Player?, open: (Screen) -> Unit) {
    val app = LocalContext.current.obelus
    val scope = rememberCoroutineScope()
    val dao = app.database.playlists()
    val summaries by remember { dao.recentFirst() }.collectAsStateWithLifecycle(null)
    val covers by rememberPlaylistCovers()
    val order by app.settings.playlistOrder.collectAsStateWithLifecycle(null)
    val favorites by
        remember { app.database.listening().favorites() }.collectAsStateWithLifecycle(null)
    val forgotten by rememberForgottenFavorites()
    var isNaming by rememberSaveable { mutableStateOf(false) }

    Column {
        PageHeader(stringResource(R.string.playlists))
        // Only exists once everything is there, or it would forget its scroll position.
        val recentFirst = summaries ?: return@Column
        val currentOrder = order ?: return@Column
        val playlists =
            remember(recentFirst, currentOrder) {
                when (currentOrder) {
                    PlaylistOrder.Recent -> recentFirst
                    PlaylistOrder.Name ->
                        recentFirst.sortedWith(compareBy(nameOrder()) { it.playlist.name })
                }
            }
        Box(Modifier.fillMaxSize()) {
            LazyColumn(
                // The last playlist can be scrolled out from under the button.
                contentPadding = PaddingValues(start = 12.dp, end = 12.dp, bottom = 96.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxSize(),
            ) {
                item {
                    AutomaticCard(
                        stringResource(R.string.favorites),
                        R.drawable.ic_favorite_filled,
                        MaterialTheme.colorScheme.secondaryContainer,
                        favorites,
                        player,
                    ) {
                        open(Screen.Favorites())
                    }
                }
                item {
                    AutomaticCard(
                        stringResource(R.string.forgotten_favorites),
                        R.drawable.ic_favorite,
                        MaterialTheme.colorScheme.surfaceContainerHigh,
                        forgotten,
                        player,
                    ) {
                        open(Screen.Favorites(onlyForgotten = true))
                    }
                }
                item {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(horizontal = 4.dp),
                    ) {
                        SectionTitle(stringResource(R.string.your_playlists), Modifier.weight(1f))
                        if (playlists.size > 1) OrderMenu(currentOrder)
                    }
                    if (playlists.isEmpty()) {
                        Text(
                            stringResource(R.string.no_playlists),
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 4.dp),
                        )
                    }
                }
                items(playlists, key = { it.playlist.id }) { entry ->
                    PlaylistRow(entry, covers[entry.playlist.id].orEmpty(), player) {
                        open(Screen.Playlist(entry.playlist.id))
                    }
                }
            }
            ExtendedFloatingActionButton(
                onClick = { isNaming = true },
                modifier = Modifier.align(Alignment.BottomEnd).padding(pagePadding),
            ) {
                Icon(painterResource(R.drawable.ic_playlist_add), contentDescription = null)
                Text(stringResource(R.string.new_playlist), Modifier.padding(start = 12.dp))
            }
        }
    }
    if (isNaming) {
        PlaylistNameDialog(R.string.new_playlist, R.string.create, "", { isNaming = false }) {
            scope.launch {
                open(Screen.Playlist(dao.create(it, emptyList(), System.currentTimeMillis())))
            }
        }
    }
}

@Composable
private fun OrderMenu(order: PlaylistOrder) {
    val app = LocalContext.current.obelus
    var isOpen by remember { mutableStateOf(false) }
    Box {
        TextButton(onClick = { isOpen = true }) { Text(stringResource(order.label)) }
        DropdownMenu(
            expanded = isOpen,
            onDismissRequest = { isOpen = false },
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        ) {
            for (entry in PlaylistOrder.entries) {
                MenuItem(entry.label, { isOpen = false }) {
                    app.scope.launch { app.settings.playlistOrder.set(entry) }
                }
            }
        }
    }
}

private val PlaylistOrder.label
    get() =
        when (this) {
            PlaylistOrder.Recent -> R.string.recent_first
            PlaylistOrder.Name -> R.string.by_name
        }

/** A playlist that fills itself. [songs] is null until they are loaded. */
@Composable
private fun AutomaticCard(
    title: String,
    icon: Int,
    color: Color,
    songs: List<Song>?,
    player: Player?,
    onClick: () -> Unit,
) {
    val canPlay = player != null && !songs.isNullOrEmpty()
    Surface(onClick = onClick, color = color, shape = MaterialTheme.shapes.extraLarge) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth().padding(12.dp),
        ) {
            Surface(
                color = MaterialTheme.colorScheme.primary,
                shape = MaterialTheme.shapes.large,
                modifier = Modifier.size(56.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(painterResource(icon), contentDescription = null)
                }
            }
            SongText(title, songs?.let { songCount(it.size) }.orEmpty(), Modifier.weight(1f))
            IconButton(onClick = { player?.shuffle(songs.orEmpty()) }, enabled = canPlay) {
                Icon(
                    painterResource(R.drawable.ic_shuffle),
                    stringResource(R.string.shuffle_named, title),
                )
            }
            FilledIconButton(onClick = { player?.play(songs.orEmpty()) }, enabled = canPlay) {
                Icon(
                    painterResource(R.drawable.ic_play_arrow_filled),
                    stringResource(R.string.play_named, title),
                )
            }
        }
    }
}

@Composable
private fun PlaylistRow(
    entry: PlaylistSummary,
    covers: List<String>,
    player: Player?,
    onClick: () -> Unit,
) {
    val app = LocalContext.current.obelus
    val scope = rememberCoroutineScope()
    var isMenuOpen by remember { mutableStateOf(false) }
    val playlist = entry.playlist

    fun withSongs(use: (List<Song>) -> Unit) {
        scope.launch {
            use(app.database.playlists().entries(playlist.id).first().mapNotNull { it.song })
        }
    }

    Row(
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
        modifier =
            Modifier.fillMaxWidth()
                .clip(MaterialTheme.shapes.large)
                .combinedClickable(onLongClick = { isMenuOpen = true }, onClick = onClick)
                .padding(start = 4.dp),
    ) {
        PlaylistCover(covers, Modifier.size(58.dp))
        SongText(
            playlist.name,
            // The time of an empty one would be "under 1 min".
            if (entry.songCount == 0) songCount(0)
            else "${songCount(entry.songCount)}, ${longTime(entry.durationMs)}",
            Modifier.weight(1f),
        )
        Box {
            IconButton(onClick = { isMenuOpen = true }) {
                Icon(
                    painterResource(R.drawable.ic_more_vert),
                    stringResource(R.string.more),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            PlaylistMenu(playlist, isMenuOpen, { isMenuOpen = false }) {
                val close = { isMenuOpen = false }
                MenuItem(R.string.play, close) { withSongs { player?.play(it) } }
                MenuItem(R.string.shuffle, close) { withSongs { player?.shuffle(it) } }
                MenuItem(R.string.play_next, close) { withSongs { player?.playNext(it) } }
                MenuItem(R.string.add_to_queue, close) { withSongs { player?.addToQueue(it) } }
            }
        }
    }
}

/** [items], and then renaming and deleting. [onDeleted] is for leaving its page. */
@Composable
fun PlaylistMenu(
    playlist: Playlist,
    isOpen: Boolean,
    close: () -> Unit,
    onDeleted: () -> Unit = {},
    items: @Composable () -> Unit,
) {
    val app = LocalContext.current.obelus
    val dao = app.database.playlists()
    var isRenaming by rememberSaveable { mutableStateOf(false) }
    var isDeleting by rememberSaveable { mutableStateOf(false) }
    DropdownMenu(
        expanded = isOpen,
        onDismissRequest = close,
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
    ) {
        items()
        MenuItem(R.string.rename, close) { isRenaming = true }
        MenuItem(R.string.delete, close) { isDeleting = true }
    }
    if (isRenaming) {
        val stopRenaming = { isRenaming = false }
        PlaylistNameDialog(R.string.rename_playlist, R.string.rename, playlist.name, stopRenaming) {
            app.scope.launch { dao.rename(playlist.id, it, System.currentTimeMillis()) }
        }
    }
    if (isDeleting) {
        DeletePlaylistDialog(playlist.name, { isDeleting = false }) {
            onDeleted()
            app.scope.launch { dao.delete(playlist.id) }
        }
    }
}

/** The first four covers in a square, or only the first if there are fewer. */
@Composable
fun PlaylistCover(covers: List<String>, modifier: Modifier = Modifier, corner: Dp = 12.dp) {
    if (covers.size < 4) {
        Cover(covers.firstOrNull(), modifier, corner)
        return
    }
    Column(modifier.clip(RoundedCornerShape(corner)), Arrangement.spacedBy(2.dp)) {
        for (row in covers.take(4).chunked(2)) {
            Row(Modifier.weight(1f), Arrangement.spacedBy(2.dp)) {
                for (cover in row) Cover(cover, Modifier.weight(1f), corner = 0.dp)
            }
        }
    }
}

/** The covers of every playlist, by its ID. */
@Composable
fun rememberPlaylistCovers(): State<Map<Long, List<String>>> {
    val app = LocalContext.current.obelus
    return remember {
            app.database.playlists().covers().map { covers ->
                covers.groupBy({ it.playlistId }, { it.artwork })
            }
        }
        .collectAsStateWithLifecycle(emptyMap())
}
