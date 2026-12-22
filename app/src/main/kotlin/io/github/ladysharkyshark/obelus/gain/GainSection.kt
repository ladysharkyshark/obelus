package io.github.ladysharkyshark.obelus.gain

import androidx.annotation.StringRes
import androidx.compose.material3.ListItem
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.ladysharkyshark.obelus.PREAMPS
import io.github.ladysharkyshark.obelus.R
import io.github.ladysharkyshark.obelus.Setting
import io.github.ladysharkyshark.obelus.Settings
import io.github.ladysharkyshark.obelus.core.GainMode
import io.github.ladysharkyshark.obelus.obelus
import io.github.ladysharkyshark.obelus.ui.Condition
import io.github.ladysharkyshark.obelus.ui.SettingsGroup
import io.github.ladysharkyshark.obelus.ui.SettingsRow
import io.github.ladysharkyshark.obelus.ui.choiceRow
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/** The volume leveling part of the settings page. */
fun gainGroup(settings: Settings): SettingsGroup {
    val leveling =
        Condition(settings.gainMode.map { it != GainMode.OFF }) {
            getString(R.string.no_effect_while_off, getString(R.string.gain_mode))
        }
    return SettingsGroup(
        R.string.gain_title,
        choiceRow(
            R.string.gain_mode,
            settings.gainMode,
            GainMode.entries,
            onChanged = LoudnessWorker::schedule,
        ) {
            getString(it.label)
        },
        SettingsRow(
            R.string.gain_preamp,
            settings.gainPreamp.level!!,
            settings.gainPreamp,
            label = { getString(R.string.gain_decibels, it) },
            condition = leveling,
        ) {
            Preamp(settings.gainPreamp)
        },
        choiceRow(
            R.string.gain_clipping,
            settings.gainPreservePeaks,
            listOf(false, true),
            leveling,
        ) {
            getString(if (it) R.string.gain_clipping_lower else R.string.gain_clipping_limit)
        },
        choiceRow(
            R.string.gain_measure,
            settings.gainMeasure,
            Measure.entries,
            leveling,
            onChanged = LoudnessWorker::schedule,
        ) {
            getString(it.label)
        },
    )
}

@Composable
private fun Preamp(setting: Setting<Float>) {
    val app = LocalContext.current.obelus
    val saved by setting.collectAsStateWithLifecycle(setting.default)
    // Follows the finger, and is only saved when it lets go.
    var preamp by remember(saved) { mutableFloatStateOf(saved) }
    val title = stringResource(R.string.gain_preamp)
    ListItem(
        headlineContent = { Text(title) },
        trailingContent = { Text(stringResource(R.string.gain_decibels, preamp)) },
        supportingContent = {
            Slider(
                value = preamp,
                onValueChange = { preamp = (it * 2).roundToInt() / 2f },
                onValueChangeFinished = { app.scope.launch { setting.set(preamp) } },
                valueRange = PREAMPS,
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
