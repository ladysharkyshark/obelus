package io.github.ladysharkyshark.obelus.ui

import android.content.ClipData
import android.content.Context
import android.content.Intent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.ladysharkyshark.obelus.Log
import io.github.ladysharkyshark.obelus.R
import io.github.ladysharkyshark.obelus.library.Song
import io.github.ladysharkyshark.obelus.obelus
import io.github.ladysharkyshark.obelus.sharing.Links
import io.github.ladysharkyshark.obelus.sharing.StreamingService
import java.io.IOException
import kotlinx.coroutines.launch
import kotlinx.serialization.SerializationException

private enum class LookUp {
    Running,
    Done,
    Failed,
}

/** Shares a link to a [song] or the album in this [folder], or only to the album without a song. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ShareSheet(song: Song?, folder: String, close: () -> Unit) {
    val app = LocalContext.current.obelus
    val albums by app.albums.collectAsStateWithLifecycle()
    val album = albums?.find { it.folder == folder }
    var isAlbum by remember { mutableStateOf(song == null) }
    var links by remember { mutableStateOf<Links>(emptyMap()) }
    var state by remember { mutableStateOf(LookUp.Running) }
    LaunchedEffect(isAlbum, album) {
        links = emptyMap()
        state = LookUp.Running
        state =
            try {
                when {
                    !isAlbum && song != null -> app.linkFinder.ofSong(song, album)
                    album != null -> app.linkFinder.ofAlbum(album)
                    else -> return@LaunchedEffect
                }.collect { links = it }
                LookUp.Done
            } catch (e: IOException) {
                Log.w("ShareSheet", "No answer from MusicBrainz", e)
                LookUp.Failed
            } catch (e: SerializationException) {
                Log.w("ShareSheet", "MusicBrainz gave a strange answer", e)
                LookUp.Failed
            }
    }

    val title = (if (isAlbum) album?.title else song?.title).orEmpty()
    val artist = (if (isAlbum) album?.artist else song?.artist).orEmpty()
    val details = listOfNotNull(artist, album?.title.takeIf { !isAlbum }, album?.year)
    val text = stringResource(R.string.share_text, title, artist)
    val lastUsed by app.settings.lastSharedService.collectAsStateWithLifecycle(null)

    @Composable
    fun LinkRow(name: String, address: String, service: StreamingService?, note: String?) =
        ShareRow(name, text, address, note) {
            app.scope.launch { app.settings.lastSharedService.set(service) }
            close()
        }

    ModalBottomSheet(onDismissRequest = close) {
        LazyColumn {
            item {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(horizontal = 16.dp),
                ) {
                    Cover(
                        if (isAlbum) album?.artwork else song?.artwork,
                        Modifier.size(56.dp),
                        corner = 12.dp,
                    )
                    SongText(title, details.filter { it.isNotEmpty() }.joinToString(" \u00b7 "))
                }
            }
            if (song != null) {
                item {
                    SingleChoiceSegmentedButtonRow(
                        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)
                    ) {
                        listOf(R.string.share_song, R.string.share_album).forEachIndexed { index, label ->
                            SegmentedButton(
                                selected = isAlbum == (index == 1),
                                onClick = { isAlbum = index == 1 },
                                shape = SegmentedButtonDefaults.itemShape(index, 2),
                            ) {
                                Text(stringResource(label))
                            }
                        }
                    }
                }
            }
            // Keeps its place, so that the links don't move when it is done.
            item {
                Box(Modifier.fillMaxWidth().height(4.dp).padding(horizontal = 16.dp)) {
                    if (state == LookUp.Running) LinearProgressIndicator(Modifier.fillMaxWidth())
                }
            }
            items(links.keys.sortedBy { if (it == lastUsed) -1 else it.ordinal }, key = { it }) {
                val note = if (it == lastUsed) stringResource(R.string.last_used) else null
                LinkRow(it.label, links.getValue(it), it, note)
            }
            val musicBrainzId =
                if (isAlbum) {
                    album?.releaseGroupId?.let { "release-group/$it" }
                        ?: album?.releaseId?.let { "release/$it" }
                } else {
                    song?.recordingId?.let { "recording/$it" }
                }
            if (musicBrainzId != null) {
                item {
                    LinkRow("MusicBrainz", "https://musicbrainz.org/$musicBrainzId", null, null)
                }
            }
            if (state == LookUp.Failed) {
                item {
                    Text(
                        stringResource(R.string.links_failed),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    )
                }
            }
            val searches =
                StreamingService.entries
                    .filter { it !in links }
                    .mapNotNull { service ->
                        service.searchFor("$artist $title")?.let { service to it }
                    }
            // Until then, there may still be a real link.
            if (state != LookUp.Running && searches.isNotEmpty()) {
                item {
                    HorizontalDivider(Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
                    SectionTitle(
                        stringResource(R.string.share_search),
                        Modifier.padding(horizontal = 16.dp),
                    )
                }
                items(searches, key = { "search ${it.first}" }) { (service, address) ->
                    LinkRow(service.label, address, service, null)
                }
            }
        }
    }
}

/** Tapping it opens Android's own share sheet. The button only copies the [address]. */
@Composable
private fun ShareRow(
    name: String,
    text: String,
    address: String,
    note: String?,
    onDone: () -> Unit,
) {
    val context = LocalContext.current
    val clipboard = LocalClipboard.current
    ListItem(
        headlineContent = { Text(name) },
        supportingContent = note?.let { { Text(it) } },
        trailingContent = {
            IconButton(
                onClick = {
                    // Android itself shows what was copied.
                    val entry = ClipEntry(ClipData.newPlainText(name, address))
                    context.obelus.scope.launch { clipboard.setClipEntry(entry) }
                    onDone()
                }
            ) {
                Icon(
                    painterResource(R.drawable.ic_content_copy),
                    stringResource(R.string.copy_link, name),
                )
            }
        },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        modifier =
            Modifier.clickable {
                context.shareLink(text, address)
                onDone()
            },
    )
}

private fun Context.shareLink(text: String, address: String) {
    val intent =
        Intent(Intent.ACTION_SEND)
            .setType("text/plain")
            .putExtra(Intent.EXTRA_TITLE, text)
            .putExtra(Intent.EXTRA_TEXT, "$text\n$address")
    startActivity(Intent.createChooser(intent, null))
}
