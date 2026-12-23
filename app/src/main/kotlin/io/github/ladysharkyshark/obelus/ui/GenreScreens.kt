package io.github.ladysharkyshark.obelus.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.offset
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.Player
import io.github.ladysharkyshark.obelus.R
import io.github.ladysharkyshark.obelus.core.genreFamilies
import io.github.ladysharkyshark.obelus.core.genreFamily
import io.github.ladysharkyshark.obelus.library.Album
import io.github.ladysharkyshark.obelus.library.Genre
import io.github.ladysharkyshark.obelus.library.GenreChoice
import io.github.ladysharkyshark.obelus.library.GenreFamily
import io.github.ladysharkyshark.obelus.library.GenreName
import io.github.ladysharkyshark.obelus.obelus
import io.github.ladysharkyshark.obelus.playback.play
import io.github.ladysharkyshark.obelus.playback.shuffle
import kotlinx.coroutines.launch

/** How many genres a family shows before its own page is opened. */
private const val SHOWN_GENRES = 4

@Composable
fun GenresScreen(open: (Screen) -> Unit) {
    val app = LocalContext.current.obelus
    val groups by app.genreGroups.collectAsStateWithLifecycle()
    val genres by app.genres.collectAsStateWithLifecycle()
    val inFamilies by app.settings.genreFamilies.collectAsStateWithLifecycle(null)

    Column {
        PageHeader(stringResource(R.string.genres))
        // Only exists once everything is there, or it would forget its scroll position.
        val currentGenres = genres ?: return@Column
        val (families, unsorted) = groups ?: return@Column
        val showFamilies = inFamilies ?: return@Column
        if (currentGenres.isEmpty()) {
            EmptyPage(stringResource(R.string.no_genres))
            return@Column
        }
        LazyColumn(
            verticalArrangement = Arrangement.spacedBy(8.dp),
            contentPadding = PaddingValues(start = pagePadding, end = pagePadding, bottom = pagePadding),
        ) {
            if (showFamilies) {
                if (unsorted.isNotEmpty()) item { UnsortedCard(unsorted, open) }
                items(families, key = { it.key }) { FamilyCard(it, open) }
            } else {
                items(currentGenres, key = { it.key }) { genre ->
                    GenreCard(genre.name, genre.albums, { open(Screen.Genre(genre.key)) })
                }
            }
        }
    }
}

@Composable
private fun UnsortedCard(genres: List<Genre>, open: (Screen) -> Unit) {
    Card(
        shape = MaterialTheme.shapes.extraLarge,
        colors = CardDefaults.cardColors(MaterialTheme.colorScheme.surfaceContainer),
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
        ) {
            Icon(painterResource(R.drawable.ic_sell), contentDescription = null)
            SongText(
                pluralStringResource(R.plurals.unsorted_genres, genres.size, genres.size),
                genres.take(3).joinToString { it.name },
                Modifier.weight(1f),
            )
            FilledTonalButton(onClick = { open(Screen.UnsortedGenres) }) {
                Text(stringResource(R.string.sort_genres))
            }
        }
    }
}

@Composable
private fun FamilyCard(family: GenreFamily, open: (Screen) -> Unit) {
    val openFamily = { open(Screen.GenreFamily(family.key)) }
    GenreCard(family.name, family.albums, openFamily) {
        // A single genre with the same name would only repeat the title.
        if (family.genres.size > 1 || family.genres.single().key != family.key) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 8.dp),
            ) {
                GenreChips(family.genres.take(SHOWN_GENRES), open)
                val more = family.genres.size - SHOWN_GENRES
                if (more > 0) SuggestionChip(openFamily, { Text("+$more") })
            }
        }
    }
}

@Composable
private fun GenreChips(genres: List<Genre>, open: (Screen) -> Unit) {
    for (genre in genres) {
        SuggestionChip(
            onClick = { open(Screen.Genre(genre.key)) },
            label = { Text("${genre.name} ${genre.albums.size}") },
        )
    }
}

/**
 * Leads to the pages of these genres. In one line that can be swiped, as there may be dozens. It goes
 * through the [margin] that the page has on both sides, up to the edges of the screen.
 */
@Composable
fun GenreLinks(
    genres: List<GenreName>,
    open: (Screen) -> Unit,
    modifier: Modifier = Modifier,
    margin: Dp = pagePadding,
) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier =
            modifier
                .layout { measurable, constraints ->
                    val margins = 2 * margin.roundToPx()
                    val row = measurable.measure(constraints.offset(horizontal = margins))
                    layout(row.width - margins, row.height) { row.place(-margins / 2, 0) }
                }
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = margin),
    ) {
        for (genre in genres) {
            SuggestionChip({ open(Screen.Genre(genre.key)) }, { Text(genre.name) })
        }
    }
}

@Composable
private fun GenreCard(
    name: String,
    albums: List<Album>,
    onClick: () -> Unit,
    content: @Composable ColumnScope.() -> Unit = {},
) {
    Card(
        onClick = onClick,
        shape = MaterialTheme.shapes.extraLarge,
        colors = CardDefaults.cardColors(MaterialTheme.colorScheme.surfaceContainerHigh),
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
        ) {
            Column(Modifier.weight(1f)) {
                Text(name, style = MaterialTheme.typography.titleMedium)
                Text(
                    albumCount(albums.size),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            for (album in albums.take(3)) Cover(album.artwork, Modifier.size(48.dp))
        }
        content()
    }
}

@Composable
fun GenreScreen(key: String, player: Player?, open: (Screen) -> Unit, back: () -> Unit) {
    val genres by LocalContext.current.obelus.genres.collectAsStateWithLifecycle()
    val genre = genres?.find { it.key == key }
    Column {
        BackHeader(back) { if (genre != null) GenreMenu(genre) }
        if (genre != null) AlbumsOfGenres(genre.name, listOf(genre), genre.albums, player, open)
    }
}

@Composable
fun GenreFamilyScreen(key: String, player: Player?, open: (Screen) -> Unit, back: () -> Unit) {
    val groups by LocalContext.current.obelus.genreGroups.collectAsStateWithLifecycle()
    Column {
        BackHeader(back)
        val family = groups?.families?.find { it.key == key } ?: return@Column
        AlbumsOfGenres(family.name, family.genres, family.albums, player, open) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.padding(top = 8.dp),
            ) {
                GenreChips(family.genres, open)
            }
        }
    }
}

