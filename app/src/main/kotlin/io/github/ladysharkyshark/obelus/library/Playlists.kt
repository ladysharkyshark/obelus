package io.github.ladysharkyshark.obelus.library

import androidx.room3.ColumnInfo
import androidx.room3.Dao
import androidx.room3.Embedded
import androidx.room3.Entity
import androidx.room3.ForeignKey
import androidx.room3.Insert
import androidx.room3.PrimaryKey
import androidx.room3.Query
import androidx.room3.Transaction
import kotlinx.coroutines.flow.Flow

/** A list that was put together by hand. */
@Entity
data class Playlist(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val createdAt: Long,
    /** When its name, its songs or their order last changed. */
    val changedAt: Long,
    /** Its place among the others, which only changes by hand. Can be negative and have gaps. */
    @ColumnInfo(defaultValue = "0") val position: Int = 0,
)

/**
 * A place in a playlist. Like a [Favorite] it has no foreign key to the song, and outlives it. What
 * it says about the song is from when it was added, and names the song while its file is missing.
 */
@Entity(
    foreignKeys =
        [
            ForeignKey(
                entity = Playlist::class,
                parentColumns = ["id"],
                childColumns = ["playlistId"],
                onDelete = ForeignKey.CASCADE,
            )
        ]
)
data class PlaylistSong(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(index = true) val playlistId: Long,
    /** Only for sorting: there are gaps where songs were removed. */
    val position: Int,
    val songKey: String,
    /** Finds the song if its key changes, for example because it gets a MusicBrainz ID. */
    val lastPath: String,
    val lastTitle: String,
    val lastArtist: String,
    val lastAlbum: String,
    val addedAt: Long,
)

/** [song] is null while no file in the library has it. */
data class PlaylistEntry(@Embedded val place: PlaylistSong, @Embedded val song: Song?)

/** Counts only the songs that can be played. */
data class PlaylistSummary(
    @Embedded val playlist: Playlist,
    val songCount: Int,
    val durationMs: Long,
)

data class PlaylistCover(val playlistId: Long, val artwork: String, val position: Int)

/** The song at a `place`. If several files have the same key, preferably the one that was added. */
private const val SONG_AT_PLACE =
    """
    Song ON Song.path = COALESCE(
        (SELECT path FROM Song AS same WHERE same.key = place.songKey AND same.path = place.lastPath),
        (SELECT MIN(path) FROM Song AS same WHERE same.key = place.songKey),
        place.lastPath
    )
    """

@Dao
interface PlaylistDao {
    @Query(
        """
        SELECT Playlist.*, COUNT(Song.path) AS songCount,
            IFNULL(SUM(Song.durationMs), 0) AS durationMs
        FROM Playlist LEFT JOIN PlaylistSong AS place ON place.playlistId = Playlist.id
        LEFT JOIN $SONG_AT_PLACE
        GROUP BY Playlist.id ORDER BY Playlist.changedAt DESC, Playlist.id DESC
        """
    )
    fun recentFirst(): Flow<List<PlaylistSummary>>

    /** One cover for each album in each playlist, in the order of the songs. */
    @Query(
        """
        SELECT place.playlistId, Song.artwork, MIN(place.position) AS position
        FROM PlaylistSong AS place JOIN $SONG_AT_PLACE
        WHERE Song.artwork IS NOT NULL
        GROUP BY place.playlistId, Song.albumFolder ORDER BY place.playlistId, MIN(place.position)
        """
    )
    fun covers(): Flow<List<PlaylistCover>>

    @Query("SELECT * FROM Playlist WHERE id = :id") fun playlist(id: Long): Flow<Playlist?>

    @Query(
        """
        SELECT place.*, Song.* FROM PlaylistSong AS place LEFT JOIN $SONG_AT_PLACE
        WHERE place.playlistId = :id ORDER BY place.position
        """
    )
    fun entries(id: Long): Flow<List<PlaylistEntry>>

    @Query("SELECT id FROM Playlist WHERE name = :name ORDER BY id LIMIT 1")
    suspend fun named(name: String): Long?

    @Query("SELECT * FROM PlaylistSong WHERE playlistId = :id ORDER BY position")
    suspend fun places(id: Long): List<PlaylistSong>

    @Query("SELECT songKey FROM PlaylistSong WHERE playlistId = :id")
    suspend fun songKeys(id: Long): List<String>

