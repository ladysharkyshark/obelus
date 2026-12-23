package io.github.ladysharkyshark.obelus.library

import androidx.room3.Dao
import androidx.room3.Embedded
import androidx.room3.Entity
import androidx.room3.PrimaryKey
import androidx.room3.Query
import androidx.room3.Upsert
import kotlinx.coroutines.flow.Flow

/**
 * What ListenBrainz said about a recording. Has no foreign key, so that reading the album again
 * doesn't forget the answer.
 */
@Entity
data class Popularity(
    @PrimaryKey val recordingId: String,
    /** By everybody there together. Zero if it is unknown. */
    val listens: Long,
    val checkedAt: Long,
)

data class PopularSong(@Embedded val song: Song, val listens: Long)

@Dao
interface PopularityDao {
    /** The recordings of all songs, except for those that were asked about since [before]. */
    @Query(
        """
        SELECT DISTINCT recordingId FROM Song WHERE recordingId IS NOT NULL AND NOT EXISTS (
            SELECT * FROM Popularity
            WHERE Popularity.recordingId = Song.recordingId AND checkedAt >= :before
        )
        ORDER BY recordingId
        """
    )
    suspend fun toLookUp(before: Long): List<String>

    @Upsert suspend fun store(answers: List<Popularity>)

    /**
     * Songs that the artist with these [keys] performs on, most popular first. A recording that is
     * on several albums is there once: from [ownAlbums] if possible, and from the oldest of them.
     */
    @Query(
        """
        SELECT Song.*, Popularity.listens, MIN(
            (Song.albumFolder NOT IN (:ownAlbums))
                || IFNULL(NULLIF(Album.date, ''), '9') || Song.path
        ) AS place
        FROM Song
        JOIN Album ON Album.folder = Song.albumFolder
        JOIN Popularity ON Popularity.recordingId = Song.recordingId
        WHERE Song.path IN (SELECT songPath FROM SongArtist WHERE `key` IN (:keys))
            AND Popularity.listens > 0
        GROUP BY Song.recordingId ORDER BY Popularity.listens DESC, Song.recordingId LIMIT :limit
        """
    )
    fun popularSongs(
        keys: List<String>,
        ownAlbums: List<String>,
        limit: Int,
    ): Flow<List<PopularSong>>
}
