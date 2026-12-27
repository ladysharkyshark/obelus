package io.github.ladysharkyshark.obelus.library

import android.net.Uri
import android.os.Environment
import io.github.ladysharkyshark.obelus.core.AlbumFolder
import io.github.ladysharkyshark.obelus.core.Finding
import io.github.ladysharkyshark.obelus.core.ReadAlbum
import io.github.ladysharkyshark.obelus.core.Track
import io.github.ladysharkyshark.obelus.core.findAlbums
import io.github.ladysharkyshark.obelus.core.readAlbum
import io.github.ladysharkyshark.obelus.core.skipAlbum
import java.io.File
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

sealed interface ScanState {
    data object Idle : ScanState

    /** [total] is zero while the files are still being listed. */
    data class Running(val done: Int, val total: Int) : ScanState

    data class Failed(val reason: String) : ScanState
}

/** Albums are read and stored in groups of this size, which the interface then shows at once. */
private const val GROUP_SIZE = 16

/** An album isn't read any more after the app was ended this many times while reading it. */
private const val MAX_ATTEMPTS = 2

/**
 * Remembers in a [file] which albums are being read. When the app starts again and some are still
 * there, it was ended meanwhile, perhaps because of one of them. Nothing else can tell, because
 * there is no exception when the memory runs out.
 *
 * Every line is the fingerprint of an album, once for each time that this happened.
 */
private class ReadAttempts(private val file: File, albums: List<AlbumFolder>) {
    private val counts: MutableMap<Long, Int>

    init {
        val fingerprints = albums.map { it.fingerprint }.toSet()
        val lines = if (file.exists()) file.readLines() else emptyList()
        counts =
            lines
                .mapNotNull { it.toLongOrNull() }
                .filter { it in fingerprints }
                .groupingBy { it }
                .eachCountTo(mutableMapOf())
    }

    fun endedApp(album: AlbumFolder): Int = counts[album.fingerprint] ?: 0

    /** Reads [albums] with [read]. Whatever happens, they did no harm if the app is still here. */
    suspend fun during(albums: List<AlbumFolder>, read: suspend () -> Unit) {
        albums.forEach { counts.merge(it.fingerprint, 1, Int::plus) }
        save()
        try {
            read()
        } finally {
            albums.forEach { counts.remove(it.fingerprint) }
            save()
        }
    }

    private fun save() =
        file.writeText(
            counts.entries.joinToString("") { (fingerprint, count) -> "$fingerprint\n".repeat(count) }
        )
}

/**
 * Brings the database up to date with the files. Only opens those of albums that changed. Calls
 * [onScanned] after every complete scan, however quick. Watching [state] can miss those.
 *
 * Runs at every start of the app, so nothing that it comes across may end the app.
 */
class LibraryScanner(
    private val dao: LibraryDao,
    private val attemptsFile: File,
    private val scope: CoroutineScope,
    private val onScanned: suspend () -> Unit,
) {
    private val mutableState = MutableStateFlow<ScanState>(ScanState.Idle)
    val state: StateFlow<ScanState> = mutableState.asStateFlow()

    private var job: Job? = null

    /** Scans [library] and forgets everything outside of it. Replaces a scan that still runs. */
    fun start(library: String) {
        // Without access the folder looks empty, and everything would be forgotten.
        if (!Environment.isExternalStorageManager()) return
        val previous = job
        job =
            scope.launch(Dispatchers.IO) {
                previous?.cancelAndJoin()
                mutableState.value = ScanState.Running(0, 0)
                mutableState.value =
                    try {
                        scan(library)
                        ScanState.Idle
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        ScanState.Failed(e.message ?: e.toString())
                    }
                if (mutableState.value == ScanState.Idle) onScanned()
            }
    }

    private suspend fun scan(library: String) {
        val found = findAlbums(library)
        val known = dao.knownAlbums().associateBy { it.folder }
        val gone = known.keys - found.albums.map { it.path }.toSet()
        gone.chunked(GROUP_SIZE).forEach { dao.deleteAlbums(it) }
        dao.replaceLooseFindings(found.findings.map { it.toEntity(albumFolder = null) })

        val changed = found.albums.filter { it.fingerprint != known[it.path]?.fingerprint }
        val attempts = ReadAttempts(attemptsFile, changed)
        // Those that may have ended the app go last, and one by one to find out which of them did.
        val (suspects, others) = changed.partition { attempts.endedApp(it) > 0 }
        var done = 0
        for (group in others.chunked(GROUP_SIZE) + suspects.map(::listOf)) {
            mutableState.value = ScanState.Running(done, changed.size)
            val isHarmful = group.any { attempts.endedApp(it) >= MAX_ATTEMPTS }
            attempts.during(group) {
                val albums = coroutineScope {
                    group.map { async { read(it, known[it.path]?.addedAt, isHarmful) } }.awaitAll()
                }
                dao.store(albums)
            }
            done += group.size
        }
    }
}

