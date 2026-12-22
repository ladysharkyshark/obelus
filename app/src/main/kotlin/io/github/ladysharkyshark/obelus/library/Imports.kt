package io.github.ladysharkyshark.obelus.library

import androidx.room3.ColumnInfo
import androidx.room3.Dao
import androidx.room3.Embedded
import androidx.room3.Entity
import androidx.room3.ForeignKey
import androidx.room3.Insert
import androidx.room3.PrimaryKey
import androidx.room3.Query
import androidx.room3.Relation
import androidx.room3.Transaction
import kotlinx.coroutines.flow.Flow

/**
 * A song that was played in another app, which only counted. Kept apart from [Play], because it isn't
 * known when each play was. Like a [Play] it names the song by itself in case there is no file.
 */
@Entity
data class ImportedSong(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    /** Several can have the same key, if the other app knew several files of one song. */
    @ColumnInfo(index = true) val songKey: String,
    val title: String,
    val artist: String,
    val album: String,
    val albumArtist: String,
    val durationMs: Long,
    /** Zero if it is unknown. */
    val lastPlayedAt: Long,
)

/**
 * How often it was played in a month. No play is in two rows, so they can be added up: those that are
 * known only by year have [month] 0, and those that are known only to have happened [year] 0 as well.
 */
@Entity(
    primaryKeys = ["songId", "year", "month"],
    foreignKeys =
        [
            ForeignKey(
                entity = ImportedSong::class,
                parentColumns = ["id"],
                childColumns = ["songId"],
                onDelete = ForeignKey.CASCADE,
            )
        ],
)
data class ImportedPlays(
    val songId: Long,
    val year: Int,
    /** From 1 to 12. */
    val month: Int,
    val plays: Int,
)

data class ImportedSongWithPlays(
    @Embedded val song: ImportedSong,
    @Relation(parentColumns = ["id"], entityColumns = ["songId"]) val plays: List<ImportedPlays>,
)

/** [listenedMs] is an estimate, as if every play had been from start to end. */
data class ImportedMonth(val year: Int, val month: Int, val plays: Int, val listenedMs: Long)

data class ImportedTotal(val songs: Int, val plays: Int)

@Dao
interface ImportDao {
    /** Replaces what was imported before, so that nothing counts twice. The IDs are new ones. */
    @Transaction
    suspend fun replace(songs: List<ImportedSongWithPlays>) {
        clear()
        val ids = insertSongs(songs.map { it.song.copy(id = 0) })
        insertPlays(ids.zip(songs) { id, song -> song.plays.map { it.copy(songId = id) } }.flatten())
    }

    /**
     * Stores [songs] only if nothing was imported yet, because two imports can't be told apart from
     * one that was repeated. Returns the number of new plays.
     */
    @Transaction
    suspend fun addIfNone(songs: List<ImportedSongWithPlays>): Int {
        if (all().isNotEmpty()) return 0
        replace(songs)
        return songs.sumOf { song -> song.plays.sumOf { it.plays } }
    }

    @Transaction
    @Query("SELECT * FROM ImportedSong ORDER BY id")
    suspend fun all(): List<ImportedSongWithPlays>

    @Query("SELECT COUNT(DISTINCT songId) AS songs, IFNULL(SUM(plays), 0) AS plays FROM ImportedPlays")
    fun total(): Flow<ImportedTotal>

    /** Months with imported plays from [since] to before [until]. See [Span]. */
    @Query(
        """
        SELECT year, month, SUM(plays) AS plays, SUM(plays * durationMs) AS listenedMs
        FROM ImportedPlays JOIN ImportedSong ON ImportedSong.id = songId
        WHERE year * 100 + month >= :since AND year * 100 + month < :until
        GROUP BY year, month ORDER BY year, month
        """
    )
    fun months(since: Int, until: Int): Flow<List<ImportedMonth>>

    // Also deletes their plays.
    @Query("DELETE FROM ImportedSong") suspend fun clear()

    @Insert suspend fun insertSongs(songs: List<ImportedSong>): List<Long>

    @Insert suspend fun insertPlays(plays: List<ImportedPlays>)
}
