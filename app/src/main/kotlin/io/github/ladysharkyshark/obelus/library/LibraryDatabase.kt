package io.github.ladysharkyshark.obelus.library

import android.content.Context
import androidx.room3.AutoMigration
import androidx.room3.Database
import androidx.room3.Room
import androidx.room3.RoomDatabase
import androidx.room3.migration.AutoMigrationSpec
import androidx.sqlite.SQLiteConnection
import androidx.sqlite.driver.AndroidSQLiteDriver
import androidx.sqlite.execSQL
import io.github.ladysharkyshark.obelus.gain.LoudnessDao
import io.github.ladysharkyshark.obelus.gain.SongLoudness

/** More than an album or a song has in all its texts together, in characters. */
private const val MAX_TEXTS = 20_000

/**
 * The scanner used to store tags of any length, and Android can't read rows over 2 MB. Forgets the
 * albums with such rows, which the next scan then reads again. The history isn't touched.
 */
private suspend fun forgetOverlongAlbums(connection: SQLiteConnection) {
    val songs =
        """
        SELECT path FROM Song WHERE LENGTH(title) + LENGTH(artist) + LENGTH(album)
            + LENGTH(albumArtist) > $MAX_TEXTS
        UNION SELECT songPath FROM SongArtist GROUP BY songPath
            HAVING SUM(LENGTH(name) + LENGTH(`key`)) > $MAX_TEXTS
        UNION SELECT songPath FROM SongGenre GROUP BY songPath
            HAVING SUM(LENGTH(name) + LENGTH(`key`)) > $MAX_TEXTS
        """
    for (deletion in
        listOf(
            """
            DELETE FROM Album WHERE LENGTH(title) + LENGTH(artist) + LENGTH(artistKey)
                + LENGTH(artistSort) + LENGTH(date) > $MAX_TEXTS
                OR folder IN (SELECT albumFolder FROM Song WHERE path IN ($songs))
                OR folder IN (
                    SELECT albumFolder FROM AlbumArtist GROUP BY albumFolder HAVING SUM(
                        LENGTH(`key`) + IFNULL(LENGTH(name), 0) + IFNULL(LENGTH(sortName), 0)
                    ) > $MAX_TEXTS
                )
                OR folder IN (SELECT albumFolder FROM ScanFinding WHERE LENGTH(detail) > $MAX_TEXTS)
            """,
            // Nothing is deleted along with something else during a migration.
            "DELETE FROM Song WHERE albumFolder NOT IN (SELECT folder FROM Album)",
            "DELETE FROM AlbumArtist WHERE albumFolder NOT IN (SELECT folder FROM Album)",
            "DELETE FROM ScanFinding WHERE albumFolder NOT IN (SELECT folder FROM Album)",
            "DELETE FROM SongArtist WHERE songPath NOT IN (SELECT path FROM Song)",
            "DELETE FROM SongGenre WHERE songPath NOT IN (SELECT path FROM Song)",
        )) connection.execSQL(deletion)
}

/** What changes in version 7 besides the tables. */
class ToVersion7 : AutoMigrationSpec {
    override suspend fun onPostMigrate(connection: SQLiteConnection) {
        forgetOverlongAlbums(connection)
        // The playlists start in the order in which they were shown before: recently changed first.
        connection.execSQL(
            """
            UPDATE Playlist SET position = (
                SELECT COUNT(*) FROM Playlist AS other WHERE other.changedAt > Playlist.changedAt
                    OR (other.changedAt = Playlist.changedAt AND other.id > Playlist.id)
            )
            """
        )
    }
}

/**
 * Holds what the scanner found, which can always be found again, and what listening left
 * behind, which cannot. So every change to the schema needs a migration.
 */
@Database(
    version = 10,
    entities =
        [
            Album::class,
            Song::class,
            AlbumArtist::class,
            SongArtist::class,
            SongGenre::class,
            ScanFinding::class,
            Favorite::class,
            Play::class,
            QueueItem::class,
            QueueState::class,
            SongLoudness::class,
            Playlist::class,
            PlaylistSong::class,
            ImportedSong::class,
            ImportedPlays::class,
            GenreLookup::class,
            FoundGenre::class,
            GenreChoice::class,
            Popularity::class,
        ],
    autoMigrations =
        [
            AutoMigration(from = 1, to = 2),
            AutoMigration(from = 2, to = 3),
            AutoMigration(from = 3, to = 4),
            AutoMigration(from = 4, to = 5),
            AutoMigration(from = 5, to = 6),
            AutoMigration(from = 6, to = 7, spec = ToVersion7::class),
            AutoMigration(from = 7, to = 8),
            AutoMigration(from = 8, to = 9),
            AutoMigration(from = 9, to = 10),
        ],
)
abstract class LibraryDatabase : RoomDatabase() {
    abstract fun library(): LibraryDao

    abstract fun listening(): ListeningDao

    abstract fun queue(): QueueDao

    abstract fun playlists(): PlaylistDao

    abstract fun imports(): ImportDao

    abstract fun genres(): GenreDao

    abstract fun popularity(): PopularityDao

    abstract fun listens(): ListenDao

    abstract fun loudness(): LoudnessDao

    companion object {
        fun open(context: Context): LibraryDatabase =
            Room.databaseBuilder<LibraryDatabase>(context, "library")
                .setDriver(AndroidSQLiteDriver())
                .build()
    }
}