/** An album that can't be read becomes one without songs, which is listed in the report. */
private fun read(folder: AlbumFolder, addedAt: Long?, isHarmful: Boolean): ScannedAlbum =
    if (isHarmful) scanned(folder, skipAlbum(folder, "Obelus closed while reading it"), addedAt)
    else
        try {
            scanned(folder, readAlbum(folder), addedAt)
        } catch (e: Exception) {
            scanned(folder, skipAlbum(folder, e.toString()), addedAt)
        }

private fun scanned(folder: AlbumFolder, album: ReadAlbum, addedAt: Long?): ScannedAlbum {
    val songs = album.tracks.map { it.toEntity(folder.path) }
    // Tracks can disagree, which the report mentions. The first one speaks for the album.
    val first = album.tracks.firstOrNull()
    return ScannedAlbum(
        album =
            Album(
                folder = folder.path,
                fingerprint = folder.fingerprint,
                title = first?.album.orEmpty(),
                artist = first?.albumArtist?.displayName().orEmpty(),
                artistKey = first?.albumArtist?.key().orEmpty(),
                artistSort = first?.albumArtist?.sortName().orEmpty(),
                // Any song that knows it is better than the date of a reissue.
                date =
                    album.tracks.firstNotNullOfOrNull { it.originalDate } ?: first?.date.orEmpty(),
                artwork = songs.firstNotNullOfOrNull { it.artwork },
                songCount = songs.size,
                durationMs = songs.sumOf { it.durationMs },
                // The first scan has only the age of the files to go by.
                addedAt = addedAt ?: folder.songs.maxOf { it.modified.toLong() },
                releaseId = first?.musicbrainz?.release,
                releaseGroupId = first?.musicbrainz?.releaseGroup,
                releaseTypes =
                    album.tracks.firstOrNull { it.releaseTypes.isNotEmpty() }
                        ?.releaseTypes
                        .orEmpty()
                        .joinToString("; "),
            ),
        songs = songs,
        albumArtists =
            first?.albumArtist?.members().orEmpty().mapIndexed { position, member ->
                AlbumArtist(folder.path, position, member.key, member.name, member.sortName)
            },
        artists =
            album.tracks.flatMap { track ->
                track.artist
                    .people()
                    .distinctBy { it.key }
                    .map { SongArtist(track.file.path, it.key, it.name) }
            },
        genres =
            album.tracks.flatMap { track ->
                track.genres.map { SongGenre(track.file.path, it.key, it.name) }
            },
        findings = album.findings.map { it.toEntity(folder.path) },
    )
}

private fun Track.toEntity(albumFolder: String) =
    Song(
        path = file.path,
        albumFolder = albumFolder,
        size = file.size.toLong(),
        modified = file.modified.toLong(),
        format = format.name,
        key = musicbrainz.releaseTrack ?: file.path,
        title = title,
        artist = artist.displayName(),
        album = album,
        albumArtist = albumArtist.displayName(),
        disc = disc.toInt(),
        track = track.toInt(),
        durationMs = duration.toMillis(),
        artwork =
            coverFile?.let { Uri.fromFile(File(it)).toString() }
                ?: if (embeddedPicture) embeddedArtwork(file.path, file.modified.toLong()) else null,
        hasLyrics = embeddedLyrics || file.lyrics != null,
        lyricsFile = file.lyrics,
        recordingId = musicbrainz.recording,
        trackGain = gain.track,
        trackPeak = gain.trackPeak,
        albumGain = gain.album,
        albumPeak = gain.albumPeak,
        r128TrackGain = gain.r128Track?.toInt(),
        r128AlbumGain = gain.r128Album?.toInt(),
    )

private fun Finding.toEntity(albumFolder: String?) =
    ScanFinding(
        albumFolder = albumFolder,
        path = path,
        rank = rank.toInt(),
        heading = heading,
        detail = detail,
    )
