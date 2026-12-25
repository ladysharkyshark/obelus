package io.github.ladysharkyshark.obelus

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.MutablePreferences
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
import io.github.ladysharkyshark.obelus.sharing.StreamingService
import java.time.LocalDate
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.floatOrNull
import kotlinx.serialization.json.intOrNull

/** How much of the settings page is visible. Each level adds to the ones before it. */
enum class Level {
    Simple,
    Advanced,
    Expert,
}

val Context.dataStore by preferencesDataStore(name = "settings")

/** What the start page groups albums by. */
enum class LibraryOrder {
    Artist,
    Year,
    Added,
}

/** What the playlists made by hand are sorted by. */
enum class PlaylistOrder {
    Own,
    Recent,
    Name,
}

/** What tapping a song in the search results does. */
enum class SearchTap {
    PlaySong,
    PlayAlbum,
    AddToQueue,
}

/** What tapping the cover in the player does. */
enum class CoverTap {
    Nothing,
    Lyrics,
    Visualizer,
}

/** The pictures that move to the music. Each is a shader in assets/visualizers. */
enum class Visualizer {
    LivingCover,
    Ribbons,
    Scope,
    Ink,
    Halftone,
}

/** Where the page with the queue is, seen from the player. */
enum class QueuePosition {
    Below,
    Right,
}

/** What happens to the music during notification sounds and spoken directions. */
enum class ShortSounds {
    Lower,
    Pause,
    Ignore,
}

/** What the buttons beside play, previous and next can do, wherever Android shows them. */
enum class OutsideButton {
    Shuffle,
    Favorite,
    Repeat,
    Stop,
    None,
}

/** How much of a song has to be heard to count as a play: a time or a share, whichever is less. */
enum class PlayRule(val ms: Long, val percent: Int) {
    Started(1, 0),
    HalfOrThirtySeconds(30_000, 50),
    /** What Last.fm and ListenBrainz count. */
    HalfOrFourMinutes(240_000, 50),
    Half(Long.MAX_VALUE, 50),
    NearlyAll(Long.MAX_VALUE, 90),
}

/** How often a backup is made by itself. */
enum class AutoBackupPeriod {
    Never,
    Daily,
    Weekly,
    Monthly;

    /** Whether one is due [today], if the [last] one was made or found up to date on that day. */
    fun isDue(last: LocalDate?, today: LocalDate): Boolean {
        val next =
            when (this) {
                Never -> return false
                Daily -> last?.plusDays(1)
                Weekly -> last?.plusWeeks(1)
                Monthly -> last?.plusMonths(1)
            }
        // The clock may have been wrong.
        return last == null || last > today || next!! <= today
    }
}

// Values outside of these ranges, such as from an edited backup, count as not set.

/** In decibels. */
val PREAMPS = -12f..12f

/** In milliseconds. */
val VISUALIZER_DELAYS = -500..500

/** Per second. These go evenly into the 120 Hz of most displays. */
val VISUALIZER_FRAME_RATES = listOf(30, 60, 120)

private val MINUTES = 0..24 * 60

/** A choice of the user. Collecting it gives the current value, and then every change. */
class Setting<T>
internal constructor(
    private val key: Preferences.Key<Any>,
    val default: T,
    /** The first level of the settings page that shows it. Null for what is changed elsewhere. */
    val level: Level?,
    private val read: (Any) -> T?,
    private val write: (T & Any) -> Any,
    values: Flow<T>,
    private val dataStore: DataStore<Preferences>,
) : Flow<T> by values {
    /** Never changes, because it is what the value is stored under. */
    val name: String
        get() = key.name

    /** The default as it would be stored. */
    val storedDefault: Any? = default?.let(write)

    suspend fun set(value: T) {
        dataStore.edit { store(value, it) }
    }

    internal fun store(value: T, preferences: MutablePreferences) {
        if (value == null) preferences.remove(key) else preferences[key] = write(value)
    }

    internal fun saved(): Flow<JsonPrimitive> = map {
        when (val stored = it?.let(write)) {
            is Boolean -> JsonPrimitive(stored)
            is Number -> JsonPrimitive(stored)
            else -> JsonPrimitive(stored as String?)
        }
    }

    /** What [saved] would change, if anything. Nothing if it can't be understood. */
    internal suspend fun changeTo(saved: JsonPrimitive): Change<T>? {
        val stored: Any? =
            when (storedDefault) {
                is Boolean -> saved.booleanOrNull
                is Int -> saved.intOrNull
                is Float -> saved.floatOrNull
                else -> saved.contentOrNull
            }
        return stored?.let(read)?.let { changeTo(first(), it) }
    }

    internal fun changeToDefault(): Flow<Change<T>?> = map { changeTo(it, default) }

    private fun changeTo(from: T, to: T) = if (from == to) null else Change(this, from, to)
}

