package io.github.ladysharkyshark.obelus.library

import androidx.room3.Dao
import androidx.room3.Embedded
import androidx.room3.Insert
import androidx.room3.OnConflictStrategy
import androidx.room3.Query
import androidx.room3.Transaction
import androidx.room3.Upsert
import kotlinx.coroutines.flow.Flow

/** An album as read by the scanner, ready to be stored. */
data class ScannedAlbum(
    val album: Album,
    val songs: List<Song>,
    val albumArtists: List<AlbumArtist>,
    val artists: List<SongArtist>,
    val genres: List<SongGenre>,
    val findings: List<ScanFinding>,
)

data class KnownAlbum(val folder: String, val fingerprint: Long, val addedAt: Long)

data class ArtistName(val key: String, val name: String)

data class GenreName(val key: String, val name: String)

data class GenreAlbum(val key: String, val name: String, val albumFolder: String, val songs: Int)

@Dao
interface LibraryDao {
    @Query("SELECT * FROM Album WHERE songCount > 0") fun albums(): Flow<List<Album>>

    @Query("SELECT * FROM AlbumArtist ORDER BY albumFolder, position")
    fun albumArtists(): Flow<List<AlbumArtist>>

    /** Everyone who performs on any song, in every spelling. */
    @Query("SELECT DISTINCT `key`, name FROM SongArtist ORDER BY name")
    fun songArtists(): Flow<List<ArtistName>>

    @Query("SELECT * FROM Song WHERE path = :path") fun song(path: String): Flow<Song?>

    @Query("SELECT * FROM Song") suspend fun allSongs(): List<Song>

    @Query("SELECT * FROM Album WHERE folder = :folder")
    suspend fun findAlbum(folder: String): Album?

    @Query("SELECT * FROM Song WHERE path = :path") suspend fun findSong(path: String): Song?

    @Query("SELECT * FROM Song WHERE path IN (:paths)")
    suspend fun findSongs(paths: List<String>): List<Song>

    @Query("SELECT * FROM Song ORDER BY RANDOM() LIMIT :limit")
    suspend fun randomSongs(limit: Int): List<Song>

    @Query("SELECT EXISTS (SELECT * FROM Song)") suspend fun hasSongs(): Boolean

    @Query("SELECT * FROM Song WHERE albumFolder = :folder ORDER BY disc, track, path")
    fun songsOfAlbum(folder: String): Flow<List<Song>>

    @Query("SELECT * FROM Song WHERE albumFolder IN (:folders) ORDER BY disc, track, path")
    suspend fun songsOfAlbums(folders: List<String>): List<Song>

    /** Everyone who performs on a song. */
    @Query("SELECT `key`, name FROM SongArtist WHERE songPath = :path ORDER BY rowid")
    fun artistsOfSong(path: String): Flow<List<ArtistName>>

    @Query("SELECT name FROM SongArtist WHERE `key` IN (:keys) LIMIT 1")
    fun nameOfArtist(keys: List<String>): Flow<String?>

    /** Songs that the artist with these [keys] performs on, except for those on [ownAlbums]. */
    @Query(
        """
        SELECT Song.* FROM Song
        JOIN Album ON Album.folder = Song.albumFolder
        WHERE Song.path IN (SELECT songPath FROM SongArtist WHERE `key` IN (:keys))
            AND Song.albumFolder NOT IN (:ownAlbums)
        ORDER BY Album.date DESC, Song.albumFolder, Song.disc, Song.track
        """
    )
    fun appearances(keys: List<String>, ownAlbums: List<String>): Flow<List<Song>>

    /** Every spelling of every genre, with the albums that use it. */
    @Query(
        """
        SELECT genre.key, genre.name, Song.albumFolder, COUNT(*) AS songs
        FROM $GENRES_OF_SONGS AS genre JOIN Song ON Song.path = genre.songPath
        GROUP BY genre.key, genre.name, Song.albumFolder
        """
    )
    fun genres(): Flow<List<GenreAlbum>>

    @Query(
        """
        SELECT * FROM Song
        WHERE path IN (SELECT songPath FROM $GENRES_OF_SONGS WHERE `key` IN (:genreKeys))
        ORDER BY albumFolder, disc, track
        """
    )
    suspend fun songsOfGenres(genreKeys: List<String>): List<Song>

    /** Those of the most songs first. */
    @Query(
        """
        SELECT genre.key, genre.name FROM $GENRES_OF_SONGS AS genre
        JOIN Song ON Song.path = genre.songPath
        WHERE Song.albumFolder IN (:folders)
        GROUP BY genre.key ORDER BY COUNT(*) DESC, MIN(genre.position)
        """
    )
    fun genresOfAlbums(folders: List<String>): Flow<List<GenreName>>

