package io.github.ladysharkyshark.obelus.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.ladysharkyshark.obelus.LibraryOrder
import io.github.ladysharkyshark.obelus.R
import io.github.ladysharkyshark.obelus.library.Album
import io.github.ladysharkyshark.obelus.library.ScanState
import io.github.ladysharkyshark.obelus.library.Section
import io.github.ladysharkyshark.obelus.library.sections
import io.github.ladysharkyshark.obelus.obelus
import kotlinx.coroutines.launch

/** The start page: every album cover, below its album artist. */
@Composable
fun LibraryScreen(open: (Screen) -> Unit) {
    val app = LocalContext.current.obelus
    val albums by app.albums.collectAsStateWithLifecycle()
    val artists by app.artists.collectAsStateWithLifecycle()
    val order by app.settings.libraryOrder.collectAsStateWithLifecycle(null)
    val scan by app.scanner.state.collectAsStateWithLifecycle()

    val backupsFail by app.autoBackup.needsAttention.collectAsStateWithLifecycle(false)

    Column {
        PageHeader(stringResource(R.string.library)) {
            IconButton(onClick = { open(Screen.Search) }) {
                Icon(painterResource(R.drawable.ic_search), stringResource(R.string.search))
            }
            IconButton(onClick = { open(Screen.Settings) }) {
                BadgedBox({ if (backupsFail) BackupBadge() }) {
                    Icon(painterResource(R.drawable.ic_settings), stringResource(R.string.settings))
                }
            }
        }
        ScanStatus(scan)

        val currentAlbums = albums
        val currentArtists = artists
        val currentOrder = order
        if (currentAlbums == null || currentArtists == null || currentOrder == null) return@Column
        if (currentAlbums.isEmpty()) {
            if (scan == ScanState.Idle) EmptyLibrary(open)
            return@Column
        }
        OrderMenu(currentOrder)
        val sections =
            remember(albums, artists, order) {
                sections(currentAlbums, currentArtists, currentOrder)
            }
        AlbumWall(sections, open)
    }
}