/** Something that resetting or restoring would do to a setting. */
class Change<T>(val setting: Setting<T>, val from: T, val to: T) {
    internal fun store(preferences: MutablePreferences) = setting.store(to, preferences)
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
    val libraryFolder =
        setting<String?, _>(
            stringPreferencesKey("library_folder"),
            null,
            Level.Simple,
            { it },
            { it!! },
        )
    val libraryOrder = choice("library_order", LibraryOrder.Artist, level = null)

    /** Whether joint albums are listed under each of their artists, instead of under "A & B". */
    val separateArtists = switch("separate_artists", true, Level.Advanced)

    /** Whether artists are filed under the sort name from the tags, "Beatles, The". */
    val artistSortNames = switch("artist_sort_names", false, Level.Advanced)

    /** Whether the page with the genres sorts them into families. */
    val genreFamilies = switch("genre_families", true, Level.Advanced)

    // Playlists

    /** Whether adding songs that a playlist already has adds them again. */
    val playlistRepeats = switch("playlist_repeats", false, Level.Advanced)
    val playlistOrder = choice("playlist_order", PlaylistOrder.Own, level = null)

    // Playback

    val searchTap = choice("search_tap", SearchTap.PlaySong, Level.Simple)

    /** Whether shuffling leaves the songs before the current one where they are. */
    val shuffleUpcomingOnly = switch("shuffle_upcoming_only", false, Level.Advanced)

    /** Always three. Most phones show the first two. */
    val outsideButtons =
        setting(
            stringPreferencesKey("outside_buttons"),
            listOf(OutsideButton.Shuffle, OutsideButton.Favorite, OutsideButton.Repeat),
            Level.Advanced,
            { stored ->
                stored
                    .split(',')
                    .mapNotNull { name -> OutsideButton.entries.find { it.name == name } }
                    .takeIf { it.size == 3 }
            },
            { it.joinToString(",") },
        )

    // Volume leveling

    val gainMode = choice("gain_mode", GainMode.AUTOMATIC, Level.Simple)

    /** In decibels, on top of what evens out the songs. */
    val gainPreamp =
        setting(
            floatPreferencesKey("gain_preamp"),
            0f,
            Level.Advanced,
            { stored -> stored.takeIf { it in PREAMPS } },
            { it },
        )

    /**
     * Whether songs that would get too loud play quieter, instead of having their peaks softened.
     */
    val gainPreservePeaks = switch("gain_preserve_peaks", false, Level.Expert)
    val gainMeasure = choice("gain_measure", Measure.WHERE_NEEDED, Level.Expert)

    val gain: Flow<GainSettings> =
        combine(gainMode, gainPreamp, gainPreservePeaks, ::GainSettings).distinctUntilChanged()

    // Appearance

    val queuePosition = choice("queue_position", QueuePosition.Below, Level.Advanced)

    /** Whether swiping leads from the player to the queue and back. Buttons always do. */
    val queueSwipe = switch("queue_swipe", true, Level.Advanced)

    /** Whether swiping down closes the player. Android's back always does. */
    val playerSwipeDown = switch("player_swipe_down", true, Level.Advanced)
    val coverTap = choice("cover_tap", CoverTap.Nothing, Level.Simple)

    /** Whether the dark theme has a black background instead of a dark gray one. */
    val pureBlack = switch("pure_black", false, Level.Simple)
    val springyMotion = switch("springy_motion", true, Level.Advanced)

    /** Whether the player shows lyrics instead of the cover, for songs that have any. */
    val showLyrics = switch("show_lyrics", false, level = null)

    /** Whether lyrics are on a card in the color of the cover, instead of on the page itself. */
    val lyricsColored = switch("lyrics_colored", false, Level.Advanced)

