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

/** The playlists start in the order in which they were shown before: recently changed first. */
class SortPlaylists : AutoMigrationSpec {
    override suspend fun onPostMigrate(connection: SQLiteConnection) =
        connection.execSQL(
            """
            UPDATE Playlist SET position = (
                SELECT COUNT(*) FROM Playlist AS other WHERE other.changedAt > Playlist.changedAt
                    OR (other.changedAt = Playlist.changedAt AND other.id > Playlist.id)
            )
            """
        )
}

/**
 * Holds what the scanner found, which can always be found again, and what listening left
 * behind, which cannot. So every change to the schema needs a migration.
 */
@Database(
    version = 7,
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
        ],
    autoMigrations =
        [
            AutoMigration(from = 1, to = 2),
            AutoMigration(from = 2, to = 3),
            AutoMigration(from = 3, to = 4),
            AutoMigration(from = 4, to = 5),
            AutoMigration(from = 5, to = 6),
            AutoMigration(from = 6, to = 7, spec = SortPlaylists::class),
        ],
)
abstract class LibraryDatabase : RoomDatabase() {
    abstract fun library(): LibraryDao

    abstract fun listening(): ListeningDao

    abstract fun queue(): QueueDao

    abstract fun playlists(): PlaylistDao

    abstract fun imports(): ImportDao

    abstract fun genres(): GenreDao

    abstract fun loudness(): LoudnessDao

    companion object {
        fun open(context: Context): LibraryDatabase =
            Room.databaseBuilder<LibraryDatabase>(context, "library")
                .setDriver(AndroidSQLiteDriver())
                .build()
    }
}
