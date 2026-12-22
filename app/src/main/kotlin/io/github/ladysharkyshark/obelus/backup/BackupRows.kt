package io.github.ladysharkyshark.obelus.backup

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.CreateDocument
import androidx.activity.result.contract.ActivityResultContracts.OpenDocument
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import io.github.ladysharkyshark.obelus.R
import io.github.ladysharkyshark.obelus.library.Merged
import io.github.ladysharkyshark.obelus.obelus
import io.github.ladysharkyshark.obelus.ui.SettingsRow
import java.io.FileNotFoundException
import java.io.IOException
import java.time.LocalDate
import kotlinx.coroutines.launch

/** The rows of the settings screen that back up and restore. They also show how that went. */
@Composable
fun BackupRows() {
    val app = LocalContext.current.obelus
    val resources = LocalResources.current
    fun amounts(plays: Int, favorites: Int, playlists: Int) =
        arrayOf(
            resources.getQuantityString(R.plurals.plays, plays, plays),
            resources.getQuantityString(R.plurals.favorites_count, favorites, favorites),
            resources.getQuantityString(R.plurals.playlists_count, playlists, playlists),
        )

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
                            *amounts(
                                backup.plays.size,
                                backup.favorites.size,
                                backup.playlists.size,
                            ),
                        )
                    } catch (_: IOException) {
                        resources.getString(R.string.back_up_failed)
                    }
            }
        }
    SettingsRow(
        stringResource(R.string.back_up),
        backedUp ?: stringResource(R.string.back_up_summary),
    ) {
        chooseTarget.launch("obelus-${LocalDate.now()}.json.gz")
    }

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
                        val new = app.backups.restore(input)
                        if (new == Merged(0, 0)) {
                            resources.getString(R.string.restored_nothing)
                        } else {
                            resources.getString(
                                R.string.restored,
                                *amounts(new.plays, new.favorites, new.playlists),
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
    SettingsRow(
        stringResource(R.string.restore),
        restored ?: stringResource(R.string.restore_summary),
    ) {
        // Not every file manager and cloud storage knows the type of the file.
        chooseBackup.launch(arrayOf("*/*"))
    }
}
