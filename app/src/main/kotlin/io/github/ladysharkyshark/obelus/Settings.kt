package io.github.ladysharkyshark.obelus

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

val Context.dataStore by preferencesDataStore(name = "settings")

private val LIBRARY_FOLDER = stringPreferencesKey("library_folder")
private val LIBRARY_ORDER = stringPreferencesKey("library_order")
private val PURE_BLACK = booleanPreferencesKey("pure_black")
private val SHOW_LYRICS = booleanPreferencesKey("show_lyrics")
private val LYRICS_KEEP_SCREEN_ON = booleanPreferencesKey("lyrics_keep_screen_on")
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

    /** Whether the dark theme has a black background instead of a dark gray one. */
    val pureBlack: Flow<Boolean> =
        dataStore.data.map { it[PURE_BLACK] ?: false }.distinctUntilChanged()

    suspend fun setPureBlack(value: Boolean) {
        dataStore.edit { it[PURE_BLACK] = value }
    }

    /** Whether the player shows lyrics instead of the cover, for songs that have any. */
    val showLyrics: Flow<Boolean> =
        dataStore.data.map { it[SHOW_LYRICS] ?: false }.distinctUntilChanged()

    suspend fun setShowLyrics(value: Boolean) {
        dataStore.edit { it[SHOW_LYRICS] = value }
    }

    /** Whether the screen stays on for as long as lyrics are visible. */
    val lyricsKeepScreenOn: Flow<Boolean> =
        dataStore.data.map { it[LYRICS_KEEP_SCREEN_ON] ?: false }.distinctUntilChanged()

    suspend fun setLyricsKeepScreenOn(value: Boolean) {
        dataStore.edit { it[LYRICS_KEEP_SCREEN_ON] = value }
    }

    /** Whether music keeps playing when another app starts making sound. */
    val playAlongside: Flow<Boolean> =
        dataStore.data.map { it[PLAY_ALONGSIDE] ?: false }.distinctUntilChanged()

    suspend fun setPlayAlongside(value: Boolean) {
        dataStore.edit { it[PLAY_ALONGSIDE] = value }
    }
}
