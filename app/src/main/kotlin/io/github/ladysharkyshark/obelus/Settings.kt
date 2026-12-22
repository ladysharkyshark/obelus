package io.github.ladysharkyshark.obelus

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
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
private val COVER_TAP = stringPreferencesKey("cover_tap")
private val LYRICS_KEEP_SCREEN_ON = booleanPreferencesKey("lyrics_keep_screen_on")
private val SEARCH_TAP = stringPreferencesKey("search_tap")
private val SHUFFLE_UPCOMING_ONLY = booleanPreferencesKey("shuffle_upcoming_only")
private val OUTSIDE_BUTTONS = stringPreferencesKey("outside_buttons")
private val PAUSE_WHEN_SILENT = booleanPreferencesKey("pause_when_silent")
private val SILENCE_MINUTES = intPreferencesKey("silence_minutes")
private val PLAY_ALONGSIDE = booleanPreferencesKey("play_alongside")

/** What the start page groups albums by. */
enum class LibraryOrder { Artist, Year, Added }

/** What tapping a song in the search results does. */
enum class SearchTap { PlaySong, PlayAlbum, AddToQueue }

/** What tapping the cover in the player does. */
enum class CoverTap { Nothing, Lyrics }

/** What the buttons beside play, previous and next can do, wherever Android shows them. */
enum class OutsideButton { Shuffle, Favorite, Repeat, None }

private val defaultOutsideButtons =
    listOf(OutsideButton.Shuffle, OutsideButton.Favorite, OutsideButton.Repeat)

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

    val coverTap: Flow<CoverTap> =
        dataStore.data
            .map { data -> CoverTap.entries.find { it.name == data[COVER_TAP] } ?: CoverTap.Nothing }
            .distinctUntilChanged()

    suspend fun setCoverTap(value: CoverTap) {
        dataStore.edit { it[COVER_TAP] = value.name }
    }

    /** Whether the screen stays on for as long as lyrics are visible. */
    val lyricsKeepScreenOn: Flow<Boolean> =
        dataStore.data.map { it[LYRICS_KEEP_SCREEN_ON] ?: false }.distinctUntilChanged()

    suspend fun setLyricsKeepScreenOn(value: Boolean) {
        dataStore.edit { it[LYRICS_KEEP_SCREEN_ON] = value }
    }

    val searchTap: Flow<SearchTap> =
        dataStore.data
            .map { data -> SearchTap.entries.find { it.name == data[SEARCH_TAP] } }
            .map { it ?: SearchTap.PlaySong }
            .distinctUntilChanged()

    suspend fun setSearchTap(value: SearchTap) {
        dataStore.edit { it[SEARCH_TAP] = value.name }
    }

    /** Whether shuffling leaves the songs before the current one where they are. */
    val shuffleUpcomingOnly: Flow<Boolean> =
        dataStore.data.map { it[SHUFFLE_UPCOMING_ONLY] ?: false }.distinctUntilChanged()

    suspend fun setShuffleUpcomingOnly(value: Boolean) {
        dataStore.edit { it[SHUFFLE_UPCOMING_ONLY] = value }
    }

    /** Always three. Most phones show the first two. */
    val outsideButtons: Flow<List<OutsideButton>> =
        dataStore.data
            .map { data ->
                data[OUTSIDE_BUTTONS]
                    ?.split(',')
                    ?.mapNotNull { name -> OutsideButton.entries.find { it.name == name } }
                    ?.takeIf { it.size == defaultOutsideButtons.size } ?: defaultOutsideButtons
            }
            .distinctUntilChanged()

    suspend fun setOutsideButtons(value: List<OutsideButton>) {
        dataStore.edit { it[OUTSIDE_BUTTONS] = value.joinToString(",") }
    }

    val pauseWhenSilent: Flow<Boolean> =
        dataStore.data.map { it[PAUSE_WHEN_SILENT] ?: false }.distinctUntilChanged()

    suspend fun setPauseWhenSilent(value: Boolean) {
        dataStore.edit { it[PAUSE_WHEN_SILENT] = value }
    }

    /** For how long after pausing at zero volume the music resumes by itself. 0 means never. */
    val silenceMinutes: Flow<Int> =
        dataStore.data.map { it[SILENCE_MINUTES] ?: 5 }.distinctUntilChanged()

    suspend fun setSilenceMinutes(value: Int) {
        dataStore.edit { it[SILENCE_MINUTES] = value }
    }

    /** Whether music keeps playing when another app starts making sound. */
    val playAlongside: Flow<Boolean> =
        dataStore.data.map { it[PLAY_ALONGSIDE] ?: false }.distinctUntilChanged()

    suspend fun setPlayAlongside(value: Boolean) {
        dataStore.edit { it[PLAY_ALONGSIDE] = value }
    }
}
