package io.github.ladysharkyshark.obelus

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import io.github.ladysharkyshark.obelus.core.GainMode
import io.github.ladysharkyshark.obelus.core.GainSettings
import io.github.ladysharkyshark.obelus.gain.Measure
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

val Context.dataStore by preferencesDataStore(name = "settings")

/** What the start page groups albums by. */
enum class LibraryOrder { Artist, Year, Added }

/** What the playlists made by hand are sorted by. */
enum class PlaylistOrder { Recent, Name }

/** What tapping a song in the search results does. */
enum class SearchTap { PlaySong, PlayAlbum, AddToQueue }

/** What tapping the cover in the player does. */
enum class CoverTap { Nothing, Lyrics, Visualizer }

/** The pictures that move to the music. Each is a shader in assets/visualizers. */
enum class Visualizer { LivingCover, Ribbons, Scope, Ink, Halftone }

/** Where the page with the queue is, seen from the player. */
enum class QueuePosition { Below, Right }

/** What happens to the music during notification sounds and spoken directions. */
enum class ShortSounds { Lower, Pause, Ignore }

/** What the buttons beside play, previous and next can do, wherever Android shows them. */
enum class OutsideButton { Shuffle, Favorite, Repeat, None }

/** How much of a song has to be heard to count as a play: a time or a share, whichever is less. */
enum class PlayRule(val ms: Long, val percent: Int) {
    Started(1, 0),
    HalfOrThirtySeconds(30_000, 50),
    /** What Last.fm and ListenBrainz count. */
    HalfOrFourMinutes(240_000, 50),
    Half(Long.MAX_VALUE, 50),
    NearlyAll(Long.MAX_VALUE, 90),
}

/** A choice of the user. Collecting it gives the current value, and then every change. */
class Setting<T>
internal constructor(
    /** Never changes, because it is what the value is stored under. */
    val name: String,
    val default: T,
    /** The default as it would be stored. */
    val storedDefault: Any?,
    values: Flow<T>,
    private val store: suspend (T) -> Unit,
) : Flow<T> by values {
    suspend fun set(value: T) = store(value)
}

/**
 * Every setting there is. docs/settings.md explains them, and a test fails if it leaves one out.
 */
class Settings(private val dataStore: DataStore<Preferences>) {
    private val mutableAll = mutableListOf<Setting<*>>()
    val all: List<Setting<*>>
        get() = mutableAll

    // Library

    /** The folder that contains the artist folders. Null until it has been chosen. */
    val libraryFolder = setting<String?, _>(stringPreferencesKey("library_folder"), null, { it }, { it!! })
    val libraryOrder = choice("library_order", LibraryOrder.Artist)

    /** Whether joint albums are listed under each of their artists, instead of under "A & B". */
    val separateArtists = switch("separate_artists", true)

    /** Whether the page with the genres sorts them into families. */
    val genreFamilies = switch("genre_families", true)

    // Playlists

    /** Whether adding songs that a playlist already has adds them again. */
    val playlistRepeats = switch("playlist_repeats", false)
    val playlistOrder = choice("playlist_order", PlaylistOrder.Recent)

    // Playback

    val searchTap = choice("search_tap", SearchTap.PlaySong)

    /** Whether shuffling leaves the songs before the current one where they are. */
    val shuffleUpcomingOnly = switch("shuffle_upcoming_only", false)

    /** Always three. Most phones show the first two. */
    val outsideButtons =
        setting(
            stringPreferencesKey("outside_buttons"),
            listOf(OutsideButton.Shuffle, OutsideButton.Favorite, OutsideButton.Repeat),
            { stored ->
                stored
                    .split(',')
                    .mapNotNull { name -> OutsideButton.entries.find { it.name == name } }
                    .takeIf { it.size == 3 }
            },
            { it.joinToString(",") },
        )

    // Volume leveling

    val gainMode = choice("gain_mode", GainMode.AUTOMATIC)

    /** In decibels, on top of what evens out the songs. */
    val gainPreamp = setting(floatPreferencesKey("gain_preamp"), 0f, { it }, { it })

    /** Whether songs that would get too loud play quieter, instead of having their peaks softened. */
    val gainPreservePeaks = switch("gain_preserve_peaks", false)
    val gainMeasure = choice("gain_measure", Measure.WHERE_NEEDED)

