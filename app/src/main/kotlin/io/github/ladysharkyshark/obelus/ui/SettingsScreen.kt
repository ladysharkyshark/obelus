package io.github.ladysharkyshark.obelus.ui

import androidx.annotation.StringRes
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
import io.github.ladysharkyshark.obelus.PlayRule
import io.github.ladysharkyshark.obelus.QueuePosition
import io.github.ladysharkyshark.obelus.R
import io.github.ladysharkyshark.obelus.SearchTap
import io.github.ladysharkyshark.obelus.Setting
import io.github.ladysharkyshark.obelus.ShortSounds
import io.github.ladysharkyshark.obelus.backup.BackupRows
import io.github.ladysharkyshark.obelus.gain.GainSection
import io.github.ladysharkyshark.obelus.library.ScanFinding
import io.github.ladysharkyshark.obelus.library.ScanState
import io.github.ladysharkyshark.obelus.musicbrainz.GenreWorker
import io.github.ladysharkyshark.obelus.musicolet.MusicoletRow
import io.github.ladysharkyshark.obelus.obelus
import io.github.ladysharkyshark.obelus.playback.askToAddTile
import io.github.ladysharkyshark.obelus.visualizer.VisualizerSection
import kotlinx.coroutines.launch

@Composable
fun SettingsScreen(open: (Screen) -> Unit, back: () -> Unit) {
    Column {
        BackHeader(back, stringResource(R.string.settings))
        Column(Modifier.verticalScroll(rememberScrollState())) {
            LibrarySection(open)
            PlaylistsSection()
            PlaybackSection()
            GainSection()
            AppearanceSection()
            VisualizerSection()
            HistorySection(open)
            InterruptionsSection()
            InternetSection()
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
        SettingsChoice(R.string.joint_albums, app.settings.separateArtists, listOf(true, false)) {
            stringResource(if (it) R.string.joint_albums_each else R.string.joint_albums_together)
        }
        SettingsSwitch(
            R.string.genre_families,
            R.string.genre_families_summary,
            app.settings.genreFamilies,
        )
    }
}

@Composable
private fun PlaylistsSection() {
    val settings = LocalContext.current.obelus.settings
    SettingsSection(stringResource(R.string.playlists)) {
        SettingsSwitch(
            R.string.playlist_repeats,
            R.string.playlist_repeats_summary,
            settings.playlistRepeats,
        )
    }
}

@Composable
private fun PlaybackSection() {
    val app = LocalContext.current.obelus
    val settings = app.settings
    SettingsSection(stringResource(R.string.playback)) {
        SettingsChoice(R.string.search_tap, settings.searchTap, SearchTap.entries) {
            when (it) {
                SearchTap.PlaySong -> stringResource(R.string.search_tap_song)
                SearchTap.PlayAlbum -> stringResource(R.string.search_tap_album)
                SearchTap.AddToQueue -> stringResource(R.string.add_to_queue)
            }
        }
        SettingsChoice(R.string.shuffle, settings.shuffleUpcomingOnly, listOf(false, true)) {
            stringResource(if (it) R.string.shuffle_upcoming else R.string.shuffle_whole_queue)
        }
        val buttons by
            settings.outsideButtons.collectAsStateWithLifecycle(settings.outsideButtons.default)
        val titles =
            listOf(R.string.outside_button_1, R.string.outside_button_2, R.string.outside_button_3)
        buttons.forEachIndexed { place, button ->
            Choice(
                stringResource(titles[place]),
                button,
                OutsideButton.entries,
                {
                    when (it) {
                        OutsideButton.Shuffle -> stringResource(R.string.shuffle)
                        OutsideButton.Favorite -> stringResource(R.string.favorite)
                        OutsideButton.Repeat -> stringResource(R.string.repeat)
                        OutsideButton.None -> stringResource(R.string.nothing)
                    }
                },
            ) { choice ->
                val changed = buttons.toMutableList()
                // A button is only in one place, so they swap.
                val before = if (choice == OutsideButton.None) -1 else buttons.indexOf(choice)
                if (before >= 0) changed[before] = button
                changed[place] = choice
                app.scope.launch { settings.outsideButtons.set(changed) }
            }
        }
        Text(
            stringResource(R.string.outside_buttons_note),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = pagePadding, vertical = 4.dp),
        )
        SettingsRow(stringResource(R.string.add_tile), stringResource(R.string.add_tile_summary)) {
            askToAddTile(app)
        }
    }
}

@Composable
private fun AppearanceSection() {
    val settings = LocalContext.current.obelus.settings
    SettingsSection(stringResource(R.string.appearance)) {
        SettingsChoice(R.string.queue_position, settings.queuePosition, QueuePosition.entries) {
            when (it) {
                QueuePosition.Below -> stringResource(R.string.queue_position_below)
                QueuePosition.Right -> stringResource(R.string.queue_position_right)
            }
        }
        SettingsSwitch(R.string.queue_swipe, R.string.queue_swipe_summary, settings.queueSwipe)
        SettingsChoice(R.string.cover_tap, settings.coverTap, CoverTap.entries) {
            when (it) {
                CoverTap.Nothing -> stringResource(R.string.nothing)
                CoverTap.Lyrics -> stringResource(R.string.cover_tap_lyrics)
                CoverTap.Visualizer -> stringResource(R.string.cover_tap_visualizer)
            }
        }
        SettingsSwitch(R.string.pure_black, R.string.pure_black_summary, settings.pureBlack)
        SettingsSwitch(
            R.string.springy_motion,
            R.string.springy_motion_summary,
            settings.springyMotion,
        )
        SettingsChoice(R.string.lyrics_background, settings.lyricsColored, listOf(false, true)) {
            stringResource(
                if (it) R.string.lyrics_background_cover else R.string.lyrics_background_none
            )
        }
        SettingsSwitch(
            R.string.lyrics_keep_screen_on,
            R.string.lyrics_keep_screen_on_summary,
            settings.lyricsKeepScreenOn,
        )
    }
}