    /** The genres of all songs that the artist with these [keys] performs on. */
    @Query(
        """
        SELECT genre.key, genre.name FROM $GENRES_OF_SONGS AS genre
        WHERE genre.songPath IN (SELECT songPath FROM SongArtist WHERE `key` IN (:keys))
        GROUP BY genre.key ORDER BY COUNT(*) DESC, MIN(genre.position)
        """
    )
    fun genresOfPerformer(keys: List<String>): Flow<List<GenreName>>

    @Query("SELECT `key`, name FROM $GENRES_OF_SONGS WHERE songPath = :path ORDER BY position")
    fun genresOfSong(path: String): Flow<List<GenreName>>

    @Query(
        """
        SELECT Song.path, Song.title, Song.album,
            Song.artist || ' ' || Song.albumArtist || ' ' || Album.artistSort || ' ' || IFNULL(
                (SELECT GROUP_CONCAT(name, ' ') FROM SongArtist WHERE songPath = Song.path), ''
            ) AS people
        FROM Song JOIN Album ON Album.folder = Song.albumFolder
        ORDER BY Song.path
        """
    )
    fun searchable(): Flow<List<SearchableSong>>

    @Query("SELECT * FROM ScanFinding ORDER BY rank, detail, path")
    fun findings(): Flow<List<ScanFinding>>

    /** What was noticed about a song, or about its whole album. */
    @Query("SELECT * FROM ScanFinding WHERE path IN (:path, :albumFolder) ORDER BY rank, detail")
    fun findingsOfSong(path: String, albumFolder: String): Flow<List<ScanFinding>>

    @Query("SELECT folder, fingerprint, addedAt FROM Album")
    suspend fun knownAlbums(): List<KnownAlbum>

    @Transaction
    suspend fun store(albums: List<ScannedAlbum>) {
        deleteAlbums(albums.map { it.album.folder })
        insertAlbums(albums.map { it.album })
        insertSongs(albums.flatMap { it.songs })
        insertAlbumArtists(albums.flatMap { it.albumArtists })
        insertArtists(albums.flatMap { it.artists })
        insertGenres(albums.flatMap { it.genres })
        insertFindings(albums.flatMap { it.findings })
    }

    /** Replaces what was found outside of any album. */
    @Transaction
    suspend fun replaceLooseFindings(findings: List<ScanFinding>) {
        deleteLooseFindings()
        insertFindings(findings)
    }

    // Also deletes the songs of the albums, and everything that belongs to those.
    @Query("DELETE FROM Album WHERE folder IN (:folders)")
    suspend fun deleteAlbums(folders: List<String>)

    @Query("DELETE FROM ScanFinding WHERE albumFolder IS NULL") suspend fun deleteLooseFindings()

    @Insert suspend fun insertAlbums(albums: List<Album>)

    @Insert suspend fun insertSongs(songs: List<Song>)

    @Insert suspend fun insertAlbumArtists(artists: List<AlbumArtist>)

    @Insert suspend fun insertArtists(artists: List<SongArtist>)

    @Insert suspend fun insertGenres(genres: List<SongGenre>)

    @Insert suspend fun insertFindings(findings: List<ScanFinding>)
}

data class PlayedSong(@Embedded val song: Song, val plays: Int)

/** What was listened to, and for how long. */
data class ListeningTime(
    /** Identifies its page. Null if the library no longer has it. */
    val key: String?,
    val name: String,
    /** Only for albums. */
    val artist: String?,
    val artwork: String?,
    val listenedMs: Long,
)

/** A song that was heard, which has no [song] if the library no longer has it. */
data class HeardSong(
    @Embedded val song: Song?,
    val heardKey: String,
    val heardTitle: String,
    val heardArtist: String,
    val heardAlbum: String,
    val heardAlbumArtist: String,
    val listenedMs: Long,
    val plays: Int,
) {
    val title
        get() = song?.title ?: heardTitle

    val artist
        get() = song?.artist ?: heardArtist
}

/** The day is written "2026-12-21", in the phone's time zone. */
data class DayTotal(val day: String, val listenedMs: Long)

/** The hour is from 0 to 23, in the phone's time zone. */
data class HourTotal(val hour: Int, val listenedMs: Long)

/** Everything that listening left behind. */
data class History(val plays: List<Play>, val favorites: List<Favorite>)

/** How much was new in what was merged. */
data class Merged(
    val plays: Int,
    val favorites: Int,
    val playlists: Int = 0,
    val genreFamilies: Int = 0,
)

/** The condition of a [io.github.ladysharkyshark.obelus.PlayRule], for its two values. */
private const val COUNTS =
    "(Play.listenedMs >= :ms OR (:percent > 0 AND Play.listenedMs * 100 >= Play.durationMs * :percent))"

