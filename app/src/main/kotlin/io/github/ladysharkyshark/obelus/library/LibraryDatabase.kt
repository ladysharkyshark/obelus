package io.github.ladysharkyshark.obelus.library

import android.content.Context
import androidx.room3.AutoMigration
import androidx.room3.Database
import androidx.room3.Room
import androidx.room3.RoomDatabase
import androidx.sqlite.driver.AndroidSQLiteDriver
import io.github.ladysharkyshark.obelus.gain.LoudnessDao
import io.github.ladysharkyshark.obelus.gain.SongLoudness

/**
 * Holds what the scanner found, which can always be found again, and what listening left
 * behind, which cannot. So every change to the schema needs a migration.
 */
@Database(
    version = 6,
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