@Composable
private fun HistorySection(open: (Screen) -> Unit) {
    val settings = LocalContext.current.obelus.settings
    SettingsSection(stringResource(R.string.listening_history)) {
        SettingsChoice(R.string.play_rule, settings.playRule, PlayRule.entries) {
            when (it) {
                PlayRule.Started -> stringResource(R.string.play_rule_started)
                PlayRule.HalfOrThirtySeconds -> stringResource(R.string.play_rule_thirty_seconds)
                PlayRule.HalfOrFourMinutes -> stringResource(R.string.play_rule_four_minutes)
                PlayRule.Half -> stringResource(R.string.play_rule_half)
                PlayRule.NearlyAll -> stringResource(R.string.play_rule_nearly_all)
            }
        }
        SettingsChoice(
            R.string.forgotten_after,
            settings.forgottenMonths,
            listOf(1, 2, 3, 6, 12, 24),
        ) {
            pluralStringResource(R.plurals.months_without_play, it, it)
        }
        MusicoletRow { open(Screen.MusicoletImport) }
        BackupRows()
    }
}

@Composable
private fun InterruptionsSection() {
    val settings = LocalContext.current.obelus.settings
    val playAlongside by settings.playAlongside.collectAsStateWithLifecycle(false)
    val pauseWhenUnplugged by settings.pauseWhenUnplugged.collectAsStateWithLifecycle(true)
    val pauseWhenSilent by settings.pauseWhenSilent.collectAsStateWithLifecycle(false)
    SettingsSection(stringResource(R.string.interruptions)) {
        SettingsSwitch(
            R.string.play_alongside,
            R.string.play_alongside_summary,
            settings.playAlongside,
        )
        if (!playAlongside) {
            ResumeWithin(R.string.other_app_resume, settings.otherAppMinutes)
            SettingsChoice(R.string.short_sounds, settings.shortSounds, ShortSounds.entries) {
                when (it) {
                    ShortSounds.Lower -> stringResource(R.string.short_sounds_lower)
                    ShortSounds.Pause -> stringResource(R.string.short_sounds_pause)
                    ShortSounds.Ignore -> stringResource(R.string.short_sounds_ignore)
                }
            }
        }
        SettingsSwitch(
            R.string.resume_after_calls,
            R.string.resume_after_calls_summary,
            settings.resumeAfterCalls,
        )
        SettingsSwitch(
            R.string.pause_when_unplugged,
            R.string.pause_when_unplugged_summary,
            settings.pauseWhenUnplugged,
        )
        if (pauseWhenUnplugged) {
            ResumeWithin(R.string.unplugged_resume, settings.unpluggedMinutes)
        }
        SettingsSwitch(
            R.string.pause_when_silent,
            R.string.pause_when_silent_summary,
            settings.pauseWhenSilent,
        )
        if (pauseWhenSilent) {
            ResumeWithin(R.string.silence_resume, settings.silenceMinutes)
        }
    }
}

/** For how long after a pause the music may go on by itself. */
@Composable
private fun ResumeWithin(@StringRes title: Int, setting: Setting<Int>) {
    SettingsChoice(title, setting, listOf(0, 1, 5, 15, 30, 60)) {
        if (it == 0) stringResource(R.string.silence_resume_never)
        else pluralStringResource(R.plurals.silence_resume_within, it, it)
    }
}

@Composable
private fun InternetSection() {
    val app = LocalContext.current.obelus
    val settings = app.settings
    val internet by settings.internet.collectAsStateWithLifecycle(false)
    val findGenres by settings.findGenresOnline.collectAsStateWithLifecycle(false)
    val counts by remember { app.database.genres().counts() }.collectAsStateWithLifecycle(null)
    SettingsSection(stringResource(R.string.internet)) {
        SettingsSwitch(R.string.use_internet, R.string.use_internet_summary, settings.internet)
        if (internet) {
            SettingsSwitch(
                R.string.musicbrainz_genres,
                R.string.musicbrainz_genres_summary,
                settings.musicBrainzGenres,
            )
        }
        val current = counts
        if (findGenres && current != null && current.missing > 0) {
            SettingsRow(
                stringResource(R.string.look_up_genres_again),
                stringResource(
                    R.string.genre_lookup_counts,
                    current.missing,
                    current.checked,
                    current.found,
                ),
            ) {
                app.scope.launch {
                    app.database.genres().forgetFailures()
                    GenreWorker.schedule(app)
                }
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
fun SettingsSwitch(@StringRes title: Int, @StringRes summary: Int, setting: Setting<Boolean>) {
    val app = LocalContext.current.obelus
    val checked by setting.collectAsStateWithLifecycle(setting.default)
    ListItem(
        headlineContent = { Text(stringResource(title)) },
        supportingContent = { Text(stringResource(summary)) },
        trailingContent = { Switch(checked = checked, onCheckedChange = null) },
        modifier =
            Modifier.toggleable(checked, role = Role.Switch) { app.scope.launch { setting.set(it) } },
    )
}

@Composable
fun <T> SettingsChoice(
    @StringRes title: Int,
    setting: Setting<T>,
    options: List<T>,
    onChanged: () -> Unit = {},
    label: @Composable (T) -> String,
) {
    val app = LocalContext.current.obelus
    val current by setting.collectAsStateWithLifecycle(setting.default)
    Choice(stringResource(title), current, options, label) {
        app.scope.launch {
            setting.set(it)
            onChanged()
        }
    }
}

/** A row that opens a menu with [options]. */
@Composable
private fun <T> Choice(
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
