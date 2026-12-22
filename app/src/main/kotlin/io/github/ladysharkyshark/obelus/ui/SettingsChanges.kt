package io.github.ladysharkyshark.obelus.ui

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableStateSetOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.ladysharkyshark.obelus.Change
import io.github.ladysharkyshark.obelus.R
import io.github.ladysharkyshark.obelus.obelus
import kotlinx.coroutines.launch

/** Lets the user pick from [changes] to settings, and then makes the picked ones. */
@Composable
fun SettingsChangesDialog(
    @StringRes title: Int,
    @StringRes button: Int,
    @StringRes dismiss: Int,
    changes: List<Change<*>>,
    close: () -> Unit,
) {
    val app = LocalContext.current.obelus
    val resources = LocalResources.current
    val groups = remember { settingsGroups(app.settings, open = {}) }
    val left = remember { mutableStateSetOf<String>() }

    AlertDialog(
        onDismissRequest = close,
        title = { Text(stringResource(title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                for (group in groups) {
                    val rows =
                        group.rows.mapNotNull { row ->
                            changes.find { it.setting == row.setting }?.let { row to it }
                        }
                    if (rows.isEmpty()) continue
                    Text(
                        stringResource(group.title),
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(top = 8.dp),
                    )
                    for ((row, change) in rows) {
                        val name = change.setting.name
                        ChangeRow(
                            stringResource(row.title),
                            row.describe(resources, change),
                            isPicked = name !in left,
                        ) {
                            if (it) left -= name else left += name
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    close()
                    val picked = changes.filter { it.setting.name !in left }
                    app.scope.launch {
                        app.settings.apply(picked)
                        val settings = picked.map { it.setting }
                        for (row in groups.flatMap { it.rows }) {
                            if (row.setting in settings) row.onChanged(app)
                        }
                    }
                },
                enabled = changes.any { it.setting.name !in left },
            ) {
                Text(stringResource(button))
            }
        },
        dismissButton = { TextButton(onClick = close) { Text(stringResource(dismiss)) } },
    )
}

@Composable
private fun ChangeRow(
    title: String,
    description: String,
    isPicked: Boolean,
    onPick: (Boolean) -> Unit,
) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
        modifier =
            Modifier.fillMaxWidth()
                .toggleable(isPicked, role = Role.Checkbox, onValueChange = onPick)
                .padding(vertical = 8.dp),
    ) {
        Checkbox(checked = isPicked, onCheckedChange = null)
        Column {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(description, style = MaterialTheme.typography.bodyMedium)
        }
    }
}

@Composable
fun ResetButton() {
    val app = LocalContext.current.obelus
    val changes by app.settings.changesToDefaults.collectAsStateWithLifecycle(emptyList())
    var isOpen by rememberSaveable { mutableStateOf(false) }
    SettingsButton(
        stringResource(R.string.reset),
        if (changes.isEmpty()) stringResource(R.string.reset_nothing)
        else pluralStringResource(R.plurals.reset_summary, changes.size, changes.size),
    ) {
        isOpen = changes.isNotEmpty()
    }
    if (isOpen && changes.isNotEmpty()) {
        SettingsChangesDialog(
            R.string.reset_title,
            R.string.reset_button,
            R.string.cancel,
            changes,
        ) {
            isOpen = false
        }
    }
}
