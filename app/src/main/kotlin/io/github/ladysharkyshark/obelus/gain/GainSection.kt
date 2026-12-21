package io.github.ladysharkyshark.obelus.gain

import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.ladysharkyshark.obelus.R
import io.github.ladysharkyshark.obelus.core.GainMode
import io.github.ladysharkyshark.obelus.core.GainSettings
import io.github.ladysharkyshark.obelus.obelus
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

private const val MAX_PREAMP = 12f

/** The volume leveling part of the settings screen. */
@Composable
fun GainSection(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val preferences = context.obelus.gainPreferences
    val loaded by preferences.settings.collectAsStateWithLifecycle(initialValue = null)
    val measure by preferences.measure.collectAsStateWithLifecycle(Measure.WHERE_NEEDED)
    val scope = rememberCoroutineScope()
    val settings = loaded ?: return

    Column(modifier) {
        Text(
            stringResource(R.string.gain_title),
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
        )
        Choice(R.string.gain_mode, settings.mode, GainMode.entries, GainMode::label) {
            scope.launch {
                preferences.setMode(it)
                LoudnessWorker.schedule(context)
            }
        }
        if (settings.mode == GainMode.OFF) return@Column
        Preamp(settings) { scope.launch { preferences.setPreamp(it) } }
        Choice(
            R.string.gain_clipping,
            settings.preservePeaks,
            listOf(false, true),
            { if (it) R.string.gain_clipping_lower else R.string.gain_clipping_limit },
        ) {
            scope.launch { preferences.setPreservePeaks(it) }
        }
        Choice(R.string.gain_measure, measure, Measure.entries, Measure::label) {
            scope.launch {
                preferences.setMeasure(it)
                LoudnessWorker.schedule(context)
            }
        }
    }
}

@Composable
private fun <T> Choice(
    @StringRes title: Int,
    current: T,
    options: List<T>,
    label: (T) -> Int,
    onChoose: (T) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    Box(Modifier.fillMaxWidth()) {
        ListItem(
            headlineContent = { Text(stringResource(title)) },
            supportingContent = { Text(stringResource(label(current))) },
            modifier = Modifier.clickable { open = true },
        )
        Box(Modifier.align(Alignment.BottomEnd)) {
            DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                for (option in options) {
                    DropdownMenuItem(
                        text = { Text(stringResource(label(option))) },
                        onClick = {
                            open = false
                            onChoose(option)
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun Preamp(settings: GainSettings, onChange: (Float) -> Unit) {
    // Follows the finger, and is only saved when it lets go.
    var preamp by remember(settings.preamp) { mutableFloatStateOf(settings.preamp) }
    val title = stringResource(R.string.gain_preamp)
    ListItem(
        headlineContent = { Text(title) },
        trailingContent = { Text(stringResource(R.string.gain_decibels, preamp)) },
        supportingContent = {
            Slider(
                value = preamp,
                onValueChange = { preamp = (it * 2).roundToInt() / 2f },
                onValueChangeFinished = { onChange(preamp) },
                valueRange = -MAX_PREAMP..MAX_PREAMP,
                modifier = Modifier.semantics { contentDescription = title },
            )
        },
    )
}

private val GainMode.label: Int
    @StringRes
    get() =
        when (this) {
            GainMode.OFF -> R.string.gain_mode_off
            GainMode.TRACK -> R.string.gain_mode_track
            GainMode.ALBUM -> R.string.gain_mode_album
            GainMode.AUTOMATIC -> R.string.gain_mode_automatic
        }

private val Measure.label: Int
    @StringRes
    get() =
        when (this) {
            Measure.WHERE_NEEDED -> R.string.gain_measure_where_needed
            Measure.EVERYTHING -> R.string.gain_measure_everything
            Measure.NOTHING_NEW -> R.string.gain_measure_nothing_new
        }
