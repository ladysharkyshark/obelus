package io.github.ladysharkyshark.obelus.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.ScrollableState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.ladysharkyshark.obelus.R
import io.github.ladysharkyshark.obelus.library.Song
import io.github.ladysharkyshark.obelus.obelus
import kotlinx.coroutines.launch
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.ReorderableLazyListState
import sh.calvin.reorderable.rememberReorderableLazyListState
import sh.calvin.reorderable.rememberScroller

/**
 * Songs or playlists that can be selected, and dragged one by one or as a selection. The drag handles keep their
 * callbacks from when they were first shown, so those must only refer to this object, which always
 * has the latest state.
 */
@Stable
class MovableList<T>(
    private val key: (T) -> String,
    private val canSelect: (T) -> Boolean,
) {
    /** Where the songs come from, to notice when that changes. */
    private var source: List<T>? = null
    internal var save: (before: List<T>, after: List<T>) -> Unit = { _, _ -> }
    internal var withNewKeys: (List<T>) -> List<T> = { it }

    var items by mutableStateOf(emptyList<T>())
        private set

    /** Follows the finger at once, while [items] waits for the drop. */
    private var shown by mutableStateOf(emptyList<T>())
    private var draggedKey by mutableStateOf<String?>(null)
    private var selectedKeys by mutableStateOf(emptySet<String>())

    val isDragging
        get() = draggedKey != null

    /** Without those that have disappeared since. */
    val selected
        get() = items.filter(::isSelected)

    /** While one of the selection is dragged, it stands for all of them. */
    val rows
        get() =
            if (draggedKey in selectedKeys) {
                shown.filter { key(it) == draggedKey || !isSelected(it) }
            } else {
                shown
            }

    fun isSelected(entry: T) = key(entry) in selectedKeys && canSelect(entry)

    fun toggle(entry: T) {
        selectedKeys = if (isSelected(entry)) selectedKeys - key(entry) else selectedKeys + key(entry)
    }

    fun selectAll() {
        selectedKeys = items.map(key).toSet()
    }

    fun selectBetween() {
        val first = items.indexOf(selected.first())
        val last = items.indexOf(selected.last())
        selectedKeys = items.subList(first, last + 1).map(key).toSet()
    }

    fun stopSelecting() {
        selectedKeys = emptySet()
    }

    /** [order] can also have fewer songs than before. */
    fun change(order: List<T>) {
        val before = items
        val changed = withNewKeys(order)
        selectedKeys = changed.indices.filter { isSelected(order[it]) }.map { key(changed[it]) }.toSet()
        items = changed
        shown = changed
        save(before, changed)
    }

    internal fun update(songs: List<T>) {
        if (songs === source) return
        source = songs
        if (songs != items) {
            items = songs
            shown = songs
        }
    }

    internal fun drag(entry: T) {
        draggedKey = key(entry)
    }

    internal fun moveOver(from: Any, to: Any) {
        val fromIndex = shown.indexOfFirst { key(it) == from }
        val toIndex = shown.indexOfFirst { key(it) == to }
        if (fromIndex >= 0 && toIndex >= 0) {
            shown = shown.toMutableList().apply { add(toIndex, removeAt(fromIndex)) }
        }
    }

    internal fun drop() {
        val dragged = shown.find { key(it) == draggedKey }
        draggedKey = null
        if (dragged != null && shown != items) {
            // The rest of the selection comes along if the song is part of it.
            val moving = if (isSelected(dragged)) selected.toSet() else setOf(dragged)
            change(moveTogether(items, shown, moving, dragged))
        }
    }
}

/**
 * [save] gets every change that is made by hand. [withNewKeys] is for keys that depend on the order.
 * What is in the list without [canSelect] keeps its place among the others.
 * Android's back button stops selecting.
 */
@Composable
fun <T> rememberMovableList(
    songs: List<T>,
    key: (T) -> String,
    withNewKeys: (List<T>) -> List<T> = { it },
    canSelect: (T) -> Boolean = { true },
    save: (before: List<T>, after: List<T>) -> Unit,
): MovableList<T> {
    val list = remember { MovableList(key, canSelect) }
    list.save = save
    list.withNewKeys = withNewKeys
    list.update(songs)
    BackHandler(enabled = list.selected.isNotEmpty(), onBack = list::stopSelecting)
    return list
}

