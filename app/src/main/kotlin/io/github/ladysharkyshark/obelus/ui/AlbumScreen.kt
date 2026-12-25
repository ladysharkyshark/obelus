package io.github.ladysharkyshark.obelus.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.DropdownMenu
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.Player
import io.github.ladysharkyshark.obelus.R
import io.github.ladysharkyshark.obelus.library.Album
import io.github.ladysharkyshark.obelus.library.GenreName
import io.github.ladysharkyshark.obelus.library.Song
import io.github.ladysharkyshark.obelus.obelus
import io.github.ladysharkyshark.obelus.playback.addToQueue
import io.github.ladysharkyshark.obelus.playback.play
import io.github.ladysharkyshark.obelus.playback.playNext
import io.github.ladysharkyshark.obelus.playback.shuffle

@Composable
fun AlbumScreen(folder: String, player: Player?, open: (Screen) -> Unit, back: () -> Unit) {
    val app = LocalContext.current.obelus
    val albums by app.albums.collectAsStateWithLifecycle()
    val songs by
        remember(folder) { app.database.library().songsOfAlbum(folder) }
            .collectAsStateWithLifecycle(null)
    val genres by
        remember(folder) { app.database.library().genresOfAlbums(listOf(folder)) }
            .collectAsStateWithLifecycle(null)
    val album = albums?.find { it.folder == folder }

    CoverTheme(album?.artwork) {
        Surface(Modifier.fillMaxSize()) {
            Column {
                BackHeader(back) { AlbumMenu(folder, songs.orEmpty(), player) }
                // The list only exists once everything is there, or it would forget its scroll position.
                val currentSongs = songs
                val currentGenres = genres
                if (album != null && currentSongs != null && currentGenres != null) {
                    SongsOfAlbum(album, currentSongs, currentGenres, player, open)
                }
            }
        }
    }
}

@Composable
private fun AlbumMenu(folder: String, songs: List<Song>, player: Player?) {
    var isOpen by remember { mutableStateOf(false) }
    var isAddingToPlaylist by remember { mutableStateOf(false) }
    if (isAddingToPlaylist) AddToPlaylist({ songs }) { isAddingToPlaylist = false }
    var isSharing by remember { mutableStateOf(false) }
    if (isSharing) ShareSheet(null, folder) { isSharing = false }
    Box {
        IconButton(onClick = { isOpen = true }) {
            Icon(painterResource(R.drawable.ic_more_vert), stringResource(R.string.more))
        }
        DropdownMenu(
            expanded = isOpen,
            onDismissRequest = { isOpen = false },
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        ) {
            MenuItem(R.string.play_next, { isOpen = false }) { player?.playNext(songs) }
            MenuItem(R.string.add_to_queue, { isOpen = false }) { player?.addToQueue(songs) }
            MenuItem(R.string.add_to_playlist, { isOpen = false }) { isAddingToPlaylist = true }
            MenuItem(R.string.share, { isOpen = false }) { isSharing = true }
        }
    }
}

@Composable
private fun SongsOfAlbum(
    album: Album,
    songs: List<Song>,
    genres: List<GenreName>,
    player: Player?,
    open: (Screen) -> Unit,
) {
    val currentPath = rememberCurrentPath(player)
    val hasDiscs = songs.any { it.disc != songs.first().disc }

    LazyColumn(contentPadding = PaddingValues(start = 12.dp, end = 12.dp, bottom = pagePadding)) {
        item {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Cover(
                    album.artwork,
                    Modifier.fillMaxWidth(0.62f).widthIn(max = 360.dp),
                    corner = 28.dp,
                )
                Text(
                    album.title,
                    style = MaterialTheme.typography.headlineMedium,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(top = 16.dp),
                )
                ArtistLink(rememberArtistsOf(album.folder), open) {
                    Text(
                        album.artist,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.primary,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    )
                }
                Text(
                    listOfNotNull(
                            album.year.ifEmpty { null },
                            "${songCount(album.songCount)}, ${longTime(album.durationMs)}",
                        )
                        .joinToString(" \u00b7 "),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
                GenreLinks(genres, open, Modifier.padding(top = 4.dp), margin = 12.dp)
                PlayButtons(
                    onPlay = { player?.play(songs) },
                    onShuffle = { player?.shuffle(songs) },
                    enabled = player != null,
                    modifier = Modifier.padding(vertical = 16.dp),
                )
            }
        }
        itemsIndexed(songs, key = { _, song -> song.path }) { index, song ->
            if (hasDiscs && song.disc != songs.getOrNull(index - 1)?.disc) {
                SectionTitle(
                    stringResource(R.string.disc, song.disc),
                    Modifier.padding(horizontal = 8.dp),
                )
            }
            val isCurrent = song.path == currentPath
            SongRow(
                song = song,
                subtitle = song.artist.takeIf { it != song.albumArtist },
                trailing = trackLength(song.durationMs),
                player = player,
                onClick = { player?.play(songs, index) },
                open = open,
                isCurrent = isCurrent,
            ) {
                Box(Modifier.width(32.dp), contentAlignment = Alignment.Center) {
                    if (isCurrent) {
                        Icon(
                            painterResource(R.drawable.ic_graphic_eq),
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                        )
                    } else {
                        Text(
                            if (song.track == 0) "" else "${song.track}",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}