@Composable
private fun AlbumsOfGenres(
    title: String,
    genres: List<Genre>,
    albums: List<Album>,
    player: Player?,
    open: (Screen) -> Unit,
    content: @Composable () -> Unit = {},
) {
    val app = LocalContext.current.obelus
    val scope = rememberCoroutineScope()
    LazyVerticalGrid(
        columns = GridCells.Adaptive(108.dp),
        contentPadding = PaddingValues(start = pagePadding, end = pagePadding, bottom = pagePadding),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        fullWidth {
            // Plays only the songs of these genres, which can be fewer than are on the albums.
            CollectionHeader(title, albums) { shuffled ->
                scope.launch {
                    val dao = app.database.library()
                    val found = dao.songsOfGenres(genres.map { it.key }).groupBy { it.albumFolder }
                    val songs = albums.flatMap { found[it.folder].orEmpty() }
                    if (shuffled) player?.shuffle(songs) else player?.play(songs)
                }
            }
        }
        fullWidth(content)
        fullWidth { SectionTitle(stringResource(R.string.albums)) }
        items(albums, key = { it.folder }) { album ->
            AlbumTile(album, album.artist) { open(Screen.Album(album.folder)) }
        }
    }
}

@Composable
private fun GenreMenu(genre: Genre) {
    var isOpen by remember { mutableStateOf(false) }
    var isChoosing by rememberSaveable { mutableStateOf(false) }
    if (isChoosing) FamilySheet(genre) { isChoosing = false }
    Box {
        IconButton(onClick = { isOpen = true }) {
            Icon(painterResource(R.drawable.ic_more_vert), stringResource(R.string.more))
        }
        DropdownMenu(
            expanded = isOpen,
            onDismissRequest = { isOpen = false },
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        ) {
            MenuItem(R.string.choose_genre_family, { isOpen = false }) { isChoosing = true }
        }
    }
}

/** The genres that belong to no family yet. */
@Composable
fun UnsortedGenresScreen(open: (Screen) -> Unit, back: () -> Unit) {
    val groups by LocalContext.current.obelus.genreGroups.collectAsStateWithLifecycle()
    var chosenKey by rememberSaveable { mutableStateOf<String?>(null) }
    Column {
        BackHeader(back, stringResource(R.string.unsorted_genres_title))
        val unsorted = groups?.unsorted ?: return@Column
        unsorted.find { it.key == chosenKey }?.let { FamilySheet(it) { chosenKey = null } }
        if (unsorted.isEmpty()) {
            EmptyPage(stringResource(R.string.all_genres_sorted))
            return@Column
        }
        LazyColumn(contentPadding = PaddingValues(bottom = pagePadding)) {
            items(unsorted, key = { it.key }) { genre ->
                ListItem(
                    headlineContent = { Text(genre.name) },
                    supportingContent = { Text(albumCount(genre.albums.size)) },
                    trailingContent = {
                        TextButton(onClick = { chosenKey = genre.key }) {
                            Text(stringResource(R.string.choose_genre_family))
                        }
                    },
                    modifier = Modifier.clickable { open(Screen.Genre(genre.key)) },
                )
            }
        }
    }
}

/** Asks which family [genre] belongs to. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun FamilySheet(genre: Genre, close: () -> Unit) {
    val app = LocalContext.current.obelus
    val dao = app.database.genres()
    val choices by remember { dao.choices() }.collectAsStateWithLifecycle(null)
    val known = remember(genre.name) { genreFamily(genre.name) }
    val families = remember { genreFamilies() }
    ModalBottomSheet(onDismissRequest = close) {
        Text(
            stringResource(R.string.family_of_genre, genre.name),
            style = MaterialTheme.typography.titleLarge,
            modifier = Modifier.padding(start = 24.dp, end = 24.dp, bottom = 8.dp),
        )
        val chosen = choices?.find { it.genreKey == genre.key }?.familyKey
        val current = chosen ?: known?.key
        LazyColumn {
            if (chosen != null && known != null) {
                item {
                    FamilyRow(stringResource(R.string.usual_genre_family, known.name), false) {
                        close()
                        app.scope.launch { dao.forgetChoice(genre.key) }
                    }
                }
            }
            items(families, key = { it.key }) { family ->
                FamilyRow(family.name, family.key == current) {
                    close()
                    app.scope.launch { dao.choose(GenreChoice(genre.key, family.key)) }
                }
            }
            if (families.none { it.key == genre.key }) {
                item {
                    FamilyRow(stringResource(R.string.own_genre_family), genre.key == current) {
                        close()
                        app.scope.launch { dao.choose(GenreChoice(genre.key, genre.key)) }
                    }
                }
            }
        }
    }
}

@Composable
private fun FamilyRow(name: String, isCurrent: Boolean, onClick: () -> Unit) {
    ListItem(
        headlineContent = { Text(name) },
        trailingContent = {
            if (isCurrent) Icon(painterResource(R.drawable.ic_check), contentDescription = null)
        },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        modifier = Modifier.selectable(isCurrent, onClick = onClick),
    )
}