    val gain: Flow<GainSettings> =
        combine(gainMode, gainPreamp, gainPreservePeaks, ::GainSettings).distinctUntilChanged()

    // Appearance

    val queuePosition = choice("queue_position", QueuePosition.Below)

    /** Whether swiping leads from the player to the queue and back. Buttons always do. */
    val queueSwipe = switch("queue_swipe", true)
    val coverTap = choice("cover_tap", CoverTap.Nothing)

    /** Whether the dark theme has a black background instead of a dark gray one. */
    val pureBlack = switch("pure_black", false)
    val springyMotion = switch("springy_motion", true)

    /** Whether the player shows lyrics instead of the cover, for songs that have any. */
    val showLyrics = switch("show_lyrics", false)

    /** Whether lyrics are on a card in the color of the cover, instead of on the page itself. */
    val lyricsColored = switch("lyrics_colored", false)

    /** Whether the screen stays on for as long as lyrics are visible. */
    val lyricsKeepScreenOn = switch("lyrics_keep_screen_on", false)

    // Visualizer

    val visualizer = choice("visualizer", Visualizer.LivingCover)

    /** Whether the player shows the visualizer instead of the cover. Lyrics go before both. */
    val showVisualizer = switch("show_visualizer", false)

    /** In milliseconds. Makes up for headphones that report their own delay wrongly. */
    val visualizerDelay = number("visualizer_delay", 0)

    /** Whether the screen stays on for as long as the visualizer is visible. */
    val visualizerKeepScreenOn = switch("visualizer_keep_screen_on", false)

    // Listening history

    /** Applies to everything heard so far as well, because the history has the exact times. */
    val playRule = choice("play_rule", PlayRule.HalfOrThirtySeconds)

    /** After how many months without a play a favorite is a forgotten one. */
    val forgottenMonths = number("forgotten_months", 3)

    // Interruptions

    /** Whether music keeps playing when another app starts making sound. */
    val playAlongside = switch("play_alongside", false)

    /** For how long after another app paused the music it resumes once that is quiet. 0 is never. */
    val otherAppMinutes = number("other_app_minutes", 0)
    val shortSounds = choice("short_sounds", ShortSounds.Lower)
    val resumeAfterCalls = switch("resume_after_calls", true)
    val pauseWhenUnplugged = switch("pause_when_unplugged", true)

    /** For how long after that the music resumes when headphones are connected. 0 means never. */
    val unpluggedMinutes = number("unplugged_minutes", 0)
    val pauseWhenSilent = switch("pause_when_silent", false)

    /** For how long after pausing at zero volume the music resumes by itself. 0 means never. */
    val silenceMinutes = number("silence_minutes", 5)

    // Internet

    /** Goes before every other setting here. Whatever goes online has to ask for both. */
    val internet = switch("internet", true)
    val musicBrainzGenres = switch("musicbrainz_genres", true)

    /** Whether to look up missing genres right now. */
    val findGenresOnline: Flow<Boolean> =
        combine(internet, musicBrainzGenres) { internet, genres -> internet && genres }
            .distinctUntilChanged()

    private fun switch(name: String, default: Boolean) =
        setting(booleanPreferencesKey(name), default, { it }, { it })

    private fun number(name: String, default: Int) =
        setting(intPreferencesKey(name), default, { it }, { it })

    private inline fun <reified T : Enum<T>> choice(name: String, default: T) =
        setting(
            stringPreferencesKey(name),
            default,
            { stored -> enumValues<T>().find { it.name == stored } },
            { it.name },
        )

    /** [read] returns null for what it doesn't understand, which then counts as not set. */
    private fun <T, S : Any> setting(
        key: Preferences.Key<S>,
        default: T,
        read: (S) -> T?,
        write: (T & Any) -> S,
    ): Setting<T> =
        Setting(
                name = key.name,
                default = default,
                storedDefault = default?.let(write),
                values =
                    dataStore.data.map { it[key]?.let(read) ?: default }.distinctUntilChanged(),
                store = { value ->
                    dataStore.edit { if (value == null) it.remove(key) else it[key] = write(value) }
                },
            )
            .also(mutableAll::add)
}
