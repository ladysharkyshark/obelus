package io.github.ladysharkyshark.obelus.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableStateSetOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.unit.dp
import io.github.ladysharkyshark.obelus.CoverTap
import io.github.ladysharkyshark.obelus.OutsideButton
import io.github.ladysharkyshark.obelus.R
import io.github.ladysharkyshark.obelus.SearchTap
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
            PlaybackSection()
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
private fun PlaybackSection() {
    val app = LocalContext.current.obelus
    val upcomingOnly by app.settings.shuffleUpcomingOnly.collectAsStateWithLifecycle(false)
    val buttons by app.settings.outsideButtons.collectAsStateWithLifecycle(emptyList())
    val searchTap by app.settings.searchTap.collectAsStateWithLifecycle(SearchTap.PlaySong)
    SettingsSection(stringResource(R.string.playback)) {
        Choice(
            stringResource(R.string.search_tap),
            searchTap,
            SearchTap.entries,
            {
                stringResource(
                    when (it) {
                        SearchTap.PlaySong -> R.string.search_tap_song
                        SearchTap.PlayAlbum -> R.string.search_tap_album
                        SearchTap.AddToQueue -> R.string.add_to_queue
                    }
                )
            },
        ) {
            app.scope.launch { app.settings.setSearchTap(it) }
        }
        Choice(
            stringResource(R.string.shuffle),
            upcomingOnly,
            listOf(false, true),
            {
                stringResource(if (it) R.string.shuffle_upcoming else R.string.shuffle_whole_queue)
            },
        ) {
            app.scope.launch { app.settings.setShuffleUpcomingOnly(it) }
        }
        val titles =
            listOf(R.string.outside_button_1, R.string.outside_button_2, R.string.outside_button_3)
        buttons.forEachIndexed { place, button ->
            Choice(
                stringResource(titles[place]),
                button,
                OutsideButton.entries,
                { stringResource(it.label) },
            ) { choice ->
                val changed = buttons.toMutableList()
                // A button is only in one place, so they swap.
                val before = if (choice == OutsideButton.None) -1 else buttons.indexOf(choice)
                if (before >= 0) changed[before] = button
                changed[place] = choice
                app.scope.launch { app.settings.setOutsideButtons(changed) }
            }
        }
        Text(
            stringResource(R.string.outside_buttons_note),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = pagePadding, vertical = 4.dp),
        )
    }
}

private val OutsideButton.label: Int
    get() =
        when (this) {
            OutsideButton.Shuffle -> R.string.shuffle
            OutsideButton.Favorite -> R.string.favorite
            OutsideButton.Repeat -> R.string.repeat
            OutsideButton.None -> R.string.nothing
        }

@Composable
private fun AppearanceSection() {
    val app = LocalContext.current.obelus
    val pureBlack by app.settings.pureBlack.collectAsStateWithLifecycle(false)
    val lyricsKeepScreenOn by app.settings.lyricsKeepScreenOn.collectAsStateWithLifecycle(false)
    val coverTap by app.settings.coverTap.collectAsStateWithLifecycle(CoverTap.Nothing)
    SettingsSection(stringResource(R.string.appearance)) {
        Choice(
            stringResource(R.string.cover_tap),
            coverTap,
            CoverTap.entries,
            {
                stringResource(
                    when (it) {
                        CoverTap.Nothing -> R.string.nothing
                        CoverTap.Lyrics -> R.string.cover_tap_lyrics
                    }
                )
            },
        ) {
            app.scope.launch { app.settings.setCoverTap(it) }
        }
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
    val pauseWhenSilent by app.settings.pauseWhenSilent.collectAsStateWithLifecycle(false)
    val silenceMinutes by app.settings.silenceMinutes.collectAsStateWithLifecycle(0)
    SettingsSection(stringResource(R.string.interruptions)) {
        SettingsSwitch(
            stringResource(R.string.play_alongside),
            stringResource(R.string.play_alongside_summary),
            playAlongside,
        ) {
            app.scope.launch { app.settings.setPlayAlongside(it) }
        }
        SettingsSwitch(
            stringResource(R.string.pause_when_silent),
            stringResource(R.string.pause_when_silent_summary),
            pauseWhenSilent,
        ) {
            app.scope.launch { app.settings.setPauseWhenSilent(it) }
        }
        if (pauseWhenSilent) {
            Choice(
                stringResource(R.string.silence_resume),
                silenceMinutes,
                listOf(0, 1, 5, 15, 30, 60),
                {
                    if (it == 0) stringResource(R.string.silence_resume_never)
                    else pluralStringResource(R.plurals.silence_resume_within, it, it)
                },
            ) {
                app.scope.launch { app.settings.setSilenceMinutes(it) }
            }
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

/** A row that opens a menu with [options]. */
@Composable
fun <T> Choice(
    title: String,
    current: T,
    options: List<T>,
    label: @Composable (T) -> String,
    onChoose: (T) -> Unit,
) {
    var isOpen by remember { mutableStateOf(false) }
    Box(Modifier.fillMaxWidth()) {
        SettingsRow(title, label(current)) { isOpen = true }
        Box(Modifier.align(Alignment.BottomEnd)) {
            DropdownMenu(
                expanded = isOpen,
                onDismissRequest = { isOpen = false },
                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            ) {
                for (option in options) {
                    DropdownMenuItem(
                        text = { Text(label(option)) },
                        onClick = {
                            isOpen = false
                            onChoose(option)
                        },
                    )
                }
            }
        }
    }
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
