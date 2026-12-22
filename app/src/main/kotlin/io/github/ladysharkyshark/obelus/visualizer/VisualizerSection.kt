package io.github.ladysharkyshark.obelus.visualizer

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.ListItem
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.ladysharkyshark.obelus.R
import io.github.ladysharkyshark.obelus.Setting
import io.github.ladysharkyshark.obelus.Settings
import io.github.ladysharkyshark.obelus.VISUALIZER_DELAYS
import io.github.ladysharkyshark.obelus.VISUALIZER_FRAME_RATES
import io.github.ladysharkyshark.obelus.Visualizer
import io.github.ladysharkyshark.obelus.obelus
import io.github.ladysharkyshark.obelus.ui.SettingsGroup
import io.github.ladysharkyshark.obelus.ui.SettingsRow
import io.github.ladysharkyshark.obelus.ui.choiceRow
import io.github.ladysharkyshark.obelus.ui.switchRow
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

private const val DELAY_STEP = 10

fun visualizerGroup(settings: Settings) =
    SettingsGroup(
        R.string.visualizer,
        choiceRow(R.string.visualizer_choice, settings.visualizer, Visualizer.entries) {
            getString(it.label)
        },
        choiceRow(
            R.string.visualizer_frame_rate,
            settings.visualizerFrameRate,
            VISUALIZER_FRAME_RATES,
        ) {
            getString(R.string.visualizer_frame_rate_value, it)
        },
        SettingsRow(
            R.string.visualizer_delay,
            settings.visualizerDelay.level!!,
            settings.visualizerDelay,
            label = { getString(R.string.visualizer_delay_ms, it) },
            words = { listOf(getString(R.string.visualizer_delay_note)) },
        ) {
            Delay(settings.visualizerDelay)
        },
        switchRow(
            R.string.visualizer_keep_screen_on,
            R.string.visualizer_keep_screen_on_summary,
            settings.visualizerKeepScreenOn,
        ),
    )

@Composable
private fun Delay(setting: Setting<Int>) {
    val app = LocalContext.current.obelus
    val saved by setting.collectAsStateWithLifecycle(setting.default)
    // Follows the finger, and is only saved when it lets go.
    var delay by remember(saved) { mutableIntStateOf(saved) }
    val title = stringResource(R.string.visualizer_delay)
    ListItem(
        headlineContent = { Text(title) },
        trailingContent = { Text(stringResource(R.string.visualizer_delay_ms, delay)) },
        supportingContent = {
            Column {
                Text(stringResource(R.string.visualizer_delay_note))
                Slider(
                    value = delay.toFloat(),
                    onValueChange = { delay = (it / DELAY_STEP).roundToInt() * DELAY_STEP },
                    onValueChangeFinished = { app.scope.launch { setting.set(delay) } },
                    valueRange =
                        VISUALIZER_DELAYS.first.toFloat()..VISUALIZER_DELAYS.last.toFloat(),
                    modifier = Modifier.semantics { contentDescription = title },
                )
            }
        },
    )
}

val Visualizer.label: Int
    @StringRes
    get() =
        when (this) {
            Visualizer.LivingCover -> R.string.visualizer_living_cover
            Visualizer.Ribbons -> R.string.visualizer_ribbons
            Visualizer.Scope -> R.string.visualizer_scope
            Visualizer.Ink -> R.string.visualizer_ink
            Visualizer.Halftone -> R.string.visualizer_halftone
        }
