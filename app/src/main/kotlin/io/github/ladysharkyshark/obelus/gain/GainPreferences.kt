package io.github.ladysharkyshark.obelus.gain

import android.content.Context
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import io.github.ladysharkyshark.obelus.core.GainMode
import io.github.ladysharkyshark.obelus.core.GainSettings
import io.github.ladysharkyshark.obelus.dataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/** Which songs to measure, rather than rely on the gain in their tags. */
enum class Measure {
    /** Songs whose gain is missing or can't be trusted. */
    WHERE_NEEDED,
    EVERYTHING,
    /** Use what has been measured already, but don't measure anything more. */
    NOTHING_NEW,
}

private val MODE = stringPreferencesKey("gain_mode")
private val PREAMP = floatPreferencesKey("gain_preamp")
private val PRESERVE_PEAKS = booleanPreferencesKey("gain_preserve_peaks")
private val MEASURE = stringPreferencesKey("gain_measure")

class GainPreferences(context: Context) {
    private val dataStore = context.applicationContext.dataStore

    val settings: Flow<GainSettings> =
        dataStore.data
            .map {
                GainSettings(
                    mode = it.enum(MODE, GainMode.AUTOMATIC),
                    preamp = it[PREAMP] ?: 0f,
                    preservePeaks = it[PRESERVE_PEAKS] ?: false,
                )
            }
            .distinctUntilChanged()

    val measure: Flow<Measure> =
        dataStore.data.map { it.enum(MEASURE, Measure.WHERE_NEEDED) }.distinctUntilChanged()

    suspend fun setMode(value: GainMode) = set(MODE, value.name)

    suspend fun setPreamp(value: Float) = set(PREAMP, value)

    suspend fun setPreservePeaks(value: Boolean) = set(PRESERVE_PEAKS, value)

    suspend fun setMeasure(value: Measure) = set(MEASURE, value.name)

    private suspend fun <T> set(key: Preferences.Key<T>, value: T) {
        dataStore.edit { it[key] = value }
    }
}

private inline fun <reified T : Enum<T>> Preferences.enum(
    key: Preferences.Key<String>,
    default: T,
): T = enumValues<T>().find { it.name == this[key] } ?: default
