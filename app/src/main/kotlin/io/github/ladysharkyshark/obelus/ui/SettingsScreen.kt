package io.github.ladysharkyshark.obelus.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.ladysharkyshark.obelus.Level
import io.github.ladysharkyshark.obelus.R
import io.github.ladysharkyshark.obelus.library.searchable
import io.github.ladysharkyshark.obelus.obelus
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch

@Composable
fun SettingsScreen(open: (Screen) -> Unit, back: () -> Unit) {
    val app = LocalContext.current.obelus
    val scope = rememberCoroutineScope()
    val groups = remember { settingsGroups(app.settings, open) }
    // Both are null at first, because the page could only return to its old place if it was as
    // long.
    val level by app.settings.level.collectAsStateWithLifecycle(null)
    val withEffect by rememberRowsWithEffect(groups)

    Column {
        BackHeader(back, stringResource(R.string.settings)) {
            IconButton(onClick = { open(Screen.SettingsSearch) }) {
                Icon(painterResource(R.drawable.ic_search), stringResource(R.string.search))
            }
        }
        val shownLevel = level ?: return@Column
        val rowsWithEffect = withEffect ?: return@Column
        val scroll = rememberScrollState()
        Column(Modifier.verticalScroll(scroll).padding(bottom = pagePadding)) {
            LevelButtons(shownLevel) { app.scope.launch { app.settings.level.set(it) } }
            for (group in groups) {
                val rows = group.rows.filter { it in rowsWithEffect && it.level <= shownLevel }
                if (rows.isEmpty()) continue
                SettingsTitle(stringResource(group.title))
                for (row in rows) key(row.title) { row.content() }
            }
            val nextLevel = Level.entries.getOrNull(shownLevel.ordinal + 1)
            if (nextLevel != null) {
                val more = rowsWithEffect.count { it.level == nextLevel }
                TextButton(
                    onClick = {
                        app.scope.launch { app.settings.level.set(nextLevel) }
                        // The new rows are all over the page.
                        scope.launch { scroll.animateScrollTo(0) }
                    },
                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 8.dp),
                ) {
                    Text(
                        pluralStringResource(
                            R.plurals.more_settings,
                            more,
                            more,
                            stringResource(nextLevel.label),
                        )
                    )
                }
            }
        }
    }
}

/** The rows whose [Condition] is met, or null until that is known. */
@Composable
private fun rememberRowsWithEffect(groups: List<SettingsGroup>) =
    remember(groups) {
            val rows = groups.flatMap { it.rows }
            combine(rows.map { it.condition?.isMet ?: flowOf(true) }) { isMet ->
                rows.filterIndexedTo(mutableSetOf()) { index, _ -> isMet[index] }
            }
        }
        .collectAsStateWithLifecycle(null)

private val Level.label
    get() =
        when (this) {
            Level.Simple -> R.string.level_simple
            Level.Advanced -> R.string.level_advanced
            Level.Expert -> R.string.level_expert
        }

@Composable
private fun LevelButtons(selected: Level, onSelect: (Level) -> Unit) {
    SingleChoiceSegmentedButtonRow(
        Modifier.fillMaxWidth().padding(horizontal = pagePadding, vertical = 4.dp)
    ) {
        for (level in Level.entries) {
            SegmentedButton(
                selected = level == selected,
                onClick = { onSelect(level) },
                shape = SegmentedButtonDefaults.itemShape(level.ordinal, Level.entries.size),
                icon = {},
            ) {
                Text(stringResource(level.label))
            }
        }
    }
}

/** Finds the settings of all levels, which can be changed right in the results. */
@Composable
fun SettingsSearchScreen(open: (Screen) -> Unit, back: () -> Unit) {
    val app = LocalContext.current.obelus
    val resources = LocalResources.current
    var query by rememberSaveable { mutableStateOf("") }
    val groups = remember { settingsGroups(app.settings, open) }
    val withEffect by rememberRowsWithEffect(groups)
    val texts =
        remember(groups, resources) {
            groups
                .flatMap { group -> group.rows.map { group to it } }
                .associate { (group, row) ->
                    val names = listOf(row.title, group.title).map(resources::getString)
                    row to searchable((names + row.words(resources)).joinToString(" "))
                }
        }

    Column(Modifier.imePadding()) {
        SearchField(query, R.string.search_settings, onChange = { query = it }, back)
        val words = searchable(query).split(' ').filter { it.isNotEmpty() }
        if (words.isEmpty()) return@Column
        val rowsWithEffect = withEffect ?: return@Column
        val found = texts.filterValues { text -> words.all { it in text } }.keys
        if (found.isEmpty()) {
            EmptyPage(stringResource(R.string.nothing_found, query.trim()))
            return@Column
        }
        Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = pagePadding)) {
            for (group in groups) {
                val rows = group.rows.filter { it in found }
                if (rows.isEmpty()) continue
                SettingsTitle(stringResource(group.title))
                for (row in rows) {
                    key(row.title) {
                        row.content()
                        if (row !in rowsWithEffect) {
                            SettingsNote(row.condition!!.otherwise(resources))
                        }
                    }
                }
            }
        }
    }
}
