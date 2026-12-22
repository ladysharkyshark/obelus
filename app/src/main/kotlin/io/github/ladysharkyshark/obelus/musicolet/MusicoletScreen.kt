package io.github.ladysharkyshark.obelus.musicolet

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.OpenDocument
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.ladysharkyshark.obelus.R
import io.github.ladysharkyshark.obelus.obelus
import io.github.ladysharkyshark.obelus.ui.BackHeader
import io.github.ladysharkyshark.obelus.ui.SettingsButton
import io.github.ladysharkyshark.obelus.ui.pagePadding
import io.github.ladysharkyshark.obelus.ui.songCount
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import kotlinx.coroutines.launch

/** The row of the settings screen that leads to the import. */
@Composable
fun MusicoletButton(open: () -> Unit) {
    val app = LocalContext.current.obelus
    SettingsButton(
        stringResource(R.string.musicolet_import),
        stringResource(R.string.musicolet_summary),
    ) {
        app.musicolet.reset()
        open()
    }
}

@Composable
fun MusicoletScreen(back: () -> Unit) {
    val app = LocalContext.current.obelus
    val state by app.musicolet.state.collectAsStateWithLifecycle()
    val chooseBackup =
        rememberLauncherForActivityResult(OpenDocument()) { uri ->
            if (uri != null) app.musicolet.read { app.contentResolver.openInputStream(uri) }
        }
    var showMissing by rememberSaveable { mutableStateOf(false) }

    Column {
        BackHeader(back, stringResource(R.string.musicolet_import))
        LazyColumn(
            contentPadding = PaddingValues(bottom = pagePadding),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            when (val current = state) {
                ImportState.Idle,
                is ImportState.Failed -> {
                    item {
                        PageText(stringResource(R.string.musicolet_explanation))
                        if (current is ImportState.Failed) {
                            PageText(
                                stringResource(
                                    if (current.unknownFormat) R.string.musicolet_unknown_format
                                    else R.string.musicolet_unreadable
                                ),
                                isError = true,
                            )
                        }
                        Button(
                            // Not every file manager and cloud storage knows the type of the file.
                            onClick = { chooseBackup.launch(arrayOf("*/*")) },
                            modifier = Modifier.padding(horizontal = pagePadding, vertical = 8.dp),
                        ) {
                            Text(stringResource(R.string.musicolet_choose))
                        }
                    }
                    item { EarlierImport() }
                }
                ImportState.Working ->
                    item { CircularProgressIndicator(Modifier.padding(pagePadding)) }
                is ImportState.Ready -> {
                    planItems(current.plan, showMissing) { showMissing = !showMissing }
                    item {
                        PageText(stringResource(R.string.musicolet_effect))
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            modifier = Modifier.padding(horizontal = pagePadding, vertical = 8.dp),
                        ) {
                            Button(onClick = app.musicolet::confirm) {
                                Text(stringResource(R.string.musicolet_confirm))
                            }
                            OutlinedButton(onClick = app.musicolet::reset) {
                                Text(stringResource(R.string.cancel))
                            }
                        }
                    }
                }
                is ImportState.Done -> {
                    item { PageText(stringResource(R.string.musicolet_done)) }
                    planItems(current.plan, showMissing) { showMissing = !showMissing }
                }
            }
        }
    }
}

private fun LazyListScope.planItems(
    plan: ImportPlan,
    showMissing: Boolean,
    toggleMissing: () -> Unit,
) {
    item {
        val date = remember(plan) {
            DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT)
                .format(Instant.ofEpochMilli(plan.createdAt).atZone(ZoneId.systemDefault()))
        }
        PlanRow(stringResource(R.string.musicolet_date), date)
        PlanRow(
            pluralStringResource(R.plurals.plays, plan.plays, plan.plays),
            stringResource(R.string.musicolet_plays_of, songCount(plan.played.size)),
        )
        PlanRow(stringResource(R.string.favorites), songCount(plan.favorites.size))
        for ((name, songs) in plan.playlists) {
            PlanRow(stringResource(R.string.musicolet_playlist, name), songCount(songs.size))
        }
        if (plan.missing.isEmpty()) {
            PlanRow(stringResource(R.string.musicolet_all_found), null)
        } else {
            ListItem(
                headlineContent = {
                    Text(
                        pluralStringResource(
                            R.plurals.musicolet_missing,
                            plan.missing.size,
                            plan.missing.size,
                        )
                    )
                },
                supportingContent = { Text(stringResource(R.string.musicolet_missing_note)) },
                modifier = Modifier.clickable(onClick = toggleMissing),
            )
        }
    }
    if (showMissing) {
        items(plan.missing, key = { it.uri }) {
            Column(Modifier.padding(horizontal = 24.dp)) {
                Text(it.title, style = MaterialTheme.typography.bodyMedium)
                Text(
                    "${it.artist} \u00b7 ${it.album}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun PlanRow(title: String, detail: String?) {
    ListItem(
        headlineContent = { Text(title) },
        supportingContent = detail?.let { { Text(it) } },
    )
}

@Composable
private fun PageText(text: String, isError: Boolean = false) {
    Text(
        text,
        color =
            if (isError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
        modifier = Modifier.padding(horizontal = pagePadding, vertical = 8.dp),
    )
}

/** The play counts that are there already, and a way to be rid of them. */
@Composable
private fun EarlierImport() {
    val app = LocalContext.current.obelus
    val dao = app.database.imports()
    val total by remember { dao.total() }.collectAsStateWithLifecycle(null)
    val (songs, plays) = total ?: return
    if (songs == 0) return
    PageText(
        stringResource(
            R.string.musicolet_earlier,
            pluralStringResource(R.plurals.plays, plays, plays),
            songCount(songs),
        )
    )
    OutlinedButton(
        onClick = { app.scope.launch { dao.clear() } },
        modifier = Modifier.padding(horizontal = pagePadding),
    ) {
        Text(stringResource(R.string.musicolet_remove))
    }
}
