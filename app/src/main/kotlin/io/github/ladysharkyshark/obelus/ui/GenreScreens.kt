package io.github.ladysharkyshark.obelus.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.Player
import io.github.ladysharkyshark.obelus.R
import io.github.ladysharkyshark.obelus.library.Genre
import io.github.ladysharkyshark.obelus.obelus
import io.github.ladysharkyshark.obelus.playback.play
import io.github.ladysharkyshark.obelus.playback.shuffle
import kotlinx.coroutines.launch

@Composable
fun GenresScreen(open: (Screen) -> Unit) {
    val app = LocalContext.current.obelus
    val genres by app.genres.collectAsStateWithLifecycle()

    Column {
        PageHeader(stringResource(R.string.genres))
        val currentGenres = genres ?: return@Column
        if (currentGenres.isEmpty()) {
            EmptyPage(stringResource(R.string.no_genres))
            return@Column
        }
        LazyColumn(
            verticalArrangement = Arrangement.spacedBy(8.dp),
            contentPadding = PaddingValues(start = pagePadding, end = pagePadding, bottom = pagePadding),
        ) {
            items(currentGenres, key = { it.key }) { genre ->
                GenreCard(genre) { open(Screen.Genre(genre.key)) }
            }
        }
    }
}

@Composable
private fun GenreCard(genre: Genre, onClick: () -> Unit) {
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
                Text(genre.name, style = MaterialTheme.typography.titleMedium)
                Text(
                    albumCount(genre.albums.size),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            for (album in genre.albums.take(3)) Cover(album.artwork, Modifier.size(48.dp))
        }
    }
}

@Composable
fun GenreScreen(key: String, player: Player?, open: (Screen) -> Unit, back: () -> Unit) {
    val app = LocalContext.current.obelus
    val scope = rememberCoroutineScope()
    val genres by app.genres.collectAsStateWithLifecycle()

    Column {
        BackHeader(back)
        val genre = genres?.find { it.key == key } ?: return@Column
        LazyVerticalGrid(
            columns = GridCells.Adaptive(108.dp),
            contentPadding = PaddingValues(start = pagePadding, end = pagePadding, bottom = pagePadding),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            fullWidth {
                // Plays only the songs of this genre, which can be fewer than are on the albums.
                CollectionHeader(genre.name, genre.albums) { shuffled ->
                    scope.launch {
                        val found = app.database.library().songsOfGenre(key).groupBy { it.albumFolder }
                        val songs = genre.albums.flatMap { found[it.folder].orEmpty() }
                        if (shuffled) player?.shuffle(songs) else player?.play(songs)
                    }
                }
            }
            fullWidth { SectionTitle(stringResource(R.string.albums)) }
            items(genre.albums, key = { it.folder }) { album ->
                AlbumTile(album, album.artist) { open(Screen.Album(album.folder)) }
            }
        }
    }
}
