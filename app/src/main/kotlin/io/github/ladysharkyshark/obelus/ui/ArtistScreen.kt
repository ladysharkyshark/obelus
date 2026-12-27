package io.github.ladysharkyshark.obelus.ui

import android.icu.text.CompactDecimalFormat
import android.icu.text.CompactDecimalFormat.CompactStyle
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.Player
import io.github.ladysharkyshark.obelus.R
import io.github.ladysharkyshark.obelus.library.Album
import io.github.ladysharkyshark.obelus.library.AlbumKind
import io.github.ladysharkyshark.obelus.library.Song
import io.github.ladysharkyshark.obelus.obelus
import io.github.ladysharkyshark.obelus.playback.play
import io.github.ladysharkyshark.obelus.playback.shuffle
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch

/** An artist: their albums, if they have any, and the songs they perform on elsewhere. */
@Composable
fun ArtistScreen(key: String, player: Player?, open: (Screen) -> Unit, back: () -> Unit) {
    val app = LocalContext.current.obelus
    val scope = rememberCoroutineScope()
    val artists by app.artists.collectAsStateWithLifecycle()
    val artistKeys by app.artistKeys.collectAsStateWithLifecycle()
    val keys = remember(artistKeys, key) { artistKeys?.all(key) }
    val artist = remember(artists, keys) { artists?.find { it.key == keys?.first() } }
    val albums = remember(artist) { artist?.albums.orEmpty().asReversed().sortedBy { it.kind } }
    val playRule by app.settings.playRule.collectAsStateWithLifecycle(null)
    val countAsleep by app.settings.countAsleep.collectAsStateWithLifecycle(null)
    val mostPlayed by
        remember(albums, playRule, countAsleep) {
                val rule = playRule ?: return@remember emptyFlow()
                val asleep = countAsleep ?: return@remember emptyFlow()
                val folders = albums.map { it.folder }
                app.database
                    .listening()
                    .mostPlayed(folders, limit = 5, rule.ms, rule.percent, asleep)
            }
            .collectAsStateWithLifecycle(null)
    val showPopular by app.settings.popularSongs.collectAsStateWithLifecycle(null)
    val popular by
        remember(albums, keys, showPopular) {
                val show = showPopular
                if (keys == null || show == null) return@remember emptyFlow()
                if (!show) return@remember flowOf(emptyList())
                app.database.popularity().popularSongs(keys, albums.map { it.folder }, limit = 5)
            }
            .collectAsStateWithLifecycle(null)
    val genres by
        remember(albums, keys) {
                if (keys == null) return@remember emptyFlow()
                val dao = app.database.library()
                // Not those of songs by others, unless there is nothing else.
                if (albums.isEmpty()) dao.genresOfPerformer(keys)
                else dao.genresOfAlbums(albums.map { it.folder })
            }
            .collectAsStateWithLifecycle(null)
    val appearances by
        remember(albums, keys) {
                if (keys == null) return@remember emptyFlow()
                app.database.library().appearances(keys, albums.map { it.folder })
            }
            .collectAsStateWithLifecycle(null)
    // Only needed for artists without albums.
    val guestName by
        remember(keys) { app.database.library().nameOfArtist(keys.orEmpty()) }
            .collectAsStateWithLifecycle(null)

    Column {
        BackHeader(back)
        if (artists == null || keys == null) return@Column
        // The page only exists once it is complete, or it would forget its scroll position.
        val mostPlayed = mostPlayed ?: return@Column
        val appearances = appearances ?: return@Column
        val popular = popular ?: return@Column
        val genres = genres ?: return@Column
        LazyVerticalGrid(
            columns = GridCells.Adaptive(108.dp),
            contentPadding = PaddingValues(start = pagePadding, end = pagePadding, bottom = pagePadding),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (artist == null) {
                fullWidth {
                    Text(guestName.orEmpty(), style = MaterialTheme.typography.headlineLarge)
                }
            } else {
                fullWidth {
                    CollectionHeader(artist.name, albums) { shuffled ->
                        scope.launch {
                            val songs = app.songsOf(albums)
                            if (shuffled) player?.shuffle(songs) else player?.play(songs)
                        }
                    }
                }
            }
            if (genres.isNotEmpty()) {
                fullWidth { GenreLinks(genres, open, Modifier.padding(top = 8.dp)) }
            }
            albumsByKind(albums, open) { album ->
                listOf(album.year, songCount(album.songCount))
                    .filter { it.isNotEmpty() }
                    .joinToString(" \u00b7 ")
            }
            if (popular.isNotEmpty()) {
                fullWidth { SectionTitle(stringResource(R.string.popular_on_listenbrainz)) }
                items(popular, key = { "popular ${it.song.path}" }, span = { fullSpan }) {
                    SongRow(
                        song = it.song,
                        subtitle = it.song.album,
                        trailing = listenCount(it.listens),
                        player = player,
                        onClick = { player?.play(popular.map { it.song }, popular.indexOf(it)) },
                        open = open,
                    )
                }
            }
            if (mostPlayed.isNotEmpty()) {
                fullWidth { SectionTitle(stringResource(R.string.most_played)) }
                items(mostPlayed, key = { "played ${it.song.path}" }, span = { fullSpan }) {
                    SongRow(
                        song = it.song,
                        subtitle = it.song.album,
                        trailing = pluralStringResource(R.plurals.plays, it.plays, it.plays),
                        player = player,
                        onClick = {
                            player?.play(mostPlayed.map { it.song }, mostPlayed.indexOf(it))
                        },
                        open = open,
                    )
                }
            }
            if (appearances.isNotEmpty()) {
                fullWidth { SectionTitle(stringResource(R.string.appears_on)) }
                items(appearances, key = { "appears ${it.path}" }, span = { fullSpan }) { song ->
                    SongRow(
                        song = song,
                        subtitle = stringResource(R.string.with_artist, song.albumArtist, song.album),
                        trailing = trackLength(song.durationMs),
                        player = player,
                        onClick = { player?.play(appearances, appearances.indexOf(song)) },
                        open = open,
                    )
                }
            }
        }
    }
}

