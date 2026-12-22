package io.github.ladysharkyshark.obelus.musicolet

import android.provider.DocumentsContract
import androidx.core.net.toUri
import androidx.room3.withWriteTransaction
import io.github.ladysharkyshark.obelus.library.Favorite
import io.github.ladysharkyshark.obelus.library.ImportedPlays
import io.github.ladysharkyshark.obelus.library.ImportedSong
import io.github.ladysharkyshark.obelus.library.ImportedSongWithPlays
import io.github.ladysharkyshark.obelus.library.LibraryDatabase
import io.github.ladysharkyshark.obelus.library.LibraryScanner
import io.github.ladysharkyshark.obelus.library.Playlist
import io.github.ladysharkyshark.obelus.library.PlaylistSong
import io.github.ladysharkyshark.obelus.library.ScanState
import io.github.ladysharkyshark.obelus.library.Song
import io.github.ladysharkyshark.obelus.library.documentPath
import io.github.ladysharkyshark.obelus.library.searchable
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import java.io.InputStream
import java.time.ZoneId
import kotlin.math.abs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** A song of the backup and the file in the library that it was found to be, if any. */
data class Match(val old: MusicoletSong, val song: Song?) {
    private val path = documentId(old.uri)?.let(::documentPath)?.path ?: old.uri

    /** A song without a file is found again if one appears at its old place, unless it has IDs. */
    val key = song?.key ?: path

    fun toImportedSong(periods: List<PeriodPlays>) =
        ImportedSongWithPlays(
            ImportedSong(
                songKey = key,
                title = song?.title ?: old.title,
                artist = song?.artist ?: old.artist,
                album = song?.album ?: old.album,
                albumArtist = song?.albumArtist ?: old.albumArtist,
                durationMs = song?.durationMs ?: old.durationMs,
                lastPlayedAt = old.lastPlayedAt,
            ),
            periods.map { ImportedPlays(songId = 0, it.year, it.month, it.plays) },
        )

    fun toPlaylistSong(playlist: Long, position: Int, now: Long) =
        PlaylistSong(
            playlistId = playlist,
            position = position,
            songKey = key,
            lastPath = song?.path ?: path,
            lastTitle = song?.title ?: old.title,
            lastArtist = song?.artist ?: old.artist,
            lastAlbum = song?.album ?: old.album,
            addedAt = now,
        )
}

/** Everything that an import will store. Nothing is stored before the person has seen it. */
class ImportPlan(
    val createdAt: Long,
    val played: List<ImportedSongWithPlays>,
    val favorites: List<Match>,
    val playlists: Map<String, List<Match>>,
    /** Songs that were played or listed, but have no file in the library. */
    val missing: List<MusicoletSong>,
) {
    val plays = played.sumOf { song -> song.plays.sumOf { it.plays } }
}

fun planImport(backup: MusicoletBackup, library: List<Song>, zone: ZoneId): ImportPlan {
    val matcher = SongMatcher(library)
    val matches = HashMap<String, Match>()
    fun match(uri: String) =
        matches.getOrPut(uri) { backup.songs.getValue(uri).let { Match(it, matcher.find(it)) } }

    val played =
        backup.songs.values.mapNotNull { song ->
            val periods = backup.periodsOf(song, zone)
            if (periods.isEmpty()) null else match(song.uri).toImportedSong(periods)
        }
    val favorites = backup.favorites.map(::match)
    val playlists = backup.playlists.mapValues { (_, songs) -> songs.map(::match) }
    return ImportPlan(
        createdAt = backup.createdAt,
        played = played,
        favorites = favorites,
        playlists = playlists,
        missing =
            matches.values
                .filter { it.song == null }
                .map { it.old }
                .sortedWith(compareBy({ it.artist }, { it.album }, { it.title })),
    )
}

/** "primary:Music/Artist/Album/Song.opus". Null if the file wasn't on the phone or a card. */
private fun documentId(uri: String): String? =
    try {
        DocumentsContract.getDocumentId(uri.toUri())
    } catch (_: IllegalArgumentException) {
        null
    }

/** The same recording is never off by more, but another version of a song can easily be. */
private const val LENGTH_TOLERANCE_MS = 3000

/** Finds songs by their path, or else by what their tags say. */
class SongMatcher(library: List<Song>) {
    private val byPath = library.associateBy { it.path }
    private val byName = library.groupBy { searchable(it.title) to searchable(it.album) }