    /** Whether the screen stays on for as long as lyrics are visible. */
    val lyricsKeepScreenOn = switch("lyrics_keep_screen_on", false, Level.Simple)

    // Visualizer

    val visualizer = choice("visualizer", Visualizer.LivingCover, Level.Simple)

    /** Whether the player shows the visualizer instead of the cover. Lyrics go before both. */
    val showVisualizer = switch("show_visualizer", false, level = null)

    /** One of [VISUALIZER_FRAME_RATES]. */
    val visualizerFrameRate = number("visualizer_frame_rate", 60, Level.Simple, 30..120)

    /** In milliseconds. Makes up for headphones that report their own delay wrongly. */
    val visualizerDelay = number("visualizer_delay", 0, Level.Expert, VISUALIZER_DELAYS)

    /** Whether the screen stays on for as long as the visualizer is visible. */
    val visualizerKeepScreenOn = switch("visualizer_keep_screen_on", false, Level.Advanced)

    // Listening history

    /** Applies to everything heard so far as well, because the history has the exact times. */
    val playRule = choice("play_rule", PlayRule.HalfOrThirtySeconds, Level.Advanced)

    /** Whether songs count that the sleep timer found to have played to a sleeper. */
    val countAsleep = switch("count_asleep", false, Level.Advanced)

    /** After how many months without a play a favorite is a forgotten one. */
    val forgottenMonths = number("forgotten_months", 3, Level.Advanced, 1..1200)

    // Interruptions

    /** Whether music keeps playing when another app starts making sound. */
    val playAlongside = switch("play_alongside", false, Level.Simple)

    /**
     * For how long after another app paused the music it resumes once that is quiet. 0 is never.
     */
    val otherAppMinutes = number("other_app_minutes", 0, Level.Advanced, MINUTES)
    val shortSounds = choice("short_sounds", ShortSounds.Lower, Level.Advanced)
    val resumeAfterCalls = switch("resume_after_calls", true, Level.Advanced)
    val pauseWhenUnplugged = switch("pause_when_unplugged", true, Level.Advanced)

    /** For how long after that the music resumes when headphones are connected. 0 means never. */
    val unpluggedMinutes = number("unplugged_minutes", 0, Level.Advanced, MINUTES)
    val pauseWhenSilent = switch("pause_when_silent", false, Level.Advanced)

    /** For how long after pausing at zero volume the music resumes by itself. 0 means never. */
    val silenceMinutes = number("silence_minutes", 5, Level.Expert, MINUTES)

    // Internet

    /** Goes before every other setting here. Whatever goes online has to ask for both. */
    val internet = switch("internet", true, Level.Simple)
    val musicBrainzGenres = switch("musicbrainz_genres", true, Level.Advanced)

    /** Whether to look up missing genres right now. */
    val findGenresOnline: Flow<Boolean> =
        combine(internet, musicBrainzGenres) { internet, genres -> internet && genres }
            .distinctUntilChanged()

    val streamingLinks = switch("streaming_links", true, Level.Advanced)

    /** Whether to look up right now where something can be streamed. */
    val findLinksOnline: Flow<Boolean> =
        combine(internet, streamingLinks) { internet, links -> internet && links }
            .distinctUntilChanged()

    val deezerLinks = switch("deezer_links", true, Level.Advanced)
    val appleLinks = switch("apple_links", true, Level.Advanced)

    /** Whether to ask Deezer itself right now. It only knows what MusicBrainz says about a song. */
    val askDeezer: Flow<Boolean> =
        combine(findLinksOnline, deezerLinks) { links, deezer -> links && deezer }
            .distinctUntilChanged()

    /** Whether to ask Apple itself right now, in the same way. */
    val askApple: Flow<Boolean> =
        combine(findLinksOnline, appleLinks) { links, apple -> links && apple }
            .distinctUntilChanged()

    /** Where the last shared link led to. It comes first the next time. */
    val lastSharedService =
        setting<StreamingService?, _>(
            stringPreferencesKey("last_shared_service"),
            null,
            level = null,
            { stored -> StreamingService.entries.find { it.name == stored } },
            { it.name },
        )

    /** Also decides whether artists show what was already found, so it matters while offline. */
    val popularSongs = switch("popular_songs", true, Level.Advanced)

