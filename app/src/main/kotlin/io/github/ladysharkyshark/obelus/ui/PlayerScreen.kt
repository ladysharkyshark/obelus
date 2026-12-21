package io.github.ladysharkyshark.obelus.ui

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.OpenDocument
import androidx.annotation.OptIn
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import androidx.media3.ui.compose.material3.buttons.PlayPauseButton
import androidx.media3.ui.compose.material3.indicator.PositionAndDurationText
import androidx.media3.ui.compose.material3.indicator.ProgressSlider
import androidx.media3.ui.compose.material3.text.ErrorText
import androidx.media3.ui.compose.state.rememberCurrentMediaItemState
import io.github.ladysharkyshark.obelus.R
import io.github.ladysharkyshark.obelus.Settings
import io.github.ladysharkyshark.obelus.playback.PlaybackService
import kotlinx.coroutines.guava.await
import kotlinx.coroutines.launch

@OptIn(UnstableApi::class)
@kotlin.OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlayerScreen() {
    val context = LocalContext.current
    val player = rememberPlayer()

    // The picker hides this screen, which disconnects the player. So hold on to the choice until
    // the player is back.
    var pickedSong by rememberSaveable { mutableStateOf<Uri?>(null) }
    val pickSong =
        rememberLauncherForActivityResult(OpenDocument()) { uri ->
            if (uri != null) {
                context.keepAccessTo(uri)
                pickedSong = uri
            }
        }
    LaunchedEffect(player, pickedSong) {
        val song = pickedSong
        if (player != null && song != null) {
            player.playSong(song)
            pickedSong = null
        }
    }

    Scaffold(
        topBar = { CenterAlignedTopAppBar(title = { Text(stringResource(R.string.app_name)) }) },
    ) { innerPadding ->
        Column(
            verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(24.dp),
        ) {
            NowPlaying(player)
            ProgressSlider(player, Modifier.fillMaxWidth())
            PositionAndDurationText(player)
            PlayPauseButton(player)
            ErrorText(player, color = MaterialTheme.colorScheme.error)
            Button(
                enabled = player != null,
                // Some file managers call Opus and Vorbis files application/ogg.
                onClick = { pickSong.launch(arrayOf("audio/*", "application/ogg")) },
            ) {
                Text(stringResource(R.string.choose_song))
            }
            PlayAlongsideSwitch()
        }
    }
}

@OptIn(UnstableApi::class)
@Composable
private fun NowPlaying(player: Player?) {
    val current = rememberCurrentMediaItemState(player)
    val title =
        if (current.mediaItem == null) {
            remember { Build.MODEL }
        } else {
            current.mediaMetadata.title?.toString().orEmpty()
        }
    Text(title, style = MaterialTheme.typography.headlineMedium, textAlign = TextAlign.Center)
    current.mediaMetadata.artist?.let {
        Text(it.toString(), style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
    }
}

@Composable
private fun PlayAlongsideSwitch() {
    val context = LocalContext.current
    val settings = remember(context) { Settings(context) }
    val enabled by settings.playAlongside.collectAsStateWithLifecycle(initialValue = false)
    val scope = rememberCoroutineScope()

    Row(
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .toggleable(value = enabled, role = Role.Switch) {
                scope.launch { settings.setPlayAlongside(it) }
            }
            .padding(vertical = 8.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Text(stringResource(R.string.play_alongside), style = MaterialTheme.typography.bodyLarge)
            Text(
                stringResource(R.string.play_alongside_summary),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Switch(checked = enabled, onCheckedChange = null)
    }
}

/** Connects to [PlaybackService] while the screen is visible. Null until connected. */
@Composable
private fun rememberPlayer(): Player? {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var player by remember { mutableStateOf<Player?>(null) }

    LifecycleStartEffect(context) {
        val token = SessionToken(context, ComponentName(context, PlaybackService::class.java))
        val connection = MediaController.Builder(context, token).buildAsync()
        val job = scope.launch { player = connection.await() }
        onStopOrDispose {
            job.cancel()
            player = null
            MediaController.releaseFuture(connection)
        }
    }
    return player
}

private fun Player.playSong(uri: Uri) {
    setMediaItem(MediaItem.fromUri(uri))
    prepare()
    play()
}

/** Access to a picked file normally ends with the activity, but playback outlives it. */
private fun Context.keepAccessTo(uri: Uri) {
    val read = Intent.FLAG_GRANT_READ_URI_PERMISSION
    val previous = contentResolver.persistedUriPermissions.map { it.uri } - uri
    contentResolver.takePersistableUriPermission(uri, read)
    previous.forEach { contentResolver.releasePersistableUriPermission(it, read) }
}
