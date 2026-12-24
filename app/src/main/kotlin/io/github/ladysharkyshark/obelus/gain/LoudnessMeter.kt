package io.github.ladysharkyshark.obelus.gain

import android.os.Process
import io.github.ladysharkyshark.obelus.Log
import io.github.ladysharkyshark.obelus.Settings
import io.github.ladysharkyshark.obelus.core.Format
import io.github.ladysharkyshark.obelus.core.Gain
import io.github.ladysharkyshark.obelus.core.GainMode
import io.github.ladysharkyshark.obelus.core.GainSource
import io.github.ladysharkyshark.obelus.core.albumLevels
import io.github.ladysharkyshark.obelus.core.measureAlbum
import io.github.ladysharkyshark.obelus.core.needsMeasuring
import io.github.ladysharkyshark.obelus.library.Song
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** Which songs to measure, rather than rely on the gain in their tags. */
enum class Measure {
    /** Songs whose gain is missing or can't be trusted. */
    WHERE_NEEDED,
    EVERYTHING,
    /** Use what has been measured already, but don't measure anything more. */
    NOTHING_NEW,
}

/** Knows how loud every song is, and measures the ones whose tags don't say so reliably. */
class LoudnessMeter(private val dao: LoudnessDao, private val settings: Settings) {
    private class Album(val songs: List<Song>, val sources: List<GainSource>)

    /** By folder. */
    private val albums: Flow<Map<String, Album>> =
        combine(dao.songs(), dao.measured()) { songs, measured ->
                val measuredByPath = measured.associateBy(SongLoudness::path)
                songs.groupBy(Song::albumFolder).mapValues { (_, songs) ->
                    Album(songs, songs.map { gainSource(it, measuredByPath[it.path]) })
                }
            }
            .flowOn(Dispatchers.Default)

    /** The levels of every song, by path. */
    val levels: Flow<Map<String, SongLevels>> =
        combine(albums, settings.gainMeasure) { albums, measure ->
                buildMap {
                    for ((folder, album) in albums) {
                        val levels = albumLevels(album.sources, measure == Measure.EVERYTHING)
                        album.songs.zip(levels) { song, level ->
                            put(song.path, SongLevels(folder, level))
                        }
                    }
                }
            }
            .conflate()
            .flowOn(Dispatchers.Default)

    /** One album at a time, because Rust already spreads its songs over several threads. */
    private val measuring = Mutex()

    /** Measures every album that needs it. Can be cancelled between albums without losing any. */
    suspend fun measureAll() = measure { it.values }

    /** Measures the album in this folder, if it needs it. */
    suspend fun measureAlbumIn(folder: String) = measure { listOfNotNull(it[folder]) }

    private suspend fun measure(choose: (Map<String, Album>) -> Collection<Album>) {
        if (settings.gainMode.first() == GainMode.OFF) return
        val measure = settings.gainMeasure.first()
        if (measure == Measure.NOTHING_NEW) return
        for (album in choose(albums.first())) {
            if (needsMeasuring(album.sources, measure == Measure.EVERYTHING)) {
                measuring.withLock { measure(album) }
            }
        }
    }

    private suspend fun measure(album: Album) {
        val measured =
            withContext(Dispatchers.IO) {
                // The threads that Rust starts inherit the priority.
                Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND)
                try {
                    measureAlbum(album.songs.map(Song::path))
                } finally {
                    Process.setThreadPriority(Process.THREAD_PRIORITY_DEFAULT)
                }
            }
        val results = album.songs.zip(measured) { song, it ->
            if (it.error != null) Log.w("LoudnessMeter", "${song.path}: ${it.error}")
            SongLoudness(song.path, song.size, song.modified, it)
        }
        dao.put(results)
    }
}

private fun gainSource(song: Song, measured: SongLoudness?) =
    GainSource(
        format = Format.valueOf(song.format),
        tags =
            Gain(
                track = song.trackGain,
                trackPeak = song.trackPeak,
                album = song.albumGain,
                albumPeak = song.albumPeak,
                r128Track = song.r128TrackGain?.toShort(),
                r128Album = song.r128AlbumGain?.toShort(),
            ),
        measured =
            measured?.takeIf { it.size == song.size && it.modified == song.modified }?.toMeasurement(),
    )
