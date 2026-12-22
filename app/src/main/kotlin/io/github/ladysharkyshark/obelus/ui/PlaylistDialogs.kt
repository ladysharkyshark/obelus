package io.github.ladysharkyshark.obelus.ui

import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.ladysharkyshark.obelus.ObelusApp
import io.github.ladysharkyshark.obelus.R
import io.github.ladysharkyshark.obelus.library.Song
import io.github.ladysharkyshark.obelus.obelus
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** Asks which playlist to add [songs] to, which can also be a new one. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddToPlaylist(songs: suspend () -> List<Song>, onAdded: () -> Unit = {}, close: () -> Unit) {
    val app = LocalContext.current.obelus
    var isNaming by rememberSaveable { mutableStateOf(false) }
    if (isNaming) {
        PlaylistNameDialog(R.string.new_playlist, R.string.create, "", close) { name ->
            onAdded()
            app.scope.launch {
                val added = app.withoutRepeats(songs(), emptySet())
                app.database.playlists().create(name, added, System.currentTimeMillis())
                app.showAdded(added.size, 0, name)
            }
        }
        return
    }

    val playlists by
        remember { app.database.playlists().recentFirst() }.collectAsStateWithLifecycle(emptyList())
    val covers by rememberPlaylistCovers()
    ModalBottomSheet(onDismissRequest = close) {
        Text(
            stringResource(R.string.add_to_playlist),
            style = MaterialTheme.typography.titleLarge,
            modifier = Modifier.padding(start = 24.dp, bottom = 8.dp),
        )
        LazyColumn(Modifier.padding(horizontal = 12.dp)) {
            item {
                SheetRow(stringResource(R.string.new_playlist), null, { isNaming = true }) {
                    Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
                        Icon(painterResource(R.drawable.ic_playlist_add), contentDescription = null)
                    }
                }
            }
            items(playlists, key = { it.playlist.id }) { entry ->
                val playlist = entry.playlist
                SheetRow(
                    playlist.name,
                    songCount(entry.songCount),
                    onClick = {
                        close()
                        onAdded()
                        app.scope.launch {
                            val dao = app.database.playlists()
                            val all = songs()
                            val added = app.withoutRepeats(all, dao.songKeys(playlist.id).toSet())
                            dao.append(playlist.id, added, System.currentTimeMillis())
                            app.showAdded(added.size, all.size - added.size, playlist.name)
                        }
                    },
                ) {
                    PlaylistCover(covers[playlist.id].orEmpty(), Modifier.size(48.dp))
                }
            }
        }
    }
}

/** Leaves out songs that are in the playlist already, unless the settings want them there twice. */
private suspend fun ObelusApp.withoutRepeats(songs: List<Song>, present: Set<String>) =
    if (settings.playlistRepeats.first()) songs
    else songs.filter { it.key !in present }.distinctBy { it.key }

private fun ObelusApp.showAdded(added: Int, skipped: Int, playlist: String) {
    val text =
        when {
            added == 0 && skipped == 0 -> return
            added == 0 -> getString(R.string.already_in_playlist, playlist)
            skipped == 0 -> resources.getQuantityString(R.plurals.added_songs, added, added, playlist)
            else -> resources.getQuantityString(R.plurals.added_new_songs, added, added, playlist)
        }
    Toast.makeText(this, text, Toast.LENGTH_SHORT).show()
}

@Composable
private fun SheetRow(
    title: String,
    subtitle: String?,
    onClick: () -> Unit,
    leading: @Composable () -> Unit,
) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
        modifier =
            Modifier.fillMaxWidth()
                .clip(MaterialTheme.shapes.large)
                .clickable(onClick = onClick)
                .padding(horizontal = 12.dp, vertical = 6.dp),
    ) {
        leading()
        SongText(title, subtitle, Modifier.weight(1f))
    }
}

/** Closes itself before [onDone] gets the name, which is never blank. */
@Composable
fun PlaylistNameDialog(
    title: Int,
    button: Int,
    name: String,
    close: () -> Unit,
    onDone: (String) -> Unit,
) {
    // All selected, so that typing replaces the old name.
    var field by
        rememberSaveable(stateSaver = TextFieldValue.Saver) {
            mutableStateOf(TextFieldValue(name, TextRange(0, name.length)))
        }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    val entered = field.text.trim()
    fun done() {
        if (entered.isEmpty()) return
        close()
        onDone(entered)
    }
    AlertDialog(
        onDismissRequest = close,
        title = { Text(stringResource(title)) },
        text = {
            OutlinedTextField(
                value = field,
                onValueChange = { field = it },
                label = { Text(stringResource(R.string.playlist_name)) },
                singleLine = true,
                keyboardOptions =
                    KeyboardOptions(
                        capitalization = KeyboardCapitalization.Sentences,
                        imeAction = ImeAction.Done,
                    ),
                keyboardActions = KeyboardActions(onDone = { done() }),
                modifier = Modifier.fillMaxWidth().focusRequester(focus),
            )
        },
        confirmButton = {
            TextButton(onClick = ::done, enabled = entered.isNotEmpty()) {
                Text(stringResource(button))
            }
        },
        dismissButton = {
            TextButton(onClick = close) { Text(stringResource(R.string.cancel)) }
        },
    )
}

/** Closes itself before [onDelete]. */
@Composable
fun DeletePlaylistDialog(name: String, close: () -> Unit, onDelete: () -> Unit) {
    AlertDialog(
        onDismissRequest = close,
        title = { Text(stringResource(R.string.delete_playlist_title, name)) },
        text = { Text(stringResource(R.string.delete_playlist_reason)) },
        confirmButton = {
            TextButton(
                onClick = {
                    close()
                    onDelete()
                }
            ) {
                Text(stringResource(R.string.delete))
            }
        },
        dismissButton = {
            TextButton(onClick = close) { Text(stringResource(R.string.cancel)) }
        },
    )
}