/** Leaves out what played while the phone's owner was asleep, unless the settings want it. */
internal const val HEARD = "(:asleep OR NOT Play.asleep)"

/** All plays that count, and when the last of them was. */
private const val PLAYS =
    """
    (
        SELECT songKey, 1 AS plays, startedAt AS lastPlayedAt FROM Play WHERE $COUNTS AND $HEARD
        UNION ALL
        SELECT songKey, plays, lastPlayedAt FROM ImportedSong JOIN ImportedPlays ON songId = id
    )
    """

/** One row per song key. The same track can exist twice, for example as FLAC and as Opus. */
internal const val SONG_BY_KEY = "(SELECT *, MIN(path) FROM Song GROUP BY key)"

@Dao
interface ListeningDao {
    @Query(
        "SELECT song.* FROM $SONG_BY_KEY AS song JOIN Favorite ON songKey = key ORDER BY addedAt DESC"
    )
    fun favorites(): Flow<List<Song>>

    /** Favorites from before [before] that were not played since, longest forgotten first. */
    @Query(
        """
        SELECT song.* FROM $SONG_BY_KEY AS song JOIN Favorite ON Favorite.songKey = song.key
        LEFT JOIN $PLAYS AS played ON played.songKey = song.key
        WHERE Favorite.addedAt < :before
        GROUP BY song.key HAVING IFNULL(MAX(played.lastPlayedAt), 0) < :before
        ORDER BY MAX(IFNULL(MAX(played.lastPlayedAt), 0), Favorite.addedAt)
        """
    )
    fun forgottenFavorites(
        before: Long,
        ms: Long,
        percent: Int,
        asleep: Boolean,
    ): Flow<List<Song>>

    @Query("SELECT EXISTS (SELECT * FROM Favorite WHERE songKey = :songKey)")
    fun isFavorite(songKey: String): Flow<Boolean>

    @Query("SELECT songKey FROM Favorite") fun favoriteKeys(): Flow<List<String>>

    /** Keeps the date of songs that already are favorites. */
    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun addFavorite(favorite: Favorite)

    @Query("DELETE FROM Favorite WHERE songKey = :songKey")
    suspend fun removeFavorite(songKey: String)

    /** Returns those that were favorites, for [addFavorites] to bring them back as they were. */
    @Transaction
    suspend fun removeFavorites(songKeys: Set<String>): List<Favorite> {
        val removed = allFavorites().filter { it.songKey in songKeys }
        for (favorite in removed) removeFavorite(favorite.songKey)
        return removed
    }

    /** The result has -1 in the places of those that already were favorites. */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun addFavorites(favorites: List<Favorite>): List<Long>

    @Query("SELECT * FROM Favorite ORDER BY addedAt, songKey")
    suspend fun allFavorites(): List<Favorite>

    @Insert suspend fun startPlay(play: Play): Long

    @Insert suspend fun insertPlays(plays: List<Play>)

    @Query("SELECT * FROM Play ORDER BY id") suspend fun allPlays(): List<Play>

    @Transaction suspend fun history() = History(allPlays(), allFavorites())

    /**
     * Adds those [plays] and [favorites] that aren't there yet. A play that was backed up while it
     * went on gets the longer of both times, and one that played to a sleeper in either stays that.
     */
    @Transaction
    suspend fun merge(plays: List<Play>, favorites: List<Favorite>): Merged {
        // Not by the key, because that can change when the music moves to another folder.
        fun identity(play: Play) = listOf(play.startedAt, play.title, play.artist, play.album)
        val known = allPlays().associateBy(::identity)
        val (new, old) =
            plays
                .groupBy(::identity)
                .map { (identity, same) -> same.maxBy { it.listenedMs } to known[identity] }
                .partition { (_, known) -> known == null }
        insertPlays(new.map { (play) -> play })
        val longer = old.filter { (play, known) -> play.listenedMs > known!!.listenedMs }
        for ((play, known) in longer) updatePlay(known!!.id, play.listenedMs)
        for ((play, known) in old) {
            if (play.asleep && !known!!.asleep) markAsleep(play.startedAt, play.startedAt)
        }
        return Merged(new.size + longer.size, addFavorites(favorites).count { it >= 0 })
    }

    @Query("UPDATE Play SET listenedMs = MAX(listenedMs, :listenedMs) WHERE id = :id")
    suspend fun updatePlay(id: Long, listenedMs: Long)

    /** For every song that began in this time, both ends included. */
    @Query("UPDATE Play SET asleep = 1 WHERE startedAt BETWEEN :since AND :until")
    suspend fun markAsleep(since: Long, until: Long)

