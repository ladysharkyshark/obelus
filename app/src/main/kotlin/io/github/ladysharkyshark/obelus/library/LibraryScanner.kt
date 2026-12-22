package io.github.ladysharkyshark.obelus.library

import android.net.Uri
import android.os.Environment
import io.github.ladysharkyshark.obelus.core.AlbumFolder
import io.github.ladysharkyshark.obelus.core.CoreException
import io.github.ladysharkyshark.obelus.core.Finding
import io.github.ladysharkyshark.obelus.core.Track
import io.github.ladysharkyshark.obelus.core.findAlbums
import io.github.ladysharkyshark.obelus.core.readAlbum
import java.io.File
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

/**
 * Brings the database up to date with the files. Only opens those of albums that changed. Calls
 * [onScanned] after every complete scan, however quick. Watching [state] can miss those.
 */
class LibraryScanner(
    private val dao: LibraryDao,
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
                    } catch (e: CoreException) {
                        ScanState.Failed(e.message.orEmpty())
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
        var done = 0
        for (group in changed.chunked(GROUP_SIZE)) {
            mutableState.value = ScanState.Running(done, changed.size)
            val albums = coroutineScope {
                group.map { async { read(it, known[it.path]?.addedAt) } }.awaitAll()
            }
            dao.store(albums)
            done += group.size
        }
    }
}

private fun read(folder: AlbumFolder, addedAt: Long?): ScannedAlbum {
    val album = readAlbum(folder)
    val coverFile = folder.cover?.let { Uri.fromFile(File(it)).toString() }
    val songs = album.tracks.map { it.toEntity(folder.path, coverFile) }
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
                date = first?.run { originalDate ?: date }.orEmpty(),
                artwork = songs.firstNotNullOfOrNull { it.artwork },
                songCount = songs.size,
                durationMs = songs.sumOf { it.durationMs },
                // The first scan has only the age of the files to go by.
                addedAt = addedAt ?: folder.songs.maxOf { it.modified.toLong() },
                releaseId = first?.musicbrainz?.release,
                releaseGroupId = first?.musicbrainz?.releaseGroup,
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

private fun Track.toEntity(albumFolder: String, coverFile: String?) =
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
            if (embeddedPicture) embeddedArtwork(file.path, file.modified.toLong()) else coverFile,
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
