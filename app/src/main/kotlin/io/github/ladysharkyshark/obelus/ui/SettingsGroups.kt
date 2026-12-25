package io.github.ladysharkyshark.obelus.ui

import android.content.res.Resources
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.ladysharkyshark.obelus.CoverTap
import io.github.ladysharkyshark.obelus.Level
import io.github.ladysharkyshark.obelus.OutsideButton
import io.github.ladysharkyshark.obelus.PlayRule
import io.github.ladysharkyshark.obelus.QueuePosition
import io.github.ladysharkyshark.obelus.R
import io.github.ladysharkyshark.obelus.SearchTap
import io.github.ladysharkyshark.obelus.Setting
import io.github.ladysharkyshark.obelus.Settings
import io.github.ladysharkyshark.obelus.ShortSounds
import io.github.ladysharkyshark.obelus.backup.BackUpButton
import io.github.ladysharkyshark.obelus.backup.RestoreButton
import io.github.ladysharkyshark.obelus.backup.autoBackupRows
import io.github.ladysharkyshark.obelus.discord.discordAppRow
import io.github.ladysharkyshark.obelus.gain.gainGroup
import io.github.ladysharkyshark.obelus.library.ScanState
import io.github.ladysharkyshark.obelus.listenbrainz.listenBrainzRows
import io.github.ladysharkyshark.obelus.musicbrainz.GenreWorker
import io.github.ladysharkyshark.obelus.musicolet.MusicoletButton
import io.github.ladysharkyshark.obelus.obelus
import io.github.ladysharkyshark.obelus.playback.askToAddTile
import io.github.ladysharkyshark.obelus.visualizer.visualizerGroup
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/** Everything on the settings page, in its order. A test fails if a setting is missing. */
fun settingsGroups(settings: Settings, open: (Screen) -> Unit): List<SettingsGroup> =
    listOf(
        libraryGroup(settings, open),
        SettingsGroup(
            R.string.playlists,
            switchRow(
                R.string.playlist_repeats,
                R.string.playlist_repeats_summary,
                settings.playlistRepeats,
            ),
        ),
        playbackGroup(settings),
        gainGroup(settings),
        appearanceGroup(settings),
        visualizerGroup(settings),
        historyGroup(settings, open),
        interruptionsGroup(settings),
        internetGroup(settings),
        SettingsGroup(
            R.string.backup_and_reset,
            SettingsRow<Unit>(
                R.string.back_up,
                Level.Simple,
                words = { listOf(getString(R.string.back_up_summary)) },
            ) {
                BackUpButton()
            },
            SettingsRow<Unit>(
                R.string.restore,
                Level.Simple,
                words = { listOf(getString(R.string.restore_summary)) },
            ) {
                RestoreButton()
            },
            *autoBackupRows(settings),
            SettingsRow<Unit>(R.string.reset, Level.Simple) { ResetButton() },
        ),
        SettingsGroup(
            R.string.about,
            SettingsRow<Unit>(
                R.string.licenses,
                Level.Simple,
                words = { listOf(getString(R.string.licenses_summary)) },
            ) {
                SettingsButton(
                    stringResource(R.string.licenses),
                    stringResource(R.string.licenses_summary),
                ) {
                    open(Screen.Licenses)
                }
            },
            SettingsRow<Unit>(
                R.string.log,
                Level.Simple,
                words = { listOf(getString(R.string.log_summary)) },
            ) {
                SettingsButton(stringResource(R.string.log), stringResource(R.string.log_summary)) {
                    open(Screen.Log)
                }
            },
        ),
    )

