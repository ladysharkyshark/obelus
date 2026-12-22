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
private val LIBRARY_ORDER = stringPreferencesKey("library_order")
private val PLAY_ALONGSIDE = booleanPreferencesKey("play_alongside")

/** What the start page groups albums by. */
enum class LibraryOrder { Artist, Year, Added }

class Settings(context: Context) {
    private val dataStore = context.applicationContext.dataStore

    /** The folder that contains the artist folders. Null until it has been chosen. */
    val libraryFolder: Flow<String?> = dataStore.data.map { it[LIBRARY_FOLDER] }.distinctUntilChanged()

    suspend fun setLibraryFolder(value: String) {
        dataStore.edit { it[LIBRARY_FOLDER] = value }
    }

    val libraryOrder: Flow<LibraryOrder> =
        dataStore.data
            .map { data -> LibraryOrder.entries.find { it.name == data[LIBRARY_ORDER] } }
            .map { it ?: LibraryOrder.Artist }
            .distinctUntilChanged()

    suspend fun setLibraryOrder(value: LibraryOrder) {
        dataStore.edit { it[LIBRARY_ORDER] = value.name }
    }

    /** Whether music keeps playing when another app starts making sound. */
    val playAlongside: Flow<Boolean> =
        dataStore.data.map { it[PLAY_ALONGSIDE] ?: false }.distinctUntilChanged()

    suspend fun setPlayAlongside(value: Boolean) {
        dataStore.edit { it[PLAY_ALONGSIDE] = value }
    }
}
