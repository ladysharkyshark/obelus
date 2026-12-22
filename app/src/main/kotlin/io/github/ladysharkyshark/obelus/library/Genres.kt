package io.github.ladysharkyshark.obelus.library

import androidx.room3.ColumnInfo
import androidx.room3.Dao
import androidx.room3.Entity
import androidx.room3.ForeignKey
import androidx.room3.Insert
import androidx.room3.OnConflictStrategy
import androidx.room3.PrimaryKey
import androidx.room3.Query
import androidx.room3.Transaction
import androidx.room3.Upsert
import io.github.ladysharkyshark.obelus.core.genreFamilies
import io.github.ladysharkyshark.obelus.core.genreFamily
import kotlinx.coroutines.flow.Flow

/**
 * That MusicBrainz has answered about an album, also if it knows no genres. Has no foreign key, so
 * that reading the album again doesn't forget the answer.
 */
@Entity
data class GenreLookup(
    /** The MusicBrainz ID of the release group, or of the release if only that is known. */
    @PrimaryKey val albumId: String,
    val checkedAt: Long,
)

/** A genre from MusicBrainz. Only counts for songs that have none in their tags. */
@Entity(
    primaryKeys = ["albumId", "key"],
    foreignKeys =
        [
            ForeignKey(
                entity = GenreLookup::class,
                parentColumns = ["albumId"],
                childColumns = ["albumId"],
                onDelete = ForeignKey.CASCADE,
            )
        ],
)
data class FoundGenre(
    val albumId: String,
    @ColumnInfo(index = true) val key: String,
    val name: String,
    /** How many people voted for it there. */
    val votes: Int,
)

/** The family that the user moved a genre to. */
@Entity
data class GenreChoice(
    @PrimaryKey val genreKey: String,
    /** The same as [genreKey] for a family of its own. */
    val familyKey: String,
)

/** The genres of every song: those of its tags, or else those that were looked up. */
internal const val GENRES_OF_SONGS =
    """
    (
        SELECT songPath, `key`, name, rowid AS position FROM SongGenre
        UNION ALL
        SELECT Song.path, FoundGenre.key, FoundGenre.name, -FoundGenre.votes FROM FoundGenre
        JOIN Album ON IFNULL(Album.releaseGroupId, Album.releaseId) = FoundGenre.albumId
        JOIN Song ON Song.albumFolder = Album.folder
        WHERE NOT EXISTS (SELECT * FROM SongGenre WHERE SongGenre.songPath = Song.path)
    )
    """

/** The albums to look up, by [GenreLookup.albumId]. Without an ID there is nothing to ask for. */
private const val ALBUMS_WITHOUT_GENRES =
    """
    (
        SELECT IFNULL(releaseGroupId, releaseId) AS albumId, MIN(artistKey) AS artistKey FROM Album
        WHERE IFNULL(releaseGroupId, releaseId) IS NOT NULL AND EXISTS (
            SELECT * FROM Song WHERE Song.albumFolder = Album.folder
            AND NOT EXISTS (SELECT * FROM SongGenre WHERE SongGenre.songPath = Song.path)
        )
        GROUP BY IFNULL(releaseGroupId, releaseId)
    )
    """

data class AlbumWithoutGenres(val albumId: String, val artistKey: String)

/** How many albums have songs without genres, and what came of looking those up. */
data class GenreLookupCounts(val missing: Int, val checked: Int, val found: Int)

@Dao
interface GenreDao {
    /** Leaves out those that were asked about since [before], or with success. */
    @Query(
        """
        SELECT * FROM $ALBUMS_WITHOUT_GENRES AS missing WHERE NOT EXISTS (
            SELECT * FROM GenreLookup WHERE GenreLookup.albumId = missing.albumId AND (
                checkedAt >= :before OR
                EXISTS (SELECT * FROM FoundGenre WHERE FoundGenre.albumId = missing.albumId)
            )
        )
        ORDER BY albumId
        """
    )
    suspend fun toLookUp(before: Long): List<AlbumWithoutGenres>

    @Query(
        """
        SELECT COUNT(*) AS missing,
            COUNT((SELECT albumId FROM GenreLookup WHERE albumId = missing.albumId)) AS checked,
            COUNT((SELECT albumId FROM FoundGenre WHERE albumId = missing.albumId)) AS found
        FROM $ALBUMS_WITHOUT_GENRES AS missing
        """
    )
    fun counts(): Flow<GenreLookupCounts>

    @Transaction
    suspend fun store(lookups: List<GenreLookup>, genres: List<FoundGenre>) {
        forget(lookups.map { it.albumId })
        insertLookups(lookups)
        insertGenres(genres)
    }

    // Also deletes the genres.
    @Query("DELETE FROM GenreLookup WHERE albumId IN (:albumIds)")
    suspend fun forget(albumIds: List<String>)

    /** Makes [toLookUp] return those again for which nothing was found. */
    @Query("DELETE FROM GenreLookup WHERE albumId NOT IN (SELECT albumId FROM FoundGenre)")
    suspend fun forgetFailures()

    @Insert suspend fun insertLookups(lookups: List<GenreLookup>)

    @Insert suspend fun insertGenres(genres: List<FoundGenre>)

    @Query("SELECT * FROM GenreChoice") fun choices(): Flow<List<GenreChoice>>

    @Query("SELECT * FROM GenreChoice") suspend fun allChoices(): List<GenreChoice>

    /** Leaves out genres that already have a choice, and returns -1 for those. */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun addChoices(choices: List<GenreChoice>): List<Long>

    @Upsert suspend fun choose(choice: GenreChoice)

    @Query("DELETE FROM GenreChoice WHERE genreKey = :genreKey")
    suspend fun forgetChoice(genreKey: String)
}

/** Genres that belong together, the most common ones first. */
data class GenreFamily(
    val key: String,
    val name: String,
    val genres: List<Genre>,
    val albums: List<Album>,
)

/** [unsorted] are the genres that nobody knows the family of. */
data class GenreGroups(val families: List<GenreFamily>, val unsorted: List<Genre>)

/**
 * Sorts [genres] into families. What the user chose goes before what the app knows. The albums of a
 * family are in the order of [albums].
 */
fun groups(genres: List<Genre>, choices: List<GenreChoice>, albums: List<Album>): GenreGroups {
    val chosen = choices.associate { it.genreKey to it.familyKey }
    val names = genreFamilies().associate { it.key to it.name }
    val byFamily = genres.groupBy { chosen[it.key] ?: genreFamily(it.name)?.key }
    val families =
        byFamily.mapNotNull { (key, genres) ->
            if (key == null) return@mapNotNull null
            val folders = genres.flatMap { it.albums }.map { it.folder }.toSet()
            GenreFamily(
                key = key,
                name = names[key] ?: genres.first().name,
                genres = genres,
                albums = albums.filter { it.folder in folders },
            )
        }
    return GenreGroups(
        families.sortedWith(
            compareByDescending<GenreFamily> { it.albums.size }.thenBy(nameOrder()) { it.name }
        ),
        byFamily[null].orEmpty(),
    )
}