private fun libraryGroup(settings: Settings, open: (Screen) -> Unit) =
    SettingsGroup(
        R.string.library,
        SettingsRow(R.string.music_folder, Level.Simple, settings.libraryFolder) {
            val folder by settings.libraryFolder.collectAsStateWithLifecycle(null)
            SettingsButton(
                stringResource(R.string.music_folder),
                folder.orEmpty(),
                rememberFolderChooser(),
            )
        },
        SettingsRow<Unit>(R.string.rescan, Level.Simple) { RescanButton() },
        SettingsRow<Unit>(R.string.scan_report, Level.Simple) {
            val app = LocalContext.current.obelus
            val findings by remember {
                app.database.library().findings()
            }
                .collectAsStateWithLifecycle(emptyList())
            SettingsButton(
                stringResource(R.string.scan_report),
                pluralStringResource(R.plurals.scan_report_summary, findings.size, findings.size),
            ) {
                open(Screen.ScanReport)
            }
        },
        choiceRow(R.string.joint_albums, settings.separateArtists, listOf(true, false)) {
            getString(if (it) R.string.joint_albums_each else R.string.joint_albums_together)
        },
        choiceRow(R.string.artist_order, settings.artistSortNames, listOf(false, true)) {
            getString(if (it) R.string.artist_order_sort_name else R.string.artist_order_name)
        },
        switchRow(
            R.string.genre_families,
            R.string.genre_families_summary,
            settings.genreFamilies,
        ),
    )

