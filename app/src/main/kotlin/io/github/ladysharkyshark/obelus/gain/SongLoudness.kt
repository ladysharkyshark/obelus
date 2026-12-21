package io.github.ladysharkyshark.obelus.gain

import androidx.room3.Dao
import androidx.room3.Entity
import androidx.room3.PrimaryKey
import androidx.room3.Query
import androidx.room3.Upsert
import io.github.ladysharkyshark.obelus.core.Loudness
import io.github.ladysharkyshark.obelus.core.Measurement
import io.github.ladysharkyshark.obelus.library.Song
import kotlinx.coroutines.flow.Flow

/** What was measured for a song. Kept when the library is read again, as measuring takes long. */
@Entity(tableName = "loudness")
data class SongLoudness(
    @PrimaryKey val path: String,
    /** With [modified], tells whether the file has changed since. */
    val size: Long,
    val modified: Long,
    val trackLufs: Float?,
    val trackPeak: Float?,
    val albumLufs: Float?,
    val albumPeak: Float?,
    val error: String?,
) {
    constructor(
        path: String,
        size: Long,
        modified: Long,
        measured: Measurement,
    ) : this(
        path,
        size,
        modified,
        measured.track?.lufs,
        measured.track?.peak,
        measured.album?.lufs,
        measured.album?.peak,
        measured.error,
    )

    fun toMeasurement() =
        Measurement(loudness(trackLufs, trackPeak), loudness(albumLufs, albumPeak), error)

    private fun loudness(lufs: Float?, peak: Float?): Loudness? =
        if (lufs != null && peak != null) Loudness(lufs, peak) else null
}

@Dao
interface LoudnessDao {
    @Query("SELECT * FROM song ORDER BY path") fun songs(): Flow<List<Song>>

    @Query("SELECT * FROM loudness") fun measured(): Flow<List<SongLoudness>>

    @Upsert suspend fun put(songs: List<SongLoudness>)
}
