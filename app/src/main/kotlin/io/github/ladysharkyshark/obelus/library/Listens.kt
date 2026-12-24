package io.github.ladysharkyshark.obelus.library

import androidx.room3.Dao
import androidx.room3.Embedded
import androidx.room3.Query
import kotlinx.coroutines.flow.Flow

/** What ListenBrainz asks for: at least half of the song, or four minutes. */
private const val LISTENED =
    "(Play.listenedMs >= 240000 OR (Play.durationMs > 0 AND Play.listenedMs * 2 >= Play.durationMs))"

/** A [play] with the MusicBrainz IDs of its song, as far as that is still in the library. */
data class Listen(
    @Embedded val play: Play,
    val recordingId: String?,
    val releaseId: String?,
    val releaseGroupId: String?,
)

data class FavoriteRecording(val recordingId: String, val songKey: String)

/** What can be sent to ListenBrainz. */
@Dao
interface ListenDao {
    /**
     * In the order in which they were stored, starting after the play [after]. A play that is still
     * going on is there as soon as it was heard for long enough.
     */
    @Query(
        """
        SELECT Play.*, song.recordingId, Album.releaseId, Album.releaseGroupId FROM Play
        LEFT JOIN $SONG_BY_KEY AS song ON song.key = Play.songKey
        LEFT JOIN Album ON Album.folder = song.albumFolder
        WHERE Play.id > :after AND $LISTENED AND $HEARD ORDER BY Play.id LIMIT :limit
        """
    )
    suspend fun listens(after: Long, asleep: Boolean, limit: Int): List<Listen>

    @Query("SELECT COUNT(*) FROM Play WHERE id > :after AND $LISTENED AND $HEARD")
    fun count(after: Long, asleep: Boolean): Flow<Int>

    /** The ID of the latest play that is a listen. */
    @Query("SELECT MAX(id) FROM Play WHERE $LISTENED AND $HEARD")
    fun latest(asleep: Boolean): Flow<Long?>

    /** Favorites that are in the library and have the ID of a recording, oldest first. */
    @Query(
        """
        SELECT Song.recordingId, Favorite.songKey FROM Favorite
        JOIN Song ON Song.key = Favorite.songKey WHERE Song.recordingId IS NOT NULL
        GROUP BY Song.recordingId ORDER BY MIN(Favorite.addedAt), Song.recordingId
        """
    )
    fun favoriteRecordings(): Flow<List<FavoriteRecording>>
}
