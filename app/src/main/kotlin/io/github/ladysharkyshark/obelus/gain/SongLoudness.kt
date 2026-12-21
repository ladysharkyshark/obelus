package io.github.ladysharkyshark.obelus.gain

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Upsert
import io.github.ladysharkyshark.obelus.core.Loudness
import io.github.ladysharkyshark.obelus.core.Measurement
import kotlinx.coroutines.flow.Flow

/** What was measured for a song. Kept when the library is read again, as measuring takes long. */
@Entity(tableName = "loudness")
data class SongLoudness(
    @PrimaryKey val path: String,
    /** With [mtime], tells whether the file has changed since. */
    val size: Long,
    val mtime: Long,
    val trackLufs: Float?,
    val trackPeak: Float?,
    val albumLufs: Float?,
    val albumPeak: Float?,
    val error: String?,
) {
    constructor(
        path: String,
        size: Long,
        mtime: Long,
        measured: Measurement,
    ) : this(
        path,
        size,
        mtime,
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
    @Query("SELECT * FROM loudness") fun all(): Flow<List<SongLoudness>>

    @Upsert suspend fun put(songs: List<SongLoudness>)
}
