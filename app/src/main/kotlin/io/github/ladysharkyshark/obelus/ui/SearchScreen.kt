package io.github.ladysharkyshark.obelus.ui

import android.widget.Toast
import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.media3.common.Player
import io.github.ladysharkyshark.obelus.ObelusApp
import io.github.ladysharkyshark.obelus.R
import io.github.ladysharkyshark.obelus.SearchTap
import io.github.ladysharkyshark.obelus.library.Album
import io.github.ladysharkyshark.obelus.library.Artist
import io.github.ladysharkyshark.obelus.library.SearchIndex
import io.github.ladysharkyshark.obelus.library.Song
import io.github.ladysharkyshark.obelus.library.nameOrder
import io.github.ladysharkyshark.obelus.obelus
import io.github.ladysharkyshark.obelus.playback.addToQueue
import io.github.ladysharkyshark.obelus.playback.play
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** What was found, with songs ready to be shown. */
private class Found(val artists: List<Artist>, val albums: List<Album>, val songs: List<Song>)

@Composable
fun SearchScreen(
    initialQuery: String,
    player: Player?,
    open: (Screen) -> Unit,
    back: () -> Unit,
) {
    val app = LocalContext.current.obelus
    var query by rememberSaveable { mutableStateOf(initialQuery) }
    val index by
        produceState<SearchIndex?>(null) {
            combine(
                    app.artists.filterNotNull(),
                    app.albums.filterNotNull(),
                    app.database.library().searchable(),
                ) { artists, albums, songs ->
                    SearchIndex(artists, albums, songs, nameOrder())
                }
                .conflate()
                .flowOn(Dispatchers.Default)
                .collect { value = it }
        }
    // Keeps the last results until the next ones are there.
    val found by
        produceState<Found?>(null, query, index) {
            value = if (query.isBlank()) null else index?.let { app.find(it, query) }
        }

    Column(Modifier.imePadding()) {
        SearchField(query, R.string.search_hint, onChange = { query = it }, back)
        val results = found ?: return@Column
        if (results.run { artists.isEmpty() && albums.isEmpty() && songs.isEmpty() }) {
            EmptyPage(stringResource(R.string.nothing_found, query.trim()))
        } else {
            Results(query, results, player, open)
        }
    }
}

private suspend fun ObelusApp.find(index: SearchIndex, query: String): Found {
    val results = withContext(Dispatchers.Default) { index.search(query) }
    val songs = database.library().findSongs(results.songs).associateBy { it.path }
    return Found(results.artists, results.albums, results.songs.mapNotNull { songs[it] })
}

@Composable
fun SearchField(
    query: String,
    @StringRes hint: Int,
    onChange: (String) -> Unit,
    back: () -> Unit,
) {
    val focus = remember { FocusRequester() }
    val focusManager = LocalFocusManager.current
    // Not when there are results already, or when coming back from one. The keyboard would hide them.
    var isNew by rememberSaveable { mutableStateOf(query.isEmpty()) }
    LaunchedEffect(Unit) {
        if (isNew) focus.requestFocus()
        isNew = false
    }
    TextField(
        value = query,
        onValueChange = onChange,
        placeholder = { Text(stringResource(hint)) },
        leadingIcon = {
            IconButton(onClick = back) {
                Icon(painterResource(R.drawable.ic_arrow_back), stringResource(R.string.back))
            }
        },
        trailingIcon = {
            if (query.isNotEmpty()) {
                IconButton(
                    onClick = {
                        onChange("")
                        focus.requestFocus()
                    }
                ) {
                    Icon(painterResource(R.drawable.ic_close), stringResource(R.string.clear))
                }
            }
        },
        singleLine = true,
        keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { focusManager.clearFocus() }),
        shape = CircleShape,
        colors =
            TextFieldDefaults.colors(
                focusedIndicatorColor = Color.Transparent,
                unfocusedIndicatorColor = Color.Transparent,
            ),
        modifier =
            Modifier.fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = pagePadding, vertical = 8.dp)
                .focusRequester(focus),
    )
}

@Composable
private fun Results(query: String, found: Found, player: Player?, open: (Screen) -> Unit) {
    val app = LocalContext.current.obelus
    val scope = rememberCoroutineScope()
    val currentPath = rememberCurrentPath(player)
    val state = rememberLazyListState()
    // The list would otherwise follow its first entry to wherever that is in the new results.
    var shownQuery by rememberSaveable { mutableStateOf(query) }
    LaunchedEffect(found) {
        if (shownQuery != query) state.scrollToItem(0)
        shownQuery = query
    }

    LazyColumn(
        state = state,
        contentPadding = PaddingValues(start = 8.dp, end = 8.dp, bottom = pagePadding),
    ) {
        if (found.artists.isNotEmpty()) item { ResultTitle(R.string.album_artists) }
        items(found.artists, key = { "artist ${it.key}" }) { artist ->
            ResultRow(artist.albums.last(), artist.name, albumCount(artist.albums), corner = 24) {
                open(Screen.Artist(artist.key))
            }
        }
        if (found.albums.isNotEmpty()) item { ResultTitle(R.string.albums) }
        items(found.albums, key = { "album ${it.folder}" }) { album ->
            val details = listOf(album.artist, album.year).filter { it.isNotEmpty() }
            ResultRow(album, album.title, details.joinToString(" \u00b7 "), corner = 8) {
                open(Screen.Album(album.folder))
            }
        }
        if (found.songs.isNotEmpty()) item { ResultTitle(R.string.songs) }
        items(found.songs, key = { "song ${it.path}" }) { song ->
            SongRow(
                song = song,
                subtitle = "${song.artist} \u00b7 ${song.album}",
                trailing = trackLength(song.durationMs),
                player = player,
                onClick = {
                    scope.launch {
                        when (app.settings.searchTap.first()) {
                            SearchTap.PlaySong -> player?.play(listOf(song))
                            SearchTap.PlayAlbum -> {
                                val songs =
                                    app.database.library().songsOfAlbum(song.albumFolder).first()
                                player?.play(songs, songs.indexOfFirst { it.path == song.path })
                            }
                            SearchTap.AddToQueue -> {
                                player?.addToQueue(listOf(song))
                                Toast.makeText(app, R.string.added_to_queue, Toast.LENGTH_SHORT)
                                    .show()
                            }
                        }
                    }
                },
                open = open,
                isCurrent = song.path == currentPath,
            )
        }
    }
}

@Composable
private fun ResultTitle(title: Int) {
    SectionTitle(stringResource(title), Modifier.padding(horizontal = 8.dp))
}

@Composable
private fun ResultRow(
    album: Album,
    title: String,
    subtitle: String,
    corner: Int,
    onClick: () -> Unit,
) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
        modifier =
            Modifier.fillMaxWidth()
                .clip(MaterialTheme.shapes.large)
                .clickable(onClick = onClick)
                .padding(horizontal = 8.dp, vertical = 4.dp),
    ) {
        Cover(album.artwork, Modifier.size(48.dp), corner = corner.dp)
        SongText(title, subtitle, Modifier.weight(1f))
    }
}