@Composable
private fun RescanButton() {
    val app = LocalContext.current.obelus
    val folder by app.settings.libraryFolder.collectAsStateWithLifecycle(null)
    val scan by app.scanner.state.collectAsStateWithLifecycle()
    SettingsButton(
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
}

private fun playbackGroup(settings: Settings) =
    SettingsGroup(
        R.string.playback,
        choiceRow(R.string.search_tap, settings.searchTap, SearchTap.entries) {
            when (it) {
                SearchTap.PlaySong -> getString(R.string.search_tap_song)
                SearchTap.PlayAlbum -> getString(R.string.search_tap_album)
                SearchTap.AddToQueue -> getString(R.string.add_to_queue)
            }
        },
        choiceRow(R.string.shuffle, settings.shuffleUpcomingOnly, listOf(false, true)) {
            getString(if (it) R.string.shuffle_upcoming else R.string.shuffle_whole_queue)
        },
        SettingsRow(
            R.string.outside_buttons,
            settings.outsideButtons.level!!,
            settings.outsideButtons,
            label = { buttons -> buttons.joinToString { label(it) } },
            words = {
                OutsideButton.entries.map { label(it) } + getString(R.string.outside_buttons_note)
            },
        ) {
            OutsideButtons(settings.outsideButtons)
        },
        SettingsRow<Unit>(
            R.string.add_tile,
            Level.Simple,
            words = { listOf(getString(R.string.add_tile_summary)) },
        ) {
            val app = LocalContext.current.obelus
            SettingsButton(
                stringResource(R.string.add_tile),
                stringResource(R.string.add_tile_summary),
            ) {
                askToAddTile(app)
            }
        },
    )

private fun Resources.label(button: OutsideButton) =
    getString(
        when (button) {
            OutsideButton.Shuffle -> R.string.shuffle
            OutsideButton.Favorite -> R.string.favorite
            OutsideButton.Repeat -> R.string.repeat
            OutsideButton.Stop -> R.string.stop
            OutsideButton.None -> R.string.nothing
        }
    )

@Composable
private fun OutsideButtons(setting: Setting<List<OutsideButton>>) {
    val app = LocalContext.current.obelus
    val buttons by setting.collectAsStateWithLifecycle(setting.default)
    val titles =
        listOf(R.string.outside_button_1, R.string.outside_button_2, R.string.outside_button_3)
    buttons.forEachIndexed { place, button ->
        Choice(stringResource(titles[place]), button, OutsideButton.entries, { label(it) }) { choice
            ->
            val changed = buttons.toMutableList()
            // A button is only in one place, so they swap.
            val before = if (choice == OutsideButton.None) -1 else buttons.indexOf(choice)
            if (before >= 0) changed[before] = button
            changed[place] = choice
            app.scope.launch { setting.set(changed) }
        }
    }
    SettingsNote(stringResource(R.string.outside_buttons_note))
}

private fun appearanceGroup(settings: Settings) =
    SettingsGroup(
        R.string.appearance,
        choiceRow(R.string.queue_position, settings.queuePosition, QueuePosition.entries) {
            when (it) {
                QueuePosition.Below -> getString(R.string.queue_position_below)
                QueuePosition.Right -> getString(R.string.queue_position_right)
            }
        },
        switchRow(R.string.queue_swipe, R.string.queue_swipe_summary, settings.queueSwipe),
        switchRow(
            R.string.player_swipe_down,
            R.string.player_swipe_down_summary,
            settings.playerSwipeDown,
        ),
        choiceRow(R.string.cover_tap, settings.coverTap, CoverTap.entries) {
            when (it) {
                CoverTap.Nothing -> getString(R.string.nothing)
                CoverTap.Lyrics -> getString(R.string.cover_tap_lyrics)
                CoverTap.Visualizer -> getString(R.string.cover_tap_visualizer)
            }
        },
        switchRow(R.string.pure_black, R.string.pure_black_summary, settings.pureBlack),
        switchRow(R.string.springy_motion, R.string.springy_motion_summary, settings.springyMotion),
        choiceRow(R.string.lyrics_background, settings.lyricsColored, listOf(false, true)) {
            getString(if (it) R.string.lyrics_background_cover else R.string.lyrics_background_none)
        },
        switchRow(
            R.string.lyrics_keep_screen_on,
            R.string.lyrics_keep_screen_on_summary,
            settings.lyricsKeepScreenOn,
        ),
    )

private fun historyGroup(settings: Settings, open: (Screen) -> Unit) =
    SettingsGroup(
        R.string.listening_history,
        choiceRow(R.string.play_rule, settings.playRule, PlayRule.entries) {
            when (it) {
                PlayRule.Started -> getString(R.string.play_rule_started)
                PlayRule.HalfOrThirtySeconds -> getString(R.string.play_rule_thirty_seconds)
                PlayRule.HalfOrFourMinutes -> getString(R.string.play_rule_four_minutes)
                PlayRule.Half -> getString(R.string.play_rule_half)
                PlayRule.NearlyAll -> getString(R.string.play_rule_nearly_all)
            }
        },
        switchRow(R.string.count_asleep, R.string.count_asleep_summary, settings.countAsleep),
        choiceRow(
            R.string.forgotten_after,
            settings.forgottenMonths,
            listOf(1, 2, 3, 6, 12, 24),
        ) {
            getQuantityString(R.plurals.months_without_play, it, it)
        },
        SettingsRow<Unit>(
            R.string.musicolet_import,
            Level.Simple,
            words = { listOf(getString(R.string.musicolet_summary)) },
        ) {
            MusicoletButton { open(Screen.MusicoletImport) }
        },
    )

private fun interruptionsGroup(settings: Settings): SettingsGroup {
    val aloneOnly =
        Condition(settings.playAlongside.map { !it }) {
            getString(R.string.no_effect_while_on, getString(R.string.play_alongside))
        }
    return SettingsGroup(
        R.string.interruptions,
        switchRow(R.string.play_alongside, R.string.play_alongside_summary, settings.playAlongside),
        resumeRow(R.string.other_app_resume, settings.otherAppMinutes, aloneOnly),
        choiceRow(R.string.short_sounds, settings.shortSounds, ShortSounds.entries, aloneOnly) {
            when (it) {
                ShortSounds.Lower -> getString(R.string.short_sounds_lower)
                ShortSounds.Pause -> getString(R.string.short_sounds_pause)
                ShortSounds.Ignore -> getString(R.string.short_sounds_ignore)
            }
        },
        switchRow(
            R.string.resume_after_calls,
            R.string.resume_after_calls_summary,
            settings.resumeAfterCalls,
        ),
        switchRow(
            R.string.pause_when_unplugged,
            R.string.pause_when_unplugged_summary,
            settings.pauseWhenUnplugged,
        ),
        resumeRow(
            R.string.unplugged_resume,
            settings.unpluggedMinutes,
            Condition(settings.pauseWhenUnplugged) {
                getString(R.string.no_effect_while_off, getString(R.string.pause_when_unplugged))
            },
        ),
        switchRow(
            R.string.pause_when_silent,
            R.string.pause_when_silent_summary,
            settings.pauseWhenSilent,
        ),
        resumeRow(
            R.string.silence_resume,
            settings.silenceMinutes,
            Condition(settings.pauseWhenSilent) {
                getString(R.string.no_effect_while_off, getString(R.string.pause_when_silent))
            },
        ),
    )
}

private fun internetGroup(settings: Settings) =
    SettingsGroup(
        R.string.internet,
        switchRow(R.string.use_internet, R.string.use_internet_summary, settings.internet),
        switchRow(
            R.string.musicbrainz_genres,
            R.string.musicbrainz_genres_summary,
            settings.musicBrainzGenres,
            Condition(settings.internet) {
                getString(R.string.no_effect_while_off, getString(R.string.use_internet))
            },
        ),
        SettingsRow<Unit>(
            R.string.look_up_genres_again,
            Level.Advanced,
            condition =
                Condition(settings.findGenresOnline) {
                    getString(
                        R.string.no_effect_while_either_off,
                        getString(R.string.use_internet),
                        getString(R.string.musicbrainz_genres),
                    )
                },
        ) {
            LookUpGenresAgainButton()
        },
        switchRow(
            R.string.streaming_links,
            R.string.streaming_links_summary,
            settings.streamingLinks,
            Condition(settings.internet) {
                getString(R.string.no_effect_while_off, getString(R.string.use_internet))
            },
        ),
        switchRow(
            R.string.deezer_links,
            R.string.deezer_links_summary,
            settings.deezerLinks,
            Condition(settings.findLinksOnline) {
                getString(
                    R.string.no_effect_while_either_off,
                    getString(R.string.use_internet),
                    getString(R.string.streaming_links),
                )
            },
        ),
        switchRow(
            R.string.apple_links,
            R.string.apple_links_summary,
            settings.appleLinks,
            Condition(settings.findLinksOnline) {
                getString(
                    R.string.no_effect_while_either_off,
                    getString(R.string.use_internet),
                    getString(R.string.streaming_links),
                )
            },
        ),
        switchRow(R.string.popular_songs, R.string.popular_songs_summary, settings.popularSongs),
        *listenBrainzRows(settings),
        switchRow(
            R.string.discord_presence,
            R.string.discord_presence_summary,
            settings.discordPresence,
            Condition(settings.internet) {
                getString(R.string.no_effect_while_off, getString(R.string.use_internet))
            },
        ),
        discordAppRow(settings),
    )

@Composable
private fun LookUpGenresAgainButton() {
    val app = LocalContext.current.obelus
    val counts by remember { app.database.genres().counts() }.collectAsStateWithLifecycle(null)
    SettingsButton(
        stringResource(R.string.look_up_genres_again),
        counts?.let {
            stringResource(R.string.genre_lookup_counts, it.missing, it.checked, it.found)
        } ?: "",
    ) {
        app.scope.launch {
            app.database.genres().forgetFailures()
            GenreWorker.schedule(app)
        }
    }
}

/** For how long after a pause the music may go on by itself. */
private fun resumeRow(@StringRes title: Int, setting: Setting<Int>, condition: Condition) =
    choiceRow(title, setting, listOf(0, 1, 5, 15, 30, 60), condition) {
        if (it == 0) getString(R.string.silence_resume_never)
        else getQuantityString(R.plurals.silence_resume_within, it, it)
    }
