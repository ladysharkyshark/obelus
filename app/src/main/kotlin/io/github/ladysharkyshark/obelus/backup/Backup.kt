package io.github.ladysharkyshark.obelus.backup

import androidx.room3.withReadTransaction
import androidx.room3.withWriteTransaction
import io.github.ladysharkyshark.obelus.library.Favorite
import io.github.ladysharkyshark.obelus.library.GenreChoice
import io.github.ladysharkyshark.obelus.library.ImportedPlays
import io.github.ladysharkyshark.obelus.library.ImportedSong
import io.github.ladysharkyshark.obelus.library.ImportedSongWithPlays
import io.github.ladysharkyshark.obelus.library.LibraryDatabase
import io.github.ladysharkyshark.obelus.library.Merged
import io.github.ladysharkyshark.obelus.library.Play
import io.github.ladysharkyshark.obelus.library.Playlist
import io.github.ladysharkyshark.obelus.library.PlaylistSong
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive

private const val VERSION = 1

/**
 * What a backup file holds, as gzipped JSON. Separate from the database's own classes, because
 * those change while old files stay as they are. docs/backup.md explains how to add to it.
 */
@Serializable
data class Backup(
    /** Has this name to tell our files from other JSON. */
    @SerialName("obelusBackup") val version: Int,
    val createdAt: Long,
    /** Songs without MusicBrainz IDs are known by their path, which starts with this. */
    val libraryFolder: String? = null,
    val plays: List<SavedPlay> = emptyList(),
    val favorites: List<SavedFavorite> = emptyList(),
    val playlists: List<SavedPlaylist> = emptyList(),
    val genreFamilies: List<SavedGenreFamily> = emptyList(),
    val importedSongs: List<SavedImportedSong> = emptyList(),
    /** By name, as they are stored. */
    val settings: Map<String, JsonPrimitive> = emptyMap(),
) {
    /** Including imported ones. */
    val playCount
        get() = plays.size + importedSongs.sumOf { song -> song.plays.sumOf { it.plays } }
}

/** See [Play]. */
@Serializable
data class SavedPlay(
    val songKey: String,
    val startedAt: Long,
    val listenedMs: Long,
    val durationMs: Long,
    val title: String,
    val artist: String,
    val album: String,
    val albumArtist: String,
    val asleep: Boolean = false,
)

/** See [Favorite]. */
@Serializable data class SavedFavorite(val songKey: String, val addedAt: Long)

/** See [Playlist]. The songs are in their order, and so are the playlists themselves. */
@Serializable
data class SavedPlaylist(
    val name: String,
    val createdAt: Long,
    val changedAt: Long,
    val songs: List<SavedPlaylistSong> = emptyList(),
)

/** See [PlaylistSong]. */
@Serializable
data class SavedPlaylistSong(
    val songKey: String,
    val path: String,
    val title: String,
    val artist: String,
    val album: String,
    val addedAt: Long,
)

/** See [GenreChoice]. */
@Serializable data class SavedGenreFamily(val genreKey: String, val familyKey: String)

/** See [ImportedSong]. */
@Serializable
data class SavedImportedSong(
    val songKey: String,
    val title: String,
    val artist: String,
    val album: String,
    val albumArtist: String,
    val durationMs: Long,
    val lastPlayedAt: Long,
    val plays: List<SavedCount>,
)

/** See [ImportedPlays]. */
@Serializable data class SavedCount(val year: Int, val month: Int, val plays: Int)

/** The file needs a newer version of the app. */
class NewerBackupException : Exception()

/** What came from a backup. Its settings aren't in use yet, because they would replace others. */
data class Restored(val merged: Merged, val settings: Map<String, JsonPrimitive>)