    /** Whether to look up how popular songs are right now. */
    val findPopularityOnline: Flow<Boolean> =
        combine(internet, popularSongs) { internet, popular -> internet && popular }
            .distinctUntilChanged()

    /** Also needs an account, which isn't a setting because its token must not get into backups. */
    val listenBrainzListens = switch("listenbrainz_listens", false, Level.Simple)

    /** Whether favorites become loved songs there. Has no effect without the listens. */
    val listenBrainzLoves = switch("listenbrainz_loves", true, Level.Advanced)

    /** Whether ListenBrainz may learn right now what was played. */
    val sendListens: Flow<Boolean> =
        combine(internet, listenBrainzListens) { internet, listens -> internet && listens }
            .distinctUntilChanged()
    val discordPresence = switch("discord_presence", false, Level.Simple)

    /** The package name of the app that shows it. Null for one that Obelus knows. */
    val discordApp =
        setting<String?, _>(
            stringPreferencesKey("discord_app"),
            null,
            Level.Advanced,
            { it },
            { it!! },
        )

    /** Whether Discord may show what is playing right now. */
    val showOnDiscord: Flow<Boolean> =
        combine(internet, discordPresence) { internet, discord -> internet && discord }
            .distinctUntilChanged()

    // Automatic backups

    val autoBackup = choice("auto_backup", AutoBackupPeriod.Never, Level.Simple)

    /** From Android's folder picker. It only works on the phone where it was chosen. */
    val autoBackupFolder =
        setting<String?, _>(
            stringPreferencesKey("auto_backup_folder"),
            null,
            Level.Simple,
            { it },
            { it!! },
        )

    /** How many automatic backups are kept. 0 means all of them. */
    val autoBackupKeep = number("auto_backup_keep", 5, Level.Advanced, 0..1000)
    val autoBackupCharging = switch("auto_backup_charging", false, Level.Advanced)

    // The settings page

    val level = choice("settings_level", Level.Simple, level = null)

    /** What can be reset and backed up. The folders are only right for this phone. */
    private val movable =
        all.filter { it.level != null && it != libraryFolder && it != autoBackupFolder }

    /** The values of everything on the settings page by name, for a backup. */
    val saved: Flow<Map<String, JsonPrimitive>> =
        combine(movable.map { setting -> setting.saved().map { setting.name to it } }) {
            it.toMap()
        }

    /** What it takes to get to values from [saved]. Skips what this version doesn't understand. */
    suspend fun changesTo(saved: Map<String, JsonPrimitive>): List<Change<*>> =
        movable.mapNotNull { setting ->
            saved[setting.name]?.let { setting.changeTo(it) }
        }

    /** What it takes to get back to the defaults. */
    val changesToDefaults: Flow<List<Change<*>>> =
        combine(movable.map { it.changeToDefault() }) { it.filterNotNull() }

    /** Makes all [changes] at once. */
    suspend fun apply(changes: List<Change<*>>) {
        dataStore.edit { preferences -> changes.forEach { it.store(preferences) } }
    }

    private fun switch(name: String, default: Boolean, level: Level?) =
        setting(booleanPreferencesKey(name), default, level, { it }, { it })

    private fun number(name: String, default: Int, level: Level?, range: IntRange) =
        setting(
            intPreferencesKey(name),
            default,
            level,
            { stored -> stored.takeIf { it in range } },
            { it },
        )

    private inline fun <reified T : Enum<T>> choice(name: String, default: T, level: Level?) =
        setting(
            stringPreferencesKey(name),
            default,
            level,
            { stored -> enumValues<T>().find { it.name == stored } },
            { it.name },
        )

    /** [read] returns null for what it doesn't understand, which then counts as not set. */
    @Suppress("UNCHECKED_CAST") // Only values that belong to the key are ever stored under it.
    private fun <T, S : Any> setting(
        key: Preferences.Key<S>,
        default: T,
        level: Level?,
        read: (S) -> T?,
        write: (T & Any) -> S,
    ): Setting<T> =
        Setting(
                key = key as Preferences.Key<Any>,
                default = default,
                level = level,
                read = read as (Any) -> T?,
                write = write,
                values =
                    dataStore.data.map { it[key]?.let(read) ?: default }.distinctUntilChanged(),
                dataStore = dataStore,
            )
            .also(mutableAll::add)
}
