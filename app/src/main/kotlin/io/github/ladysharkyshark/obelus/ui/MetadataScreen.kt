package io.github.ladysharkyshark.obelus.ui

import android.text.format.Formatter
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.ladysharkyshark.obelus.R
import io.github.ladysharkyshark.obelus.core.CoreException
import io.github.ladysharkyshark.obelus.core.StoredTag
import io.github.ladysharkyshark.obelus.core.storedTags
import io.github.ladysharkyshark.obelus.library.Album
import io.github.ladysharkyshark.obelus.library.Song
import io.github.ladysharkyshark.obelus.obelus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.withContext

/**
 * What Obelus shows for a song, what the scanner noticed about it, and the tags as they are in the
 * file. Comparing them tells whether a mistake is in the file or in Obelus.
 */
@Composable
fun MetadataScreen(songPath: String, open: (Screen) -> Unit, back: () -> Unit) {
    val app = LocalContext.current.obelus
    val song by
        remember(songPath) { app.database.library().song(songPath) }
            .collectAsStateWithLifecycle(null)
    val albums by app.albums.collectAsStateWithLifecycle()

    Column {
        BackHeader(back, stringResource(R.string.metadata))
        val currentSong = song ?: return@Column
        val album = albums?.find { it.folder == currentSong.albumFolder } ?: return@Column
        Metadata(currentSong, album, open)
    }
}

@Composable
private fun Metadata(song: Song, album: Album, open: (Screen) -> Unit) {
    val dao = LocalContext.current.obelus.database.library()
    // Together, so that nothing moves once the page is there.
    val fromDatabase by
        remember(song.path) {
                combine(
                    dao.genresOfSong(song.path),
                    dao.findingsOfSong(song.path, song.albumFolder),
                    ::Pair,
                )
            }
            .collectAsStateWithLifecycle(null)
    // Read again when the scanner finds that the file has changed.
    val stored by
        produceState<Result<List<StoredTag>>?>(null, song) {
            value =
                withContext(Dispatchers.IO) {
                    try {
                        Result.success(storedTags(song.path))
                    } catch (e: CoreException) {
                        Result.failure(e)
                    }
                }
        }
    val (genres, findings) = fromDatabase ?: return
    val tags = stored ?: return

    LazyColumn(contentPadding = PaddingValues(start = pagePadding, end = pagePadding, bottom = pagePadding)) {
        item {
            SectionTitle(stringResource(R.string.metadata_in_obelus))
            Field(stringResource(R.string.metadata_title), song.title)
            Field(stringResource(R.string.metadata_artist), song.artist)
            Field(stringResource(R.string.metadata_album), song.album)
            Field(stringResource(R.string.metadata_album_artist), song.albumArtist)
            for (artist in rememberArtistsOf(song.albumFolder)) {
                Field(
                    stringResource(R.string.metadata_listed_under),
                    artist.name,
                    note =
                        when {
                            artist.key.startsWith("name:") ->
                                stringResource(R.string.metadata_known_by_name)
                            album.artistKey.startsWith("name:") ->
                                stringResource(R.string.metadata_id_from_others, artist.key)
                            else -> stringResource(R.string.metadata_known_by_id, artist.key)
                        },
                )
            }
            Field(stringResource(R.string.metadata_date), album.date)
            val number =
                if (song.track == 0) stringResource(R.string.disc, song.disc)
                else stringResource(R.string.metadata_disc_track, song.disc, song.track)
            Field(stringResource(R.string.metadata_number), number)
            if (genres.isEmpty()) {
                Field(stringResource(R.string.metadata_genres), "")
            } else {
                Column(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
                    FieldName(stringResource(R.string.metadata_genres))
                    GenreLinks(genres, open)
                }
            }
            val size = Formatter.formatFileSize(LocalContext.current, song.size)
            Field(
                stringResource(R.string.metadata_file),
                song.path,
                note = "${song.format} \u00b7 $size \u00b7 ${trackLength(song.durationMs)}",
            )
        }
        if (findings.isNotEmpty()) {
            item { SectionTitle(stringResource(R.string.metadata_findings)) }
            items(findings) {
                Column(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
                    Text(it.heading, style = MaterialTheme.typography.bodyLarge)
                    if (it.detail.isNotEmpty()) Note(it.detail)
                }
            }
        }
        tags
            .onSuccess { all ->
                if (all.isEmpty()) {
                    item { Note(stringResource(R.string.metadata_no_tags)) }
                }
                for (tag in all) {
                    item {
                        SectionTitle(stringResource(R.string.metadata_in_file, tag.kind))
                        if (tag != all.first()) {
                            Note(stringResource(R.string.metadata_unused_tag, all.first().kind))
                        }
                    }
                    items(tag.fields) { field ->
                        val invisible = field.invisible.joinToString()
                        Field(
                            field.name,
                            field.value,
                            note =
                                if (invisible.isEmpty()) null
                                else stringResource(R.string.metadata_invisible, invisible),
                        )
                    }
                }
            }
            .onFailure {
                item { Note(stringResource(R.string.metadata_unreadable, it.message.orEmpty())) }
            }
    }
}

/** The value can be selected and copied. Long ones, such as lyrics, are cut off at first. */
@Composable
private fun Field(name: String, value: String, note: String? = null) {
    var isWhole by rememberSaveable { mutableStateOf(false) }
    var isCut by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
        FieldName(name)
        if (value.isEmpty()) {
            Note(stringResource(R.string.metadata_empty))
        } else {
            SelectionContainer {
                Text(
                    value,
                    style = MaterialTheme.typography.bodyLarge,
                    maxLines = if (isWhole) Int.MAX_VALUE else 5,
                    overflow = TextOverflow.Ellipsis,
                    onTextLayout = { isCut = it.hasVisualOverflow },
                )
            }
        }
        if (note != null) Note(note)
        if (isCut) {
            TextButton(onClick = { isWhole = true }) { Text(stringResource(R.string.show_all)) }
        }
    }
}

@Composable
private fun FieldName(name: String) {
    Text(
        name,
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.primary,
    )
}

@Composable
private fun Note(text: String) {
    SelectionContainer {
        Text(
            text,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
