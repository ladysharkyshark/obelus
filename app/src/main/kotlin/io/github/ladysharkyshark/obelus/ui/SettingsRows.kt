package io.github.ladysharkyshark.obelus.ui

import android.content.Context
import android.content.res.Resources
import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.ladysharkyshark.obelus.Change
import io.github.ladysharkyshark.obelus.Level
import io.github.ladysharkyshark.obelus.R
import io.github.ladysharkyshark.obelus.Setting
import io.github.ladysharkyshark.obelus.obelus
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch

/** Rows of the settings page under a common title. */
class SettingsGroup(@StringRes val title: Int, val rows: List<SettingsRow<*>>) {
    constructor(@StringRes title: Int, vararg rows: SettingsRow<*>) : this(title, rows.asList())
}

/** A row of the settings page, with what its levels, its search and resetting need to know. */
class SettingsRow<T>(
    @StringRes val title: Int,
    /** The first level that shows it. */
    val level: Level,
    /** Null if it does something instead of changing a setting. */
    val setting: Setting<T>? = null,
    /** Describes a value of [setting]. */
    val label: Resources.(T) -> String = { "" },
    /** What else it says, for the search. */
    val words: Resources.() -> List<String> = { emptyList() },
    val condition: Condition? = null,
    /** To be called after changing [setting]. */
    val onChanged: (Context) -> Unit = {},
    val content: @Composable () -> Unit,
)

/** Rows without an effect are hidden, but the search still finds them and says [otherwise]. */
class Condition(val isMet: Flow<Boolean>, val otherwise: Resources.() -> String)

/** Describes what [change] does, for the row that belongs to it. */
@Suppress("UNCHECKED_CAST") // The change is one of the row's own setting.
fun <T> SettingsRow<T>.describe(resources: Resources, change: Change<*>): String {
    change as Change<T>
    return resources.getString(
        R.string.setting_change,
        resources.label(change.from),
        resources.label(change.to),
    )
}

fun switchRow(
    @StringRes title: Int,
    @StringRes summary: Int,
    setting: Setting<Boolean>,
    condition: Condition? = null,
) =
    SettingsRow(
        title = title,
        level = setting.level!!,
        setting = setting,
        label = { getString(if (it) R.string.on else R.string.off) },
        words = { listOf(getString(summary)) },
        condition = condition,
    ) {
        val app = LocalContext.current.obelus
        val checked by setting.collectAsStateWithLifecycle(setting.default)
        ListItem(
            headlineContent = { Text(stringResource(title)) },
            supportingContent = { Text(stringResource(summary)) },
            trailingContent = { Switch(checked = checked, onCheckedChange = null) },
            modifier =
                Modifier.toggleable(checked, role = Role.Switch) {
                    app.scope.launch { setting.set(it) }
                },
        )
    }

/** A row that opens a menu with [options]. */
fun <T> choiceRow(
    @StringRes title: Int,
    setting: Setting<T>,
    options: List<T>,
    condition: Condition? = null,
    onChanged: (Context) -> Unit = {},
    label: Resources.(T) -> String,
) =
    SettingsRow(
        title = title,
        level = setting.level!!,
        setting = setting,
        label = label,
        words = { options.map { label(it) } },
        condition = condition,
        onChanged = onChanged,
    ) {
        val app = LocalContext.current.obelus
        val current by setting.collectAsStateWithLifecycle(setting.default)
        Choice(stringResource(title), current, options, label) {
            app.scope.launch {
                setting.set(it)
                onChanged(app)
            }
        }
    }

@Composable
fun SettingsTitle(title: String) {
    Text(
        title,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = pagePadding, top = 16.dp, bottom = 4.dp),
    )
}

@Composable
fun SettingsNote(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = pagePadding, vertical = 4.dp),
    )
}

@Composable
fun SettingsButton(title: String, summary: String, onClick: () -> Unit) {
    ListItem(
        headlineContent = { Text(title) },
        supportingContent = { Text(summary) },
        modifier = Modifier.clickable(onClick = onClick),
    )
}

/** Opens a menu with [options]. */
@Composable
fun <T> Choice(
    title: String,
    current: T,
    options: List<T>,
    label: Resources.(T) -> String,
    onChoose: (T) -> Unit,
) {
    val resources = LocalResources.current
    var isOpen by remember { mutableStateOf(false) }
    Box(Modifier.fillMaxWidth()) {
        SettingsButton(title, resources.label(current)) { isOpen = true }
        Box(Modifier.align(Alignment.BottomEnd)) {
            DropdownMenu(
                expanded = isOpen,
                onDismissRequest = { isOpen = false },
                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            ) {
                for (option in options) {
                    DropdownMenuItem(
                        text = { Text(resources.label(option)) },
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
