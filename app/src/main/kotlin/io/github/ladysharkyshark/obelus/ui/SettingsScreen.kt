package io.github.ladysharkyshark.obelus.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateSetOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.unit.dp
import io.github.ladysharkyshark.obelus.R
import io.github.ladysharkyshark.obelus.gain.GainSection
import io.github.ladysharkyshark.obelus.library.ScanFinding
import io.github.ladysharkyshark.obelus.library.ScanState
import io.github.ladysharkyshark.obelus.obelus
import kotlinx.coroutines.launch

@Composable
fun SettingsScreen(open: (Screen) -> Unit, back: () -> Unit) {
    Column {
        BackHeader(back, stringResource(R.string.settings))
        Column(Modifier.verticalScroll(rememberScrollState())) {
            LibrarySection(open)
            GainSection()
            AppearanceSection()
            InterruptionsSection()
        }
    }
}

@Composable
private fun LibrarySection(open: (Screen) -> Unit) {
    val app = LocalContext.current.obelus
    val folder by app.settings.libraryFolder.collectAsStateWithLifecycle(null)
    val scan by app.scanner.state.collectAsStateWithLifecycle()
    val findings by
        remember { app.database.library().findings() }.collectAsStateWithLifecycle(emptyList())

    SettingsSection(stringResource(R.string.library)) {
        val chooseFolder = rememberFolderChooser()
        SettingsRow(stringResource(R.string.music_folder), folder.orEmpty(), chooseFolder)
        SettingsRow(
            stringResource(R.string.rescan),
            when (val state = scan) {
                is ScanState.Running ->
                    if (state.total == 0) stringResource(R.string.scan_listing)
                    else stringResource(R.string.scan_progress, state.done, state.total)
                is ScanState.Failed -> stringResource(R.string.scan_failed, state.reason)
                ScanState.Idle -> stringResource(R.string.rescan_summary)
            },
        ) {
            folder?.let(app.scanner::start)
        }
        SettingsRow(
            stringResource(R.string.scan_report),
            pluralStringResource(R.plurals.scan_report_summary, findings.size, findings.size),
        ) {
            open(Screen.ScanReport)
        }
    }
}

@Composable
private fun AppearanceSection() {
    val app = LocalContext.current.obelus
    val pureBlack by app.settings.pureBlack.collectAsStateWithLifecycle(false)
    val lyricsKeepScreenOn by app.settings.lyricsKeepScreenOn.collectAsStateWithLifecycle(false)
    SettingsSection(stringResource(R.string.appearance)) {
        SettingsSwitch(
            stringResource(R.string.pure_black),
            stringResource(R.string.pure_black_summary),
            pureBlack,
        ) {
            app.scope.launch { app.settings.setPureBlack(it) }
        }
        SettingsSwitch(
            stringResource(R.string.lyrics_keep_screen_on),
            stringResource(R.string.lyrics_keep_screen_on_summary),
            lyricsKeepScreenOn,
        ) {
            app.scope.launch { app.settings.setLyricsKeepScreenOn(it) }
        }
    }
}

@Composable
private fun InterruptionsSection() {
    val app = LocalContext.current.obelus
    val playAlongside by app.settings.playAlongside.collectAsStateWithLifecycle(false)
    SettingsSection(stringResource(R.string.interruptions)) {
        SettingsSwitch(
            stringResource(R.string.play_alongside),
            stringResource(R.string.play_alongside_summary),
            playAlongside,
        ) {
            app.scope.launch { app.settings.setPlayAlongside(it) }
        }
    }
}

@Composable
fun SettingsSection(title: String, content: @Composable () -> Unit) {
    Text(
        title,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = pagePadding, top = 16.dp, bottom = 4.dp),
    )
    content()
}

@Composable
fun SettingsRow(title: String, summary: String, onClick: () -> Unit) {
    ListItem(
        headlineContent = { Text(title) },
        supportingContent = { Text(summary) },
        modifier = Modifier.clickable(onClick = onClick),
    )
}

@Composable
fun SettingsSwitch(
    title: String,
    summary: String,
    checked: Boolean,
    onChange: (Boolean) -> Unit,
) {
    ListItem(
        headlineContent = { Text(title) },
        supportingContent = { Text(summary) },
        trailingContent = { Switch(checked = checked, onCheckedChange = null) },
        modifier = Modifier.toggleable(checked, role = Role.Switch, onValueChange = onChange),
    )
}

/** Everything odd that the scanner noticed, with the most serious things first. */
@Composable
fun ScanReportScreen(back: () -> Unit) {
    val app = LocalContext.current.obelus
    val folder by app.settings.libraryFolder.collectAsStateWithLifecycle(null)
    val findings by
        remember { app.database.library().findings() }.collectAsStateWithLifecycle(null)

    Column {
        BackHeader(back, stringResource(R.string.scan_report))
        val headings = remember(findings) { findings?.groupBy { it.heading } } ?: return@Column
        // Closed at first, because the harmless kinds can have thousands of entries.
        val openHeadings = remember { mutableStateSetOf<String>() }
        LazyColumn(contentPadding = PaddingValues(bottom = pagePadding)) {
            for ((heading, entries) in headings) {
                val isOpen = heading in openHeadings
                item(key = heading) {
                    ListItem(
                        headlineContent = { Text(heading) },
                        trailingContent = { Text("${entries.size}") },
                        leadingContent = {
                            Icon(
                                painterResource(
                                    if (isOpen) R.drawable.ic_keyboard_arrow_down
                                    else R.drawable.ic_keyboard_arrow_right
                                ),
                                contentDescription = null,
                            )
                        },
                        modifier =
                            Modifier.clickable {
                                if (isOpen) openHeadings -= heading else openHeadings += heading
                            },
                    )
                    HorizontalDivider()
                }
                if (isOpen) {
                    // The same thing on several songs of a folder is one entry.
                    val groups = entries.groupBy { it.detail to it.path.substringBeforeLast('/') }
                    items(groups.values.toList(), key = { it.first().id }) {
                        FindingRow(it, folder)
                    }
                }
            }
        }
    }
}

@Composable
private fun FindingRow(findings: List<ScanFinding>, folder: String?) {
    val (path, detail) = findings.first().run { path.removePrefix("$folder/") to detail }
    Column(Modifier.padding(horizontal = 24.dp, vertical = 8.dp)) {
        if (detail.isNotEmpty()) Text(detail, style = MaterialTheme.typography.bodyMedium)
        Text(
            if (findings.size == 1) path
            else "${path.substringBeforeLast('/')} (${songCount(findings.size)})",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