    /** Returns the ID of the new playlist. */
    @Transaction
    suspend fun create(name: String, songs: List<Song>, now: Long): Long {
        val id = addOnTop(Playlist(name = name, createdAt = now, changedAt = now))
        append(id, songs, now)
        return id
    }

    /** Returns the ID of the new playlist. */
    @Transaction
    suspend fun addOnTop(playlist: Playlist): Long {
        val first = allPlaylists().firstOrNull() ?: return insert(playlist)
        return insert(playlist.copy(position = first.position - 1))
    }

    /** Puts [songs] at the end. */
    @Transaction
    suspend fun append(id: Long, songs: List<Song>, now: Long) {
        if (songs.isEmpty()) return
        val start = endOf(id)
        insert(
            songs.mapIndexed { index, song ->
                PlaylistSong(
                    playlistId = id,
                    position = start + index,
                    songKey = song.key,
                    lastPath = song.path,
                    lastTitle = song.title,
                    lastArtist = song.artist,
                    lastAlbum = song.album,
                    addedAt = now,
                )
            }
        )
        touch(id, now)
    }

    @Query("UPDATE Playlist SET name = :name, changedAt = :now WHERE id = :id")
    suspend fun rename(id: Long, name: String, now: Long)

    /** Also deletes its places. */
    @Query("DELETE FROM Playlist WHERE id = :id") suspend fun delete(id: Long)

    /**
     * Turns the places [before] into those [after], which can be fewer. Leaves alone what was added
     * in the meantime.
     */
    @Transaction
    suspend fun rearrange(id: Long, before: List<Long>, after: List<Long>, now: Long) {
        for (gone in before - after.toSet()) deletePlace(gone)
        after.forEachIndexed { position, place -> movePlace(place, position) }
        touch(id, now)
    }

    /** Sorts the playlists themselves. Those that were added in the meantime stay on top. */
    @Transaction
    suspend fun sort(ids: List<Long>) {
        ids.forEachIndexed { position, id -> movePlaylist(id, position) }
    }

    @Query("UPDATE Playlist SET position = :position WHERE id = :id AND position != :position")
    suspend fun movePlaylist(id: Long, position: Int)

    /** In the order that was made by hand. */
    @Query("SELECT * FROM Playlist ORDER BY position, id DESC")
    suspend fun allPlaylists(): List<Playlist>

    @Query("SELECT * FROM PlaylistSong ORDER BY playlistId, position")
    suspend fun allPlaces(): List<PlaylistSong>

    /**
     * Adds those [playlists] that aren't there yet below the others, and returns how many. One that was changed or
     * renamed since stays as it is now, because removing songs from it was a choice.
     */
    @Transaction
    suspend fun merge(playlists: Map<Playlist, List<PlaylistSong>>): Int {
        fun identity(playlist: Playlist) = playlist.createdAt to playlist.name
        val given = playlists.keys.map(::identity).toSet()
        val known = allPlaylists()
        val knownIdentities = known.map(::identity).toSet()
        // An import creates several at the same time, so the time alone only identifies those whose
        // name is no longer the one in the backup.
        val renamed = known.filter { identity(it) !in given }.map { it.createdAt }.toSet()
        val new =
            playlists.filterKeys { identity(it) !in knownIdentities && it.createdAt !in renamed }
        val end = known.lastOrNull()?.let { it.position + 1 } ?: 0
        new.entries.forEachIndexed { index, (playlist, places) ->
            val id = insert(playlist.copy(position = end + index))
            insert(places.map { it.copy(playlistId = id) })
        }
        return new.size
    }

    @Query("SELECT IFNULL(MAX(position) + 1, 0) FROM PlaylistSong WHERE playlistId = :id")
    suspend fun endOf(id: Long): Int

    @Query("UPDATE Playlist SET changedAt = :now WHERE id = :id")
    suspend fun touch(id: Long, now: Long)

    @Query("DELETE FROM PlaylistSong WHERE id = :place") suspend fun deletePlace(place: Long)

    @Query("UPDATE PlaylistSong SET position = :position WHERE id = :place AND position != :position")
    suspend fun movePlace(place: Long, position: Int)

    @Insert suspend fun insert(playlist: Playlist): Long

    @Insert suspend fun insert(songs: List<PlaylistSong>)
}