@Composable
fun rememberReorderState(
    list: MovableList<*>,
    state: LazyListState,
    scrollThresholdPadding: PaddingValues = PaddingValues(),
    scrollableState: ScrollableState = state,
) =
    rememberReorderableLazyListState(
        state,
        scrollThresholdPadding,
        scroller =
            // As fast as the default one.
            rememberScroller(scrollableState, { state.layoutInfo.viewportSize.height * 0.05f }),
    ) { from, to ->
        list.moveOver(from.key, to.key)
    }

/**
 * The songs of [list], or only some of its [rows]. [row] gets how many songs move with it, or 0 if it isn't being dragged, and
 * what makes something a handle for dragging it.
 */
fun <T> LazyListScope.movableItems(
    list: MovableList<T>,
    key: (T) -> String,
    reorderState: ReorderableLazyListState,
    onDragging: (Boolean) -> Unit = {},
    rows: List<T> = list.rows,
    row: @Composable (entry: T, dragged: Int, handle: Modifier) -> Unit,
) {
    items(rows, key = key) { entry ->
        ReorderableItem(reorderState, key = key(entry)) { isDragging ->
            val dragged =
                if (!isDragging) 0 else if (list.isSelected(entry)) list.selected.size else 1
            val handle =
                Modifier.draggableHandle(
                    onDragStarted = {
                        list.drag(entry)
                        onDragging(true)
                    },
                    onDragStopped = {
                        onDragging(false)
                        list.drop()
                    },
                )
            row(entry, dragged, handle)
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

/** Takes the place of the title while songs are selected. */
@Composable
fun SelectionHeader(list: MovableList<*>, modifier: Modifier = Modifier) {
    val count = list.selected.size
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier.padding(start = 8.dp, end = 12.dp, bottom = 8.dp),
    ) {
        IconButton(onClick = list::stopSelecting) {
            Icon(painterResource(R.drawable.ic_close), stringResource(R.string.stop_selecting))
        }
        Text(
            pluralStringResource(R.plurals.selected, count, count),
            style = MaterialTheme.typography.titleLarge,
            modifier = Modifier.weight(1f).padding(vertical = 12.dp),
        )
        IconButton(onClick = list::selectBetween, enabled = count > 1) {
            Icon(
                painterResource(R.drawable.ic_select_between),
                stringResource(R.string.select_between),
            )
        }
        IconButton(onClick = list::selectAll) {
            Icon(painterResource(R.drawable.ic_select_all), stringResource(R.string.select_all))
        }
    }
}

/** What can be done with the selected songs, below the list. */
@Composable
fun SelectionActions(actions: @Composable RowScope.() -> Unit) {
    Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), content = actions)
    }
}

@Composable
fun RowScope.SelectionAction(icon: Int, label: Int, onClick: () -> Unit) {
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
        Text(
            stringResource(label),
            style = MaterialTheme.typography.labelMedium,
            textAlign = TextAlign.Center,
        )
    }
}

/**
 * Adds the selected [songs] to the favorites, or removes them if any of them is one already. They
 * are loaded again when [selection] changes.
 */
@Composable
fun RowScope.FavoriteAction(
    selection: List<*>,
    songs: suspend () -> List<Song>,
    onDone: () -> Unit,
) {
    val app = LocalContext.current.obelus
    val keys by produceState(emptyList<String>(), selection) { value = songs().map { it.key } }
    val favorites by
        remember { app.database.listening().favoriteKeys() }
            .collectAsStateWithLifecycle(emptyList())
    val remove = favorites.toSet().let { all -> keys.any { it in all } }
    SelectionAction(
        if (remove) R.drawable.ic_favorite_filled else R.drawable.ic_favorite,
        if (remove) R.string.remove_favorite else R.string.add_favorite,
    ) {
        onDone()
        app.scope.launch { for (song in songs()) app.setFavorite(song, !remove) }
    }
}

/**
 * A song or playlist in a [MovableList]. [dragged] and [handle] come from [movableItems]. Without a
 * [handle], it can only be selected.
 */
@Composable
fun MovableRow(
    title: String,
    subtitle: String?,
    covers: List<String>,
    isSelected: Boolean,
    dragged: Int,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    handle: Modifier?,
    isCurrent: Boolean = false,
    isFaded: Boolean = false,
    trailing: @Composable () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        color =
            if (isSelected) colors.secondaryContainer
            else if (dragged > 0 || isCurrent) colors.surfaceContainerHighest
            else colors.surfaceContainer,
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
                PlaylistCover(covers, Modifier.size(48.dp), corner = 10.dp)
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
            SongText(title, subtitle, Modifier.weight(1f).alpha(if (isFaded) 0.6f else 1f))
            trailing()
            if (handle != null) {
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
}
