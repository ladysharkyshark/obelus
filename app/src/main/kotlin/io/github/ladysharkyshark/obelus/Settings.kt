package io.github.ladysharkyshark.obelus

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

private val Context.dataStore by preferencesDataStore(name = "settings")

private val LIBRARY_FOLDER = stringPreferencesKey("library_folder")
private val PLAY_ALONGSIDE = booleanPreferencesKey("play_alongside")

class Settings(context: Context) {
    private val dataStore = context.applicationContext.dataStore

    /** The folder that contains the artist folders. Null until it has been chosen. */
    val libraryFolder: Flow<String?> = dataStore.data.map { it[LIBRARY_FOLDER] }.distinctUntilChanged()

    suspend fun setLibraryFolder(value: String) {
        dataStore.edit { it[LIBRARY_FOLDER] = value }
    }

    /** Whether music keeps playing when another app starts making sound. */
    val playAlongside: Flow<Boolean> =
        dataStore.data.map { it[PLAY_ALONGSIDE] ?: false }.distinctUntilChanged()

    suspend fun setPlayAlongside(value: Boolean) {
        dataStore.edit { it[PLAY_ALONGSIDE] = value }
    }
}
