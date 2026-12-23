package io.github.ladysharkyshark.obelus.backup

import android.content.Intent
import android.text.format.DateUtils
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.OpenDocumentTree
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.core.net.toUri
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.ladysharkyshark.obelus.AutoBackupPeriod
import io.github.ladysharkyshark.obelus.R
import io.github.ladysharkyshark.obelus.Settings
import io.github.ladysharkyshark.obelus.obelus
import io.github.ladysharkyshark.obelus.ui.Condition
import io.github.ladysharkyshark.obelus.ui.SettingsButton
import io.github.ladysharkyshark.obelus.ui.SettingsRow
import io.github.ladysharkyshark.obelus.ui.choiceRow
import io.github.ladysharkyshark.obelus.ui.switchRow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The rows of the settings page about automatic backups. */
fun autoBackupRows(settings: Settings): Array<SettingsRow<*>> {
    val whileOn =
        Condition(settings.autoBackup.map { it != AutoBackupPeriod.Never }) {
            getString(R.string.no_effect_while_off, getString(R.string.auto_backup))
        }
    return arrayOf(
        choiceRow(R.string.auto_backup, settings.autoBackup, AutoBackupPeriod.entries) {
            when (it) {
                AutoBackupPeriod.Never -> getString(R.string.off)
                AutoBackupPeriod.Daily -> getString(R.string.auto_backup_daily)
                AutoBackupPeriod.Weekly -> getString(R.string.auto_backup_weekly)
                AutoBackupPeriod.Monthly -> getString(R.string.auto_backup_monthly)
            }
        },
        SettingsRow(
            R.string.auto_backup_folder,
            settings.autoBackupFolder.level!!,
            settings.autoBackupFolder,
            words = { listOf(getString(R.string.auto_backup_folder_none)) },
            condition = whileOn,
        ) {
            FolderButton()
        },
        SettingsRow<Unit>(
            R.string.auto_backup_last,
            settings.autoBackup.level!!,
            condition =
                Condition(
                    combine(whileOn.isMet, settings.autoBackupFolder) { isOn, folder ->
                        isOn && folder != null
                    }
                ) {
                    getString(R.string.auto_backup_last_otherwise)
                },
        ) {
            LastBackupButton()
        },
        choiceRow(
            R.string.auto_backup_keep,
            settings.autoBackupKeep,
            listOf(1, 3, 5, 10, 30, 0),
            whileOn,
        ) {
            if (it == 0) getString(R.string.auto_backup_keep_all)
            else getQuantityString(R.plurals.auto_backup_keep_latest, it, it)
        },
        switchRow(
            R.string.auto_backup_charging,
            R.string.auto_backup_charging_summary,
            settings.autoBackupCharging,
            whileOn,
        ),
    )
}

@Composable
private fun FolderButton() {
    val app = LocalContext.current.obelus
    val setting = app.settings.autoBackupFolder
    val folder by setting.collectAsStateWithLifecycle(null)
    val name by
        produceState<String?>("", folder) {
            value =
                withContext(Dispatchers.IO) {
                    try {
                        folder?.let { app.contentResolver.displayName(folderDocument(it)) }
                    } catch (_: RuntimeException) {
                        // Such as a folder that is gone, or that we may no longer use.
                        null
                    }
                }
        }
    val chooseFolder =
        rememberLauncherForActivityResult(OpenDocumentTree()) { uri ->
            if (uri == null) return@rememberLauncherForActivityResult
            val access =
                Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            app.contentResolver.takePersistableUriPermission(uri, access)
            app.scope.launch {
                val old = setting.first()?.toUri()
                setting.set(uri.toString())
                val resolver = app.contentResolver
                if (old != uri && resolver.persistedUriPermissions.any { it.uri == old }) {
                    resolver.releasePersistableUriPermission(old!!, access)
                }
                // Shows at once whether it works.
                app.autoBackup.run()
            }
        }
    SettingsButton(
        stringResource(R.string.auto_backup_folder),
        when {
            folder == null -> stringResource(R.string.auto_backup_folder_none)
            name == null -> stringResource(R.string.auto_backup_folder_lost)
            else -> stringResource(R.string.auto_backup_folder_summary, name.orEmpty())
        },
    ) {
        chooseFolder.launch(folder?.let(::folderDocument))
    }
}

/** Also makes one when it is tapped. */
@Composable
private fun LastBackupButton() {
    val context = LocalContext.current
    val app = context.obelus
    val state by app.autoBackup.state.data.collectAsStateWithLifecycle(null)
    fun format(time: Long) =
        DateUtils.formatDateTime(
            context,
            time,
            DateUtils.FORMAT_SHOW_DATE or
                DateUtils.FORMAT_SHOW_TIME or
                DateUtils.FORMAT_ABBREV_ALL,
        )
    val last = state
    val saved = last?.savedAt
    val checked = last?.checkedAt
    val failed = last?.failedAt
    SettingsButton(
        stringResource(R.string.auto_backup_last),
        when {
            last == null -> ""
            failed != null -> stringResource(R.string.auto_backup_failed, format(failed))
            saved == null || checked == null -> stringResource(R.string.auto_backup_none)
            checked > saved ->
                stringResource(R.string.auto_backup_unchanged, format(saved), format(checked))
            else -> stringResource(R.string.auto_backup_saved, format(saved))
        },
    ) {
        app.scope.launch { app.autoBackup.run() }
    }
}
