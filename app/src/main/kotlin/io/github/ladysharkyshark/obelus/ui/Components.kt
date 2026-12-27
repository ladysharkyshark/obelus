package io.github.ladysharkyshark.obelus.ui

import android.text.format.DateUtils
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.Player
import coil3.compose.AsyncImage
import io.github.ladysharkyshark.obelus.R
import io.github.ladysharkyshark.obelus.library.Album
import io.github.ladysharkyshark.obelus.library.AlbumKind
import io.github.ladysharkyshark.obelus.library.ArtistName
import io.github.ladysharkyshark.obelus.library.Song
import io.github.ladysharkyshark.obelus.obelus
import io.github.ladysharkyshark.obelus.playback.addToQueue
import io.github.ladysharkyshark.obelus.playback.playNext
import kotlinx.coroutines.launch

/** The space between the content of a page and the edges of the screen. */
val pagePadding = 16.dp

/** A square cover. Shows a note while there is none, and [title] below that if it is large. */
@Composable
fun Cover(
    artwork: String?,
    modifier: Modifier = Modifier,
    corner: Dp = 12.dp,
    title: String? = null,
) {
    Box(
        contentAlignment = Alignment.Center,
        modifier =
            modifier
                .aspectRatio(1f)
                .clip(RoundedCornerShape(corner))
                .background(MaterialTheme.colorScheme.surfaceContainerHighest),
    ) {
        var isLoaded by remember(artwork) { mutableStateOf(false) }
        if (!isLoaded) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.padding(4.dp),
            ) {
                Icon(
                    painterResource(R.drawable.ic_music_note),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (title != null) {
                    Text(
                        title,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
        if (artwork != null) {
            val picture = LocalPicture.current
            remember(artwork) { picture?.run { loading++ } }
            AsyncImage(
                model = artwork,
                contentDescription = title,
                contentScale = ContentScale.Crop,
                onSuccess = {
                    isLoaded = true
                    picture?.run { loading-- }
                },
                onError = { picture?.run { loading-- } },
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

/** The title and buttons above a main page. */
@Composable
fun PageHeader(title: String, buttons: @Composable RowScope.() -> Unit = {}) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier =
            Modifier.fillMaxWidth()
                .statusBarsPadding()
                .heightIn(min = 72.dp)
                .padding(start = pagePadding, end = 4.dp),
    ) {
        Text(title, style = MaterialTheme.typography.headlineMedium, modifier = Modifier.weight(1f))
        buttons()
    }
}

/** The back button above a page that was opened from another one. */
@Composable
fun BackHeader(
    back: () -> Unit,
    title: String = "",
    buttons: @Composable RowScope.() -> Unit = {},
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier =
            Modifier.fillMaxWidth()
                .statusBarsPadding()
                .heightIn(min = 64.dp)
                .padding(horizontal = 4.dp),
    ) {
        IconButton(onClick = back) {
            Icon(painterResource(R.drawable.ic_arrow_back), stringResource(R.string.back))
        }
        Text(title, style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
        buttons()
    }
}

@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        style = MaterialTheme.typography.titleMedium,
        modifier = modifier.padding(top = 16.dp, bottom = 8.dp),
    )
}

@Composable
fun EmptyPage(text: String) {
    Box(Modifier.fillMaxSize().padding(48.dp), contentAlignment = Alignment.Center) {
        Text(
            text,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
fun PlayButtons(
    onPlay: () -> Unit,
    onShuffle: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = modifier.fillMaxWidth()) {
        val padding = PaddingValues(horizontal = 16.dp, vertical = 14.dp)
        Button(
            onPlay,
            Modifier.weight(1f),
            enabled,
            shape = MaterialTheme.shapes.large,
            contentPadding = padding,
        ) {
            Icon(painterResource(R.drawable.ic_play_arrow_filled), contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text(stringResource(R.string.play), style = MaterialTheme.typography.titleMedium)
        }
        FilledTonalButton(onShuffle, Modifier.weight(1f), enabled, contentPadding = padding) {
            Icon(painterResource(R.drawable.ic_shuffle), contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text(stringResource(R.string.shuffle), style = MaterialTheme.typography.titleMedium)
        }
    }
}

/** A cover with the title of the album below it. */
@Composable
fun AlbumTile(album: Album, subtitle: String, onClick: () -> Unit) {
    Column(Modifier.clip(RoundedCornerShape(12.dp)).combinedClickable(onClick = onClick)) {
        Cover(album.artwork, Modifier.fillMaxWidth())
        Text(
            album.title,
            style = MaterialTheme.typography.titleSmall,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 6.dp),
        )
        Text(
            subtitle,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(bottom = 6.dp),
        )
    }
}

/**
 * A song in a list. [leading] is its cover or track number. A long press opens the same menu as the
 * button at the end.
 */
@Composable
fun SongRow(
    song: Song,
    subtitle: String?,
    trailing: String,
    player: Player?,
    onClick: () -> Unit,
    open: (Screen) -> Unit,
    modifier: Modifier = Modifier,
    isCurrent: Boolean = false,
    leading: @Composable () -> Unit = { Cover(song.artwork, Modifier.size(44.dp), corner = 8.dp) },
) {
    var isMenuOpen by remember { mutableStateOf(false) }
    val background =
        if (isCurrent) MaterialTheme.colorScheme.surfaceContainerHighest
        else MaterialTheme.colorScheme.surface
    Row(
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
        modifier =
            modifier
                .fillMaxWidth()
                .clip(MaterialTheme.shapes.large)
                .background(background)
                .combinedClickable(onLongClick = { isMenuOpen = true }, onClick = onClick)
                .heightIn(min = 56.dp)
                .padding(start = 8.dp),
    ) {
        leading()
        SongText(song.title, subtitle, Modifier.weight(1f))
        Text(
            trailing,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Box {
            MoreButton { isMenuOpen = true }
            SongMenu(song, player, isMenuOpen, { isMenuOpen = false }, open)
        }
    }
}

/** Opens a menu. */
@Composable
fun MoreButton(onClick: () -> Unit) {
    IconButton(onClick = onClick) {
        Icon(
            painterResource(R.drawable.ic_more_vert),
            stringResource(R.string.more),
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
fun SongText(title: String, subtitle: String?, modifier: Modifier = Modifier) {
    Column(modifier.padding(vertical = 6.dp)) {
        Text(
            title,
            style = MaterialTheme.typography.bodyLarge,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (subtitle != null) {
            Text(
                subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** Everything that can be done with a song. [more] adds items at the top. */
@Composable
fun SongMenu(
    song: Song,
    player: Player?,
    isOpen: Boolean,
    close: () -> Unit,
    open: (Screen) -> Unit,
    more: @Composable ColumnScope.() -> Unit = {},
) {
    var isAddingToPlaylist by remember { mutableStateOf(false) }
    if (isAddingToPlaylist) AddToPlaylist({ listOf(song) }) { isAddingToPlaylist = false }
    var isSharing by remember { mutableStateOf(false) }
    if (isSharing) ShareSheet(song, song.albumFolder) { isSharing = false }
    DropdownMenu(
        expanded = isOpen,
        onDismissRequest = close,
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
    ) {
        val app = LocalContext.current.obelus
        more()
        MenuItem(R.string.play_next, close) { player?.playNext(listOf(song)) }
        MenuItem(R.string.add_to_queue, close) { player?.addToQueue(listOf(song)) }
        MenuItem(R.string.add_to_playlist, close) { isAddingToPlaylist = true }
        val isFavorite by rememberIsFavorite(song.key)
        MenuItem(if (isFavorite) R.string.remove_favorite else R.string.add_favorite, close) {
            app.scope.launch { app.setFavorite(song, !isFavorite) }
        }
        MenuItem(R.string.share, close) { isSharing = true }
        MenuItem(R.string.go_to_album, close) { open(Screen.Album(song.albumFolder)) }
        ArtistItems(rememberArtistsOf(song.albumFolder), close, open)
        MenuItem(R.string.view_metadata, close) { open(Screen.Metadata(song.path)) }
    }
}

/** The album artists of the album in this [folder]. */
@Composable
fun rememberArtistsOf(folder: String): List<ArtistName> {
    val artists by LocalContext.current.obelus.artists.collectAsStateWithLifecycle()
    return remember(artists, folder) {
        artists
            .orEmpty()
            .filter { artist -> artist.albums.any { it.folder == folder } }
            .map { ArtistName(it.key, it.name) }
    }
}

/** Tapping it opens the page of the artist, or a menu if there are several. */
@Composable
fun ArtistLink(artists: List<ArtistName>, open: (Screen) -> Unit, content: @Composable () -> Unit) {
    var isOpen by remember { mutableStateOf(false) }
    Box(
        Modifier.clip(MaterialTheme.shapes.small).clickable(enabled = artists.isNotEmpty()) {
            if (artists.size > 1) isOpen = true else open(Screen.Artist(artists.single().key))
        }
    ) {
        content()
        DropdownMenu(
            expanded = isOpen,
            onDismissRequest = { isOpen = false },
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        ) {
            ArtistItems(artists, { isOpen = false }, open)
        }
    }
}

/** Leads to the pages of these artists. */
@Composable
fun ArtistItems(artists: List<ArtistName>, close: () -> Unit, open: (Screen) -> Unit) {
    for (artist in artists) {
        MenuItem(stringResource(R.string.go_to, artist.name), close) {
            open(Screen.Artist(artist.key))
        }
    }
}

@Composable
fun MenuItem(label: Int, close: () -> Unit, onClick: () -> Unit) =
    MenuItem(stringResource(label), close, onClick)

@Composable
fun MenuItem(label: String, close: () -> Unit, onClick: () -> Unit) {
    DropdownMenuItem(
        text = { Text(label) },
        onClick = {
            close()
            onClick()
        },
    )
}

@Composable
fun rememberIsFavorite(songKey: String) =
    LocalContext.current.obelus.database.listening().let { dao ->
        remember(songKey) { dao.isFavorite(songKey) }.collectAsStateWithLifecycle(false)
    }

/** "4:38" */
fun trackLength(milliseconds: Long): String = DateUtils.formatElapsedTime(milliseconds / 1000).let {
    if (it.startsWith("0") && it.length > 4) it.drop(1) else it
}

/** "2 h 04 min" */
@Composable
fun longTime(milliseconds: Long): String {
    val minutes = (milliseconds / 60_000).toInt()
    return when {
        minutes >= 60 -> stringResource(R.string.hours_minutes, minutes / 60, minutes % 60)
        minutes > 0 -> stringResource(R.string.minutes, minutes)
        else -> stringResource(R.string.less_than_minute)
    }
}

@Composable
fun albumCount(count: Int): String = pluralStringResource(R.plurals.albums, count, count)

/** "3 albums · 1 EP · 2 singles" */
@Composable
fun albumCount(albums: List<Album>): String {
    val counts = albums.groupingBy { it.kind }.eachCount().toSortedMap()
    return counts
        .map { (kind, count) ->
            val text =
                when (kind) {
                    AlbumKind.Album -> R.plurals.albums
                    AlbumKind.Ep -> R.plurals.eps
                    AlbumKind.Single -> R.plurals.singles
                }
            pluralStringResource(text, count, count)
        }
        .joinToString(" \u00b7 ")
}

@Composable fun songCount(count: Int): String = pluralStringResource(R.plurals.songs, count, count)