class Backups(
    private val database: LibraryDatabase,
    private val libraryFolder: Flow<String?>,
    private val settings: Flow<Map<String, JsonPrimitive>>,
) {
    private val listening = database.listening()
    private val playlists = database.playlists()
    private val genres = database.genres()
    private val imports = database.imports()

    /** Closes [output]. */
    suspend fun write(output: OutputStream): Backup =
        withContext(Dispatchers.IO) {
            output.use {
                val currentSettings = settings.first()
                val backup =
                    database.withReadTransaction {
                        val history = listening.history()
                        val places = playlists.allPlaces().groupBy { it.playlistId }
                        Backup(
                            version = VERSION,
                            createdAt = System.currentTimeMillis(),
                            libraryFolder = libraryFolder.first(),
                            plays =
                                history.plays.map {
                                    SavedPlay(
                                        songKey = it.songKey,
                                        startedAt = it.startedAt,
                                        listenedMs = it.listenedMs,
                                        durationMs = it.durationMs,
                                        title = it.title,
                                        artist = it.artist,
                                        album = it.album,
                                        albumArtist = it.albumArtist,
                                        asleep = it.asleep,
                                    )
                                },
                            favorites =
                                history.favorites.map { SavedFavorite(it.songKey, it.addedAt) },
                            playlists =
                                playlists.allPlaylists().map { playlist ->
                                    SavedPlaylist(
                                        name = playlist.name,
                                        createdAt = playlist.createdAt,
                                        changedAt = playlist.changedAt,
                                        songs =
                                            places[playlist.id].orEmpty().map {
                                                SavedPlaylistSong(
                                                    songKey = it.songKey,
                                                    path = it.lastPath,
                                                    title = it.lastTitle,
                                                    artist = it.lastArtist,
                                                    album = it.lastAlbum,
                                                    addedAt = it.addedAt,
                                                )
                                            },
                                    )
                                },
                            genreFamilies =
                                genres.allChoices().map {
                                    SavedGenreFamily(it.genreKey, it.familyKey)
                                },
                            importedSongs =
                                imports.all().map { (song, plays) ->
                                    SavedImportedSong(
                                        songKey = song.songKey,
                                        title = song.title,
                                        artist = song.artist,
                                        album = song.album,
                                        albumArtist = song.albumArtist,
                                        durationMs = song.durationMs,
                                        lastPlayedAt = song.lastPlayedAt,
                                        plays = plays.map { SavedCount(it.year, it.month, it.plays) },
                                    )
                                },
                            settings = currentSettings,
                        )
                    }
                GZIPOutputStream(it).bufferedWriter().use { writer ->
                    writer.write(Json.encodeToString(backup))
                }
                backup
            }
        }

    /**
     * Adds what [input] has and the database lacks, and closes it. Changes nothing if the file
     * can't be read to its end: that throws an [java.io.IOException], an [IllegalArgumentException]
     * or a [NewerBackupException].
     */
    suspend fun restore(input: InputStream): Restored =
        withContext(Dispatchers.IO) {
            val backup = input.use(::readBackup)
            val songKeys = HashMap<String, String>()
            val folder = libraryFolder.first()
            fun songKey(saved: String) =
                songKeys.getOrPut(saved) { movedKey(saved, backup.libraryFolder, folder) }
            val plays =
                backup.plays.map {
                    Play(
                        songKey = songKey(it.songKey),
                        startedAt = it.startedAt,
                        listenedMs = it.listenedMs,
                        durationMs = it.durationMs,
                        title = it.title,
                        artist = it.artist,
                        album = it.album,
                        albumArtist = it.albumArtist,
                        asleep = it.asleep,
                    )
                }
            val favorites = backup.favorites.map { Favorite(songKey(it.songKey), it.addedAt) }
            val restoredPlaylists =
                backup.playlists.associate { playlist ->
                    Playlist(
                        name = playlist.name,
                        createdAt = playlist.createdAt,
                        changedAt = playlist.changedAt,
                    ) to
                        playlist.songs.mapIndexed { position, it ->
                            PlaylistSong(
                                playlistId = 0,
                                position = position,
                                songKey = songKey(it.songKey),
                                lastPath = songKey(it.path),
                                lastTitle = it.title,
                                lastArtist = it.artist,
                                lastAlbum = it.album,
                                addedAt = it.addedAt,
                            )
                        }
                }
            val choices = backup.genreFamilies.map { GenreChoice(it.genreKey, it.familyKey) }
            val importedSongs =
                backup.importedSongs.map { song ->
                    ImportedSongWithPlays(
                        ImportedSong(
                            songKey = songKey(song.songKey),
                            title = song.title,
                            artist = song.artist,
                            album = song.album,
                            albumArtist = song.albumArtist,
                            durationMs = song.durationMs,
                            lastPlayedAt = song.lastPlayedAt,
                        ),
                        song.plays.map { ImportedPlays(songId = 0, it.year, it.month, it.plays) },
                    )
                }
            val all =
                database.withWriteTransaction {
                    val merged = listening.merge(plays, favorites)
                    merged.copy(
                        plays = merged.plays + imports.addIfNone(importedSongs),
                        playlists = playlists.merge(restoredPlaylists),
                        genreFamilies = genres.addChoices(choices).count { it >= 0 },
                    )
                }
            Restored(all, backup.settings)
        }
}

@Serializable private data class Header(@SerialName("obelusBackup") val version: Int)

private val json = Json { ignoreUnknownKeys = true }

fun readBackup(input: InputStream): Backup {
    val text = GZIPInputStream(input).bufferedReader().readText()
    // The rest of a newer file may not even be readable.
    if (json.decodeFromString<Header>(text).version > VERSION) throw NewerBackupException()
    return json.decodeFromString(text)
}

/** Follows a song that is known by its path from the old music folder to the current one. */
fun movedKey(key: String, oldFolder: String?, folder: String?): String =
    if (oldFolder == null || folder == null || oldFolder == folder) key
    else if (!key.startsWith("$oldFolder/") || File(key).exists()) key
    else folder + key.removePrefix(oldFolder)
