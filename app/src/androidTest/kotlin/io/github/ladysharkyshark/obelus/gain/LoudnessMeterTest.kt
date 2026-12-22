package io.github.ladysharkyshark.obelus.gain

import androidx.room3.Room
import androidx.sqlite.driver.AndroidSQLiteDriver
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.ladysharkyshark.obelus.Settings
import io.github.ladysharkyshark.obelus.dataStore
import io.github.ladysharkyshark.obelus.core.Format
import io.github.ladysharkyshark.obelus.library.Album
import io.github.ladysharkyshark.obelus.library.LibraryDatabase
import io.github.ladysharkyshark.obelus.library.ScannedAlbum
import io.github.ladysharkyshark.obelus.library.Song
import java.io.File
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** Measures real files, with results in a database that only exists in memory. */
@RunWith(AndroidJUnit4::class)
class LoudnessMeterTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val database =
        Room.inMemoryDatabaseBuilder<LibraryDatabase>(context)
            .setDriver(AndroidSQLiteDriver())
            .build()
    private val settings = Settings(context.dataStore)
    private val meter = LoudnessMeter(database.loudness(), settings)
    private lateinit var measureBefore: Measure

    @Before
    fun setUp() = runBlocking {
        measureBefore = settings.gainMeasure.first()
        settings.gainMeasure.set(Measure.WHERE_NEEDED)
    }

    @After
    fun tearDown() = runBlocking {
        settings.gainMeasure.set(measureBefore)
        database.close()
    }

    @Test
    fun measuresOnlyAlbumsThatNeedIt() = runBlocking {
        val opus = song("opus", "chord.opus", Format.OPUS)
        val tagged = song("tagged", "chord.flac", Format.FLAC, trackGain = -4f, albumGain = -5f)
        add(opus, tagged)

        meter.measureAll()

        assertEquals(listOf(opus.path), database.loudness().measured().first().map { it.path })
        val levels = meter.levels.first()
        assertEquals("opus", levels.getValue(opus.path).album)
        // ffmpeg measures -13.1 LUFS.
        assertEquals(-4.9f, levels.getValue(opus.path).levels.track!!.gain, 0.1f)
        assertEquals(-4f, levels.getValue(tagged.path).levels.track!!.gain, 0f)
        assertEquals(-5f, levels.getValue(tagged.path).levels.album!!.gain, 0f)
    }

    @Test
    fun changedFileIsMeasuredAgain() = runBlocking {
        val song = song("opus", "chord.opus", Format.OPUS)
        add(song)
        meter.measureAll()
        add(song.copy(modified = song.modified + 1))
        assertNull(meter.levels.first().getValue(song.path).levels.track)

        meter.measureAlbumIn("opus")
        assertEquals(-4.9f, meter.levels.first().getValue(song.path).levels.track!!.gain, 0.1f)
    }

    private suspend fun add(vararg songs: Song) {
        database.library().store(
            songs.map { song ->
                ScannedAlbum(
                    album = album(song.albumFolder),
                    songs = listOf(song),
                    artists = emptyList(),
                    albumArtists = emptyList(),
                    genres = emptyList(),
                    findings = emptyList(),
                )
            }
        )
    }

    private fun song(
        folder: String,
        asset: String,
        format: Format,
        trackGain: Float? = null,
        albumGain: Float? = null,
    ): Song {
        val file = File(context.cacheDir, asset)
        instrumentation.context.assets.open(asset).use { input ->
            file.outputStream().use { input.copyTo(it) }
        }
        return Song(
            path = file.path,
            albumFolder = folder,
            size = file.length(),
            modified = 1,
            format = format.name,
            key = file.path,
            title = asset,
            album = folder,
            albumArtist = "Test Artist",
            artist = "Test Artist",
            disc = 1,
            track = 1,
            durationMs = 4000,
            artwork = null,
            hasLyrics = false,
            lyricsFile = null,
            recordingId = null,
            trackGain = trackGain,
            trackPeak = null,
            albumGain = albumGain,
            albumPeak = null,
            r128TrackGain = null,
            r128AlbumGain = null,
        )
    }

    private fun album(folder: String) =
        Album(
            folder = folder,
            fingerprint = 0,
            title = folder,
            artist = "Test Artist",
            artistKey = "test artist",
            artistSort = "Test Artist",
            date = "2014",
            artwork = null,
            songCount = 1,
            durationMs = 4000,
            addedAt = 0,
            releaseId = null,
            releaseGroupId = null,
        )
}