    fun find(song: MusicoletSong): Song? {
        documentId(song.uri)?.let(::documentPath)?.let { byPath[it.path] }?.let {
            return it
        }
        val artists = words(song.artist, song.albumArtist)
        // Several files of one song are as good as one, but between different songs we don't guess.
        return byName[searchable(song.title) to searchable(song.album)]
            .orEmpty()
            .filter { abs(it.durationMs - song.durationMs) <= LENGTH_TOLERANCE_MS }
            .filter { words(it.artist, it.albumArtist).any(artists::contains) }
            .distinctBy { it.key }
            .singleOrNull()
    }

    /** Apps join the names of several artists differently, so one word in common has to do. */
    private fun words(vararg names: String) =
        names.flatMap { searchable(it).split(' ', ',', ';', '/', '&') }.filter { it != "" }.toSet()
}

sealed interface ImportState {
    data object Idle : ImportState

    data object Working : ImportState

    /** [unknownFormat] is false if the file couldn't be read at all. */
    data class Failed(val unknownFormat: Boolean) : ImportState

    data class Ready(val plan: ImportPlan) : ImportState

    data class Done(val plan: ImportPlan) : ImportState
}

/** Brings over what Musicolet knows, in two steps with a look at it in between. */
class MusicoletImporter(
    private val database: LibraryDatabase,
    private val scanner: LibraryScanner,
    private val temporary: File,
    private val scope: CoroutineScope,
) {
    private val mutableState = MutableStateFlow<ImportState>(ImportState.Idle)
    val state: StateFlow<ImportState> = mutableState.asStateFlow()

    /** Reads a backup and looks for its songs in the library. */
    fun read(open: () -> InputStream?) {
        if (state.value == ImportState.Working) return
        mutableState.value = ImportState.Working
        scope.launch(Dispatchers.IO) {
            mutableState.value =
                try {
                    val backup =
                        readMusicoletBackup(open() ?: throw FileNotFoundException(), temporary)
                    // Songs that aren't in the database yet would seem to be missing.
                    scanner.state.first { it !is ScanState.Running }
                    val library = database.library().allSongs()
                    ImportState.Ready(planImport(backup, library, ZoneId.systemDefault()))
                } catch (_: NotMusicoletException) {
                    ImportState.Failed(unknownFormat = true)
                } catch (_: IOException) {
                    ImportState.Failed(unknownFormat = false)
                }
        }
    }

    /** Stores what was read. */
    fun confirm() {
        val plan = (state.value as? ImportState.Ready)?.plan ?: return
        mutableState.value = ImportState.Working
        scope.launch(Dispatchers.IO) {
            database.store(plan, System.currentTimeMillis())
            mutableState.value = ImportState.Done(plan)
        }
    }

    /** Forgets what was read, unless that is still going on. */
    fun reset() {
        if (state.value != ImportState.Working) mutableState.value = ImportState.Idle
    }
}

/**
 * Stores all of [plan] or nothing. Doing it again changes nothing: play counts replace those from
 * before, and favorites and playlists only get what they lack.
 */
suspend fun LibraryDatabase.store(plan: ImportPlan, now: Long) = withWriteTransaction {
    imports().replace(plan.played)
    plan.favorites.forEachIndexed { index, match ->
        listening().addFavorite(Favorite(match.key, addedAt = index + 1L))
    }
    plan.playlists.entries.forEachIndexed { index, (name, songs) ->
        val dao = playlists()
        val existing = dao.named(name)
        // Backups recognize a playlist that was renamed by when it was created.
        val created = now + index
        val id =
            existing
                ?: dao.addOnTop(Playlist(name = name, createdAt = created, changedAt = created))
        val places = dao.places(id)
        val keys = places.map { it.songKey }.toSet()
        // The key of a song changes when its file turns up or gets IDs, but not its place.
        val paths = places.map { it.lastPath }.toSet()
        val start = dao.endOf(id)
        val new =
            songs
                .mapIndexed { index, match -> match.toPlaylistSong(id, start + index, now) }
                .filter { it.songKey !in keys && it.lastPath !in paths }
        dao.insert(new)
        if (existing != null && new.isNotEmpty()) dao.touch(id, now)
    }
}