    @Query(
        """
        SELECT song.*, SUM(played.plays) AS plays FROM $PLAYS AS played
        JOIN $SONG_BY_KEY AS song ON song.key = played.songKey
        WHERE song.albumFolder IN (:folders)
        GROUP BY song.key ORDER BY SUM(played.plays) DESC, MAX(played.lastPlayedAt) DESC LIMIT :limit
        """
    )
    fun mostPlayed(
        folders: List<String>,
        limit: Int,
        ms: Long,
        percent: Int,
        asleep: Boolean,
    ): Flow<List<PlayedSong>>

    @Query(
        """
        SELECT date(startedAt / 1000, 'unixepoch', 'localtime') AS day,
            SUM(listenedMs) AS listenedMs
        FROM Play WHERE startedAt >= :since AND startedAt < :until AND $HEARD
        GROUP BY day ORDER BY day
        """
    )
    fun timePerDay(since: Long, until: Long, asleep: Boolean): Flow<List<DayTotal>>

    /** Counts a song in full for the hour in which it began. */
    @Query(
        """
        SELECT CAST(strftime('%H', startedAt / 1000, 'unixepoch', 'localtime') AS INTEGER) AS hour,
            SUM(listenedMs) AS listenedMs
        FROM Play WHERE startedAt >= :since AND startedAt < :until AND $HEARD
        GROUP BY hour ORDER BY hour
        """
    )
    fun timePerHour(since: Long, until: Long, asleep: Boolean): Flow<List<HourTotal>>

    @Query("SELECT COUNT(*) FROM Play WHERE startedAt >= :since AND $COUNTS AND $HEARD")
    fun playCount(since: Long, ms: Long, percent: Int, asleep: Boolean): Flow<Int>

    /**
     * Every song heard in a [Span]: our own plays and the imported ones, for which the time is an
     * estimate.
     */
    @Query(
        """
        SELECT song.*, heard.songKey AS heardKey, heard.title AS heardTitle,
            heard.artist AS heardArtist, heard.album AS heardAlbum,
            heard.albumArtist AS heardAlbumArtist, SUM(heard.listenedMs) AS listenedMs,
            SUM(heard.plays) AS plays
        FROM (
            SELECT songKey, title, artist, album, albumArtist, listenedMs, $COUNTS AS plays
            FROM Play WHERE startedAt >= :since AND startedAt < :until AND $HEARD
            UNION ALL
            SELECT songKey, title, artist, album, albumArtist, plays * durationMs, plays
            FROM ImportedSong JOIN ImportedPlays ON songId = id
            WHERE year * 100 + month >= :importedSince AND year * 100 + month < :importedUntil
        ) AS heard
        LEFT JOIN $SONG_BY_KEY AS song ON song.key = heard.songKey
        GROUP BY heard.songKey HAVING SUM(heard.listenedMs) > 0
        """
    )
    fun heard(
        since: Long,
        until: Long,
        importedSince: Int,
        importedUntil: Int,
        ms: Long,
        percent: Int,
        asleep: Boolean,
    ): Flow<List<HeardSong>>

    /** A song with several genres counts in full for each of them. */
    @Query(
        """
        SELECT genre.key, genre.name, NULL AS artist, NULL AS artwork,
            SUM(heard.listenedMs) AS listenedMs
        FROM (
            SELECT songKey, listenedMs FROM Play
            WHERE startedAt >= :since AND startedAt < :until AND $HEARD
            UNION ALL
            SELECT songKey, plays * durationMs FROM ImportedSong JOIN ImportedPlays ON songId = id
            WHERE year * 100 + month >= :importedSince AND year * 100 + month < :importedUntil
        ) AS heard
        JOIN $SONG_BY_KEY AS song ON song.key = heard.songKey
        JOIN $GENRES_OF_SONGS AS genre ON genre.songPath = song.path
        GROUP BY genre.key HAVING SUM(heard.listenedMs) > 0
        ORDER BY SUM(heard.listenedMs) DESC LIMIT :limit
        """
    )
    fun topGenres(
        since: Long,
        until: Long,
        importedSince: Int,
        importedUntil: Int,
        limit: Int,
        asleep: Boolean,
    ): Flow<List<ListeningTime>>
}

@Dao
interface QueueDao {
    @Query("SELECT songPath FROM QueueItem WHERE original = :original ORDER BY position")
    suspend fun songs(original: Boolean): List<String>

    @Query("SELECT * FROM QueueState") suspend fun state(): QueueState?

    @Transaction
    suspend fun saveSongs(songs: List<QueueItem>) {
        clear()
        insert(songs)
    }

    @Upsert suspend fun saveState(state: QueueState)

    @Query("DELETE FROM QueueItem") suspend fun clear()

    @Insert suspend fun insert(songs: List<QueueItem>)
}
