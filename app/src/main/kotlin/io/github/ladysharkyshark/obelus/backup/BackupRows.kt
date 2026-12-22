package io.github.ladysharkyshark.obelus.backup

import android.content.res.Resources
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.CreateDocument
import androidx.activity.result.contract.ActivityResultContracts.OpenDocument
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import io.github.ladysharkyshark.obelus.Change
import io.github.ladysharkyshark.obelus.R
import io.github.ladysharkyshark.obelus.library.Merged
import io.github.ladysharkyshark.obelus.obelus
import io.github.ladysharkyshark.obelus.ui.SettingsButton
import io.github.ladysharkyshark.obelus.ui.SettingsChangesDialog
import java.io.FileNotFoundException
import java.io.IOException
import java.time.LocalDate
import kotlinx.coroutines.launch

private fun Resources.amounts(plays: Int, favorites: Int, playlists: Int) =
    arrayOf(
        getQuantityString(R.plurals.plays, plays, plays),
        getQuantityString(R.plurals.favorites_count, favorites, favorites),
        getQuantityString(R.plurals.playlists_count, playlists, playlists),
    )

/** Also shows how it went. */
@Composable
fun BackUpButton() {
    val app = LocalContext.current.obelus
    val resources = LocalResources.current
    var backedUp by rememberSaveable { mutableStateOf<String?>(null) }
    val chooseTarget =
        rememberLauncherForActivityResult(CreateDocument("application/gzip")) { uri ->
            if (uri == null) return@rememberLauncherForActivityResult
            app.scope.launch {
                backedUp =
                    try {
                        // "t" because the file can be an older backup that is longer.
                        val output =
                            app.contentResolver.openOutputStream(uri, "wt")
                                ?: throw FileNotFoundException()
                        val backup = app.backups.write(output)
                        resources.getString(
                            R.string.backed_up,
                            *resources.amounts(
                                backup.playCount,
                                backup.favorites.size,
                                backup.playlists.size,
                            ),
                        )
                    } catch (_: IOException) {
                        resources.getString(R.string.back_up_failed)
                    }
            }
        }
    SettingsButton(
        stringResource(R.string.back_up),
        backedUp ?: stringResource(R.string.back_up_summary),
    ) {
        chooseTarget.launch("obelus-${LocalDate.now()}.json.gz")
    }
}

/** Also shows how it went, and offers the settings from the backup if they are different ones. */
@Composable
fun RestoreButton() {
    val app = LocalContext.current.obelus
    val resources = LocalResources.current
    var changes by remember { mutableStateOf(emptyList<Change<*>>()) }
    var restored by rememberSaveable { mutableStateOf<String?>(null) }
    val chooseBackup =
        rememberLauncherForActivityResult(OpenDocument()) { uri ->
            if (uri == null) return@rememberLauncherForActivityResult
            app.scope.launch {
                restored =
                    try {
                        val input =
                            app.contentResolver.openInputStream(uri)
                                ?: throw FileNotFoundException()
                        val (new, settings) = app.backups.restore(input)
                        changes = app.settings.changesTo(settings)
                        if (new == Merged(0, 0)) {
                            resources.getString(R.string.restored_nothing)
                        } else {
                            resources.getString(
                                R.string.restored,
                                *resources.amounts(new.plays, new.favorites, new.playlists),
                            )
                        }
                    } catch (_: NewerBackupException) {
                        resources.getString(R.string.restore_newer)
                    } catch (_: IOException) {
                        resources.getString(R.string.restore_failed)
                    } catch (_: IllegalArgumentException) {
                        resources.getString(R.string.restore_failed)
                    }
            }
        }
    SettingsButton(
        stringResource(R.string.restore),
        restored ?: stringResource(R.string.restore_summary),
    ) {
        // Not every file manager and cloud storage knows the type of the file.
        chooseBackup.launch(arrayOf("*/*"))
    }
    if (changes.isNotEmpty()) {
        SettingsChangesDialog(
            R.string.restore_settings_title,
            R.string.restore_settings_button,
            R.string.restore_settings_dismiss,
            changes,
        ) {
            changes = emptyList()
        }
    }
}
