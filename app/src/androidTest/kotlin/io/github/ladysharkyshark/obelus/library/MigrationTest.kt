package io.github.ladysharkyshark.obelus.library

import androidx.room3.Room
import androidx.room3.testing.MigrationTestHelper
import androidx.sqlite.driver.AndroidSQLiteDriver
import androidx.sqlite.execSQL
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** The listening history cannot be recreated, so updates of the app must never lose it. */
@RunWith(AndroidJUnit4::class)
class MigrationTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val file = File(instrumentation.targetContext.cacheDir, "migration-test")

    @get:Rule
    val helper =
        MigrationTestHelper(instrumentation, file, AndroidSQLiteDriver(), LibraryDatabase::class)

    @Before
    fun startWithoutDatabase() {
        file.delete()
    }

    @Test
    fun version2KeepsTheHistory() = runBlocking {
        helper.createDatabase(1).use {
            it.execSQL(
                """
                INSERT INTO Play
                (songKey, startedAt, listenedMs, durationMs, title, artist, album, albumArtist)
                VALUES ('key', 1, 2000, 4000, '†††', 'Artist', 'Album', 'Album Artist')
                """
            )
        }
        helper.runMigrationsAndValidate(2, emptyList()).use { connection ->
            connection.prepare("SELECT title, listenedMs FROM Play").use {
                assertTrue(it.step())
                assertEquals("†††", it.getText(0))
                assertEquals(2000, it.getLong(1))
            }
        }
    }

    /** From the version that was in use before there were playlists, with something in every part. */
    @Test
    fun version4KeepsEverythingAndHoldsPlaylists() = runBlocking {
        val filled =
            listOf("Album", "Song", "SongArtist", "Favorite", "Play", "QueueItem", "QueueState")
        helper.createDatabase(3).use {
            it.execSQL(
                """
                INSERT INTO Album (folder, fingerprint, title, artist, artistKey, artistSort, date,
                    songCount, durationMs, addedAt)
                VALUES ('/a', 5, 'Album', '†††', 'crosses', 'Crosses', '2014', 1, 4000, 6)
                """
            )
            it.execSQL(
                """
                INSERT INTO Song (path, albumFolder, size, modified, format, key, title, artist,
                    album, albumArtist, disc, track, durationMs, hasLyrics)
                VALUES ('/a/1', '/a', 1, 2, 'OPUS', 'key', 'Title', '†††', 'Album', '†††', 1, 1,
                    4000, 0)
                """
            )
            it.execSQL("INSERT INTO SongArtist VALUES ('/a/1', 'crosses', '†††')")
            it.execSQL("INSERT INTO Favorite (songKey, addedAt) VALUES ('key', 7)")
            it.execSQL(
                """
                INSERT INTO Play
                (id, songKey, startedAt, listenedMs, durationMs, title, artist, album, albumArtist)
                VALUES (9, 'key', 1, 2000, 4000, 'Title', '†††', 'Album', '†††')
                """
            )
            it.execSQL("INSERT INTO QueueItem (original, position, songPath) VALUES (0, 0, '/a/1')")
            it.execSQL(
                "INSERT INTO QueueState (id, `index`, positionMs, repeatMode) VALUES (0, 0, 3, 2)"
            )
        }
        helper.runMigrationsAndValidate(4, emptyList()).use { connection ->
            for (table in filled) {
                connection.prepare("SELECT COUNT(*) FROM $table").use {
                    assertTrue(it.step())
                    assertEquals(table, 1, it.getLong(0))
                }
            }
        }

        // And the app itself can go on with it.
        val context = instrumentation.targetContext
        val database =
            Room.databaseBuilder<LibraryDatabase>(context, file.path)
                .setDriver(AndroidSQLiteDriver())
                .build()
        try {
            val song = database.listening().favorites().first().single()
            assertEquals("†††", song.artist)
            assertEquals(1, database.listening().playCount(0, 1000, 0, asleep = false).first())
            assertEquals(2, database.queue().state()?.repeatMode)
            val dao = database.playlists()
            val id = dao.create("Mine", listOf(song), now = 8)
            assertEquals(song, dao.entries(id).first().single().song)
        } finally {
            database.close()
        }
    }

    /** All the way from the version that was on phones before there were playlists and imports. */
    @Test
    fun version5KeepsPlaysAndPlaylistsAndHoldsImports() = runBlocking {
        helper.createDatabase(3).use {
            it.execSQL("INSERT INTO Favorite (songKey, addedAt) VALUES ('key', 7)")
            it.execSQL(
                """
                INSERT INTO Play
                (id, songKey, startedAt, listenedMs, durationMs, title, artist, album, albumArtist)
                VALUES (9, 'key', 1, 2000, 4000, 'Title', '†††', 'Album', '†††')
                """
            )
        }
        helper.runMigrationsAndValidate(4, emptyList()).use {
            it.execSQL("INSERT INTO Playlist (id, name, createdAt, changedAt) VALUES (3, 'Mine', 1, 2)")
            it.execSQL(
                """
                INSERT INTO PlaylistSong (playlistId, position, songKey, lastPath, lastTitle,
                    lastArtist, lastAlbum, addedAt)
                VALUES (3, 0, 'key', '/a/1', 'Title', '†††', 'Album', 1)
                """
            )
        }
        helper.runMigrationsAndValidate(5, emptyList()).close()

        val database =
            Room.databaseBuilder<LibraryDatabase>(instrumentation.targetContext, file.path)
                .setDriver(AndroidSQLiteDriver())
                .build()
        try {
            assertEquals(1, database.listening().playCount(0, 1000, 0, asleep = false).first())
            assertEquals("†††", database.playlists().places(3).single().lastArtist)
            val song = ImportedSong(1, "key", "Title", "†††", "Album", "†††", 4000, 5)
            val imported = ImportedSongWithPlays(song, listOf(ImportedPlays(1, 2025, 12, 6)))
            database.imports().replace(listOf(imported))
            assertEquals(listOf(imported), database.imports().all())
        } finally {
            database.close()
        }
    }

    /** All the way from the version on phones, with music, history, playlists and imports in it. */
    @Test
    fun version6KeepsEverythingAndHoldsGenres() = runBlocking {
        helper.createDatabase(3).use {
            it.execSQL(
                """
                INSERT INTO Album (folder, fingerprint, title, artist, artistKey, artistSort, date,
                    songCount, durationMs, addedAt, releaseGroupId)
                VALUES ('/a', 5, 'Album', '†††', 'crosses', 'Crosses', '2014', 2, 8000, 6, 'group')
                """
            )
            for (song in 1..2) {
                it.execSQL(
                    """
                    INSERT INTO Song (path, albumFolder, size, modified, format, key, title, artist,
                        album, albumArtist, disc, track, durationMs, hasLyrics)
                    VALUES ('/a/$song', '/a', 1, 2, 'OPUS', 'key$song', 'Title', '†††', 'Album',
                        '†††', 1, $song, 4000, 0)
                    """
                )
            }
            it.execSQL("INSERT INTO SongArtist VALUES ('/a/1', 'crosses', '†††')")
            it.execSQL("INSERT INTO SongGenre VALUES ('/a/1', 'witchhouse', 'Witch House')")
            it.execSQL("INSERT INTO Favorite (songKey, addedAt) VALUES ('key1', 7)")
            it.execSQL(
                """
                INSERT INTO Play
                (id, songKey, startedAt, listenedMs, durationMs, title, artist, album, albumArtist)
                VALUES (9, 'key1', 1, 2000, 4000, 'Title', '†††', 'Album', '†††')
                """
            )
            it.execSQL(
                "INSERT INTO loudness (path, size, modified, trackLufs) VALUES ('/a/1', 1, 2, -9.5)"
            )
            it.execSQL("INSERT INTO QueueItem (original, position, songPath) VALUES (0, 0, '/a/1')")
            it.execSQL(
                "INSERT INTO QueueState (id, `index`, positionMs, repeatMode) VALUES (0, 0, 3, 2)"
            )
        }
        helper.runMigrationsAndValidate(4, emptyList()).use {
            it.execSQL("INSERT INTO Playlist (id, name, createdAt, changedAt) VALUES (3, 'Mine', 1, 2)")
            it.execSQL(
                """
                INSERT INTO PlaylistSong (playlistId, position, songKey, lastPath, lastTitle,
                    lastArtist, lastAlbum, addedAt)
                VALUES (3, 0, 'key1', '/a/1', 'Title', '†††', 'Album', 1)
                """
            )
        }
        val song = ImportedSong(1, "key1", "Title", "†††", "Album", "†††", 4000, 5)
        val imported = ImportedSongWithPlays(song, listOf(ImportedPlays(1, 2025, 12, 6)))
        helper.runMigrationsAndValidate(5, emptyList()).use {
            it.execSQL(
                """
                INSERT INTO ImportedSong
                (id, songKey, title, artist, album, albumArtist, durationMs, lastPlayedAt)
                VALUES (1, 'key1', 'Title', '†††', 'Album', '†††', 4000, 5)
                """
            )
            it.execSQL("INSERT INTO ImportedPlays (songId, year, month, plays) VALUES (1, 2025, 12, 6)")
        }
        helper.runMigrationsAndValidate(6, emptyList()).close()

        val database =
            Room.databaseBuilder<LibraryDatabase>(instrumentation.targetContext, file.path)
                .setDriver(AndroidSQLiteDriver())
                .build()
        try {
            assertEquals("/a/1", database.listening().favorites().first().single().path)
            assertEquals(1, database.listening().playCount(0, 1000, 0, asleep = false).first())
            assertEquals(2, database.queue().state()?.repeatMode)
            assertEquals(listOf("/a/1"), database.queue().songs(original = false))
            assertEquals(-9.5f, database.loudness().measured().first().single().trackLufs)
            assertEquals("†††", database.playlists().places(3).single().lastArtist)
            assertEquals(listOf(imported), database.imports().all())
            assertEquals(
                listOf("Witch House"),
                database.library().genresOfAlbums(listOf("/a")).first().map { it.name },
            )

            val dao = database.genres()
            assertEquals(listOf(AlbumWithoutGenres("group", "crosses")), dao.toLookUp(before = 0))
            dao.store(listOf(GenreLookup("group", 1)), listOf(FoundGenre("group", "pop", "Pop", 3)))
            // The first song keeps the genre from its tags.
            assertEquals("/a/2", database.library().songsOfGenres(listOf("pop")).single().path)
        } finally {
            database.close()
        }
    }

    /** From the version on phones, where playlists were shown with the recently changed first. */
    @Test
    fun version7KeepsPlaylistsInTheOrderTheyWereShown() = runBlocking {
        helper.createDatabase(6).use {
            // The last two were imported at the same time.
            for ((id, name, changedAt) in
                listOf(
                    Triple(1, "Oldest", 5),
                    Triple(2, "Edited", 9),
                    Triple(3, "Import 1", 7),
                    Triple(4, "Import 2", 7),
                )) {
                it.execSQL(
                    """
                    INSERT INTO Playlist (id, name, createdAt, changedAt)
                    VALUES ($id, '$name', $id, $changedAt)
                    """
                )
                it.execSQL(
                    """
                    INSERT INTO PlaylistSong (playlistId, position, songKey, lastPath, lastTitle,
                        lastArtist, lastAlbum, addedAt)
                    VALUES ($id, 0, 'key', '/a/1', 'Title $id', '†††', 'Album', 1)
                    """
                )
            }
            it.execSQL("INSERT INTO Favorite (songKey, addedAt) VALUES ('key', 7)")
        }
        helper.runMigrationsAndValidate(7, emptyList()).close()

        val database =
            Room.databaseBuilder<LibraryDatabase>(instrumentation.targetContext, file.path)
                .setDriver(AndroidSQLiteDriver())
                .build()
        try {
            val dao = database.playlists()
            val playlists = dao.allPlaylists()
            assertEquals(
                listOf("Edited", "Import 2", "Import 1", "Oldest"),
                playlists.map { it.name },
            )
            assertEquals(listOf(9L, 7L, 7L, 5L), playlists.map { it.changedAt })
            assertEquals(
                listOf("Title 1", "Title 2", "Title 3", "Title 4"),
                dao.allPlaces().map { it.lastTitle },
            )
            assertEquals(listOf(Favorite("key", 7)), database.listening().allFavorites())
            dao.create("New", emptyList(), now = 10)
            assertEquals("New", dao.allPlaylists().first().name)
        } finally {
            database.close()
        }
    }

    /** The scanner of older versions stored texts of any length, but Android can't read them. */
    @Test
    fun version7ForgetsOverlongAlbumsButNoHistory() = runBlocking {
        helper.createDatabase(6).use {
            // Which text of which album is too long.
            for ((folder, title, name) in
                listOf(
                    Triple("/good", "'Album'", "'†††'"),
                    Triple("/title", "HEX(ZEROBLOB(1500000))", "'†††'"),
                    Triple("/name", "'Album'", "HEX(ZEROBLOB(1500000))"),
                )) {
                it.execSQL(
                    """
                    INSERT INTO Album (folder, fingerprint, title, artist, artistKey, artistSort,
                        date, songCount, durationMs, addedAt)
                    VALUES ('$folder', 5, $title, '†††', 'crosses', 'Crosses', '2014', 1, 4000, 6)
                    """
                )
                it.execSQL(
                    """
                    INSERT INTO Song (path, albumFolder, size, modified, format, key, title, artist,
                        album, albumArtist, disc, track, durationMs, hasLyrics)
                    VALUES ('$folder/1', '$folder', 1, 2, 'OPUS', '$folder', 'Title', '†††', $title,
                        '†††', 1, 1, 4000, 0)
                    """
                )
                it.execSQL("INSERT INTO SongArtist VALUES ('$folder/1', 'crosses', $name)")
                it.execSQL("INSERT INTO Favorite (songKey, addedAt) VALUES ('$folder', 7)")
                it.execSQL(
                    """
                    INSERT INTO Play
                    (songKey, startedAt, listenedMs, durationMs, title, artist, album, albumArtist)
                    VALUES ('$folder', 1, 2000, 4000, 'Title', '†††', 'Album', '†††')
                    """
                )
            }
        }
        helper.runMigrationsAndValidate(7, emptyList()).use { connection ->
            connection.prepare("PRAGMA foreign_key_check").use { assertFalse(it.step()) }
        }

        val database =
            Room.databaseBuilder<LibraryDatabase>(instrumentation.targetContext, file.path)
                .setDriver(AndroidSQLiteDriver())
                .build()
        try {
            val library = database.library()
            assertEquals(listOf("/good"), library.albums().first().map { it.folder })
            assertEquals(listOf("/good/1"), library.allSongs().map { it.path })
            assertEquals(listOf("†††"), library.songArtists().first().map { it.name })
            assertEquals(3, database.listening().allPlays().size)
            assertEquals(3, database.listening().allFavorites().size)
        } finally {
            database.close()
        }
    }

    /** From the first public version. */
    @Test
    fun version8KeepsTheHistoryAndHoldsPopularity() = runBlocking {
        helper.createDatabase(7).use {
            it.execSQL("INSERT INTO Favorite (songKey, addedAt) VALUES ('key', 7)")
            it.execSQL(
                """
                INSERT INTO Play
                (songKey, startedAt, listenedMs, durationMs, title, artist, album, albumArtist)
                VALUES ('key', 1, 2000, 4000, 'Title', '†††', 'Album', '†††')
                """
            )
        }
        helper.runMigrationsAndValidate(8, emptyList()).close()

        val database =
            Room.databaseBuilder<LibraryDatabase>(instrumentation.targetContext, file.path)
                .setDriver(AndroidSQLiteDriver())
                .build()
        try {
            assertEquals("†††", database.listening().allPlays().single().artist)
            assertEquals(listOf(Favorite("key", 7)), database.listening().allFavorites())
            database.popularity().store(listOf(Popularity("recording", 5, checkedAt = 1)))
            assertEquals(emptyList<String>(), database.popularity().toLookUp(before = 0))
        } finally {
            database.close()
        }
    }

    /** From 0.7.0. What was heard before there was a sleep timer still counts. */
    @Test
    fun version9KeepsTheHistoryAsHeardAwake() = runBlocking {
        helper.createDatabase(8).use {
            it.execSQL("INSERT INTO Favorite (songKey, addedAt) VALUES ('key', 7)")
            it.execSQL(
                """
                INSERT INTO Play
                (songKey, startedAt, listenedMs, durationMs, title, artist, album, albumArtist)
                VALUES ('key', 1, 2000, 4000, 'Title', '†††', 'Album', '†††')
                """
            )
        }
        helper.runMigrationsAndValidate(9, emptyList()).close()

        val database =
            Room.databaseBuilder<LibraryDatabase>(instrumentation.targetContext, file.path)
                .setDriver(AndroidSQLiteDriver())
                .build()
        try {
            val listening = database.listening()
            assertEquals("†††", listening.allPlays().single().artist)
            assertEquals(listOf(Favorite("key", 7)), listening.allFavorites())
            assertEquals(1, listening.playCount(0, 1000, 0, asleep = false).first())
            listening.markAsleep(1, 1)
            assertEquals(0, listening.playCount(0, 1000, 0, asleep = false).first())
            assertEquals(1, listening.playCount(0, 1000, 0, asleep = true).first())
        } finally {
            database.close()
        }
    }

    /** From 0.10.0. The next scan tells which albums are singles. */
    @Test
    fun version10KeepsTheAlbums() = runBlocking {
        helper.createDatabase(9).use {
            it.execSQL(
                """
                INSERT INTO Album (folder, fingerprint, title, artist, artistKey, artistSort, date,
                    songCount, durationMs, addedAt)
                VALUES ('/album', 1, 'Album', '†††', 'name:†††', '†††', '2014', 1, 4000, 7)
                """
            )
        }
        helper.runMigrationsAndValidate(10, emptyList()).close()

        val database =
            Room.databaseBuilder<LibraryDatabase>(instrumentation.targetContext, file.path)
                .setDriver(AndroidSQLiteDriver())
                .build()
        try {
            val album = database.library().albums().first().single()
            assertEquals("†††", album.artist)
            assertEquals(7, album.addedAt)
            assertEquals("", album.releaseTypes)
        } finally {
            database.close()
        }
    }
}