@Composable
private fun ScanStatus(state: ScanState) {
    val text =
        when (state) {
            ScanState.Idle -> return
            is ScanState.Failed -> stringResource(R.string.scan_failed, state.reason)
            is ScanState.Running ->
                // Opening the app lists the files again, which is not worth a mention.
                if (state.total == 0) return
                else stringResource(R.string.scan_progress, state.done, state.total)
        }
    Column(
        verticalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.fillMaxWidth().padding(horizontal = pagePadding, vertical = 8.dp),
    ) {
        Text(text, style = MaterialTheme.typography.bodyMedium)
        if (state is ScanState.Running) {
            LinearProgressIndicator(
                progress = { state.done.toFloat() / state.total },
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

/** Nobody would notice otherwise, because backups are made in the background. */
@Composable
private fun BackupBadge() {
    val description = stringResource(R.string.auto_backup_attention)
    Badge(Modifier.semantics { contentDescription = description })
}

@Composable
private fun EmptyLibrary(open: (Screen) -> Unit) {
    val app = LocalContext.current.obelus
    val folder by app.settings.libraryFolder.collectAsStateWithLifecycle(null)
    Column(
        verticalArrangement = Arrangement.spacedBy(16.dp),
        modifier = Modifier.padding(32.dp),
    ) {
        Text(
            stringResource(R.string.library_empty),
            style = MaterialTheme.typography.headlineSmall,
        )
        Text(stringResource(R.string.library_empty_reason, folder.orEmpty()))
        FilledTonalButton(onClick = { open(Screen.ScanReport) }) {
            Text(stringResource(R.string.scan_report))
        }
        FilledTonalButton(onClick = rememberFolderChooser()) {
            Text(stringResource(R.string.choose_other_folder))
        }
    }
}

@Composable
private fun OrderMenu(order: LibraryOrder) {
    val app = LocalContext.current.obelus
    var isOpen by remember { mutableStateOf(false) }
    Box(Modifier.padding(horizontal = pagePadding)) {
        FilledTonalButton(onClick = { isOpen = true }) {
            Text(stringResource(order.label))
            Icon(painterResource(R.drawable.ic_keyboard_arrow_down), contentDescription = null)
        }
        DropdownMenu(
            expanded = isOpen,
            onDismissRequest = { isOpen = false },
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        ) {
            for (entry in LibraryOrder.entries) {
                MenuItem(entry.label, { isOpen = false }) {
                    app.scope.launch { app.settings.libraryOrder.set(entry) }
                }
            }
        }
    }
}

private val LibraryOrder.label
    get() =
        when (this) {
            LibraryOrder.Artist -> R.string.by_artist
            LibraryOrder.Year -> R.string.by_year
            LibraryOrder.Added -> R.string.by_added
        }

@Composable
private fun AlbumWall(sections: List<Section>, open: (Screen) -> Unit) {
    val state = rememberLazyGridState()
    // The grid holds on to its first item. During a scan, that would scroll the start of the page
    // out of sight whenever an earlier artist is found.
    remember(sections) {
        Snapshot.withoutReadObservation {
            // Not "canScrollBackward", which is also false when coming back, before the first frame.
            if (state.firstVisibleItemIndex == 0 && state.firstVisibleItemScrollOffset == 0) {
                state.requestScrollToItem(0)
            }
        }
    }
    Row(Modifier.fillMaxSize()) {
        LazyVerticalGrid(
            columns = GridCells.Adaptive(108.dp),
            state = state,
            contentPadding = PaddingValues(start = pagePadding, bottom = pagePadding),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.weight(1f),
        ) {
            for (section in sections) {
                item(
                    key = "section ${section.key}",
                    span = { GridItemSpan(maxLineSpan) },
                    contentType = "section",
                ) {
                    WallHeader(section, open)
                }
                // Joint albums are in several sections.
                items(section.albums, key = { "${section.key} ${it.folder}" }, contentType = { "album" }) { album ->
                    Cover(
                        album.artwork,
                        Modifier.clip(RoundedCornerShape(12.dp)).clickable {
                            open(Screen.Album(album.folder))
                        },
                        title = album.title,
                    )
                }
            }
        }
        IndexBar(sections, state)
    }
}

@Composable
private fun WallHeader(section: Section, open: (Screen) -> Unit) {
    val artistKey = section.artistKey
    Row(
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
        modifier =
            Modifier.fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .clickable(enabled = artistKey != null) { open(Screen.Artist(artistKey!!)) }
                .padding(top = 12.dp, bottom = 4.dp),
    ) {
        Text(
            section.title.ifEmpty { stringResource(R.string.unknown_year) },
            style = MaterialTheme.typography.titleMedium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Text(
            albumCount(section.albums.size),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** The letters along the edge. Touching or dragging along them jumps to their section. */
@Composable
private fun IndexBar(sections: List<Section>, state: LazyGridState) {
    val scope = rememberCoroutineScope()
    // The first grid item of each label, and the label of each item.
    val positions =
        remember(sections) {
            var position = 0
            val result = LinkedHashMap<String, Int>()
            for (section in sections) {
                result.putIfAbsent(section.label, position)
                position += 1 + section.albums.size
            }
            result.toList()
        }
    val current by
        remember(positions) {
            derivedStateOf {
                positions.lastOrNull { it.second <= state.firstVisibleItemIndex }?.first
            }
        }

    BoxWithConstraints(
        contentAlignment = Alignment.Center,
        // Screen readers have the headings instead.
        modifier = Modifier.fillMaxHeight().width(32.dp).clearAndSetSemantics {},
    ) {
        val fitting = (maxHeight / 16.dp).toInt().coerceAtLeast(1)
        val step = (positions.size + fitting - 1) / fitting
        val shown = positions.filterIndexed { index, _ -> index % step.coerceAtLeast(1) == 0 }
        val jump by rememberUpdatedState { y: Float, height: Int ->
            // Aim by place among all labels, so that ones without room can be reached too.
            val index = (y / height * positions.size).toInt().coerceIn(positions.indices)
            scope.launch { state.scrollToItem(positions[index].second) }
            Unit
        }
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier =
                Modifier.fillMaxWidth()
                    .pointerInput(Unit) { detectTapGestures { jump(it.y, size.height) } }
                    .pointerInput(Unit) {
                        detectVerticalDragGestures { change, _ ->
                            jump(change.position.y, size.height)
                        }
                    },
        ) {
            for ((label, _) in shown) {
                val isCurrent = label == current
                Text(
                    label,
                    style = MaterialTheme.typography.labelSmall,
                    color =
                        if (isCurrent) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                )
            }
        }
    }
}