/** "1.4M listens" */
@Composable
private fun listenCount(listens: Long): String {
    val locale = LocalConfiguration.current.locales[0]
    val format =
        remember(locale) { CompactDecimalFormat.getInstance(locale, CompactStyle.SHORT) }
    val quantity = listens.coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
    return pluralStringResource(R.plurals.listens, quantity, format.format(listens))
}

/** The name of a group of albums, what is in it, and buttons to play all of it. */
@Composable
fun CollectionHeader(title: String, albums: List<Album>, onPlay: (shuffled: Boolean) -> Unit) {
    Column {
        Text(title, style = MaterialTheme.typography.headlineLarge)
        Text(
            listOf(
                    albumCount(albums),
                    songCount(albums.sumOf { it.songCount }),
                    longTime(albums.sumOf { it.durationMs }),
                )
                .joinToString(" \u00b7 "),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        PlayButtons(
            onPlay = { onPlay(false) },
            onShuffle = { onPlay(true) },
            modifier = Modifier.padding(top = 16.dp),
        )
    }
}

/** The [albums] below a heading for each kind. */
fun LazyGridScope.albumsByKind(
    albums: List<Album>,
    open: (Screen) -> Unit,
    details: @Composable (Album) -> String,
) {
    for ((kind, group) in albums.groupBy { it.kind }.toSortedMap()) {
        val title =
            when (kind) {
                AlbumKind.Album -> R.string.albums
                AlbumKind.Ep -> R.string.eps
                AlbumKind.Single -> R.string.singles
            }
        fullWidth { SectionTitle(stringResource(title)) }
        items(group, key = { it.folder }) { album ->
            AlbumTile(album, details(album)) { open(Screen.Album(album.folder)) }
        }
    }
}

fun LazyGridScope.fullWidth(content: @Composable () -> Unit) {
    item(span = { fullSpan }) { content() }
}

private val androidx.compose.foundation.lazy.grid.LazyGridItemSpanScope.fullSpan
    get() = GridItemSpan(maxLineSpan)

/** The songs of [albums], in the order of that list. */
private suspend fun io.github.ladysharkyshark.obelus.ObelusApp.songsOf(
    albums: List<Album>
): List<Song> {
    val songs = database.library().songsOfAlbums(albums.map { it.folder }).groupBy { it.albumFolder }
    return albums.flatMap { songs[it.folder].orEmpty() }
}
