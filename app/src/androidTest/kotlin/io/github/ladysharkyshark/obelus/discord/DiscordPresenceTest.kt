package io.github.ladysharkyshark.obelus.discord

import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.room3.Room
import androidx.sqlite.driver.AndroidSQLiteDriver
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.ladysharkyshark.obelus.library.Album
import io.github.ladysharkyshark.obelus.library.LibraryDatabase
import io.github.ladysharkyshark.obelus.library.ScannedAlbum
import io.github.ladysharkyshark.obelus.library.Song
import io.github.ladysharkyshark.obelus.playback.play
import java.io.File
import kotlin.math.abs
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** Plays songs of an album, with stand-ins for Discord's app and the Cover Art Archive. */
@RunWith(AndroidJUnit4::class)
class DiscordPresenceTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val database =
        Room.inMemoryDatabaseBuilder<LibraryDatabase>(context)
            .setDriver(AndroidSQLiteDriver())
            .build()
    private val folder = File(context.cacheDir, "discord")
    private val songs = listOf(song("First"), song("Second"))
    private val discord = FakeDiscord(context)
    private val isAllowed = MutableStateFlow(true)
    private val apps = MutableStateFlow(DISCORD_APPS)
    private val scope = MainScope()
    private var archive = FakeCoverArtArchive("/release/release/front-500")
    private lateinit var player: ExoPlayer

    @Before
    fun storeSongs() = runBlocking {
        folder.mkdirs()
        val sound = instrumentation.context.assets.open("chord.opus").use { it.readBytes() }
        songs.forEach { File(it.path).writeBytes(sound) }
        val album =
            Album(
                folder = folder.path,
                fingerprint = 0,
                title = "Album",
                artist = "Artist",
                artistKey = "artist",
                artistSort = "Artist",
                date = "2020",
                artwork = null,
                songCount = songs.size,
                durationMs = 8000,
                addedAt = 0,
                releaseId = "release",
                releaseGroupId = "group",
            )
        val empty = emptyList<Nothing>()
        database.library().store(listOf(ScannedAlbum(album, songs, empty, empty, empty, empty)))
    }

    @After
    fun release() {
        instrumentation.runOnMainSync {
            scope.cancel()
            player.release()
        }
        archive.close()
        database.close()
        folder.deleteRecursively()
    }

    @Test
    fun showsTheSongUntilItIsPaused() {
        play()
        eventually("the first song is shown") { shownTitle() == "First" }
        val activity = discord.shown.last()!!
        assertEquals("Artist", activity.getString("state"))
        val assets = activity.getJSONObject("assets")
        assertEquals("Album", assets.getString("large_text"))
        assertEquals("${archive.url}/release/release/front-500", assets.getString("large_image"))
        val times = activity.getJSONObject("timestamps")
        assertEquals(4000, times.getLong("end") - times.getLong("start"))
        val sinceStart = System.currentTimeMillis() - times.getLong("start")
        assertTrue("started $sinceStart ms ago", abs(sinceStart) < 60_000)

        onMain { player.seekToNextMediaItem() }
        eventually("the second song is shown") { shownTitle() == "Second" }
        assertEquals("connections", 1, discord.connections)
        assertEquals("one question per album", 1, archive.requests.size)

        onMain { player.pause() }
        eventually("nothing is shown") { discord.shown.last() == null }
        eventually("Discord may sleep") { !discord.isBound }

        onMain { player.play() }
        eventually("the song is back") { shownTitle() == "Second" }
    }

    @Test
    fun usesTheCoverOfAnotherRelease() {
        archive.close()
        archive = FakeCoverArtArchive("/release-group/group/front-500")
        play()
        eventually("the song is shown") { shownTitle() == "First" }
        assertEquals(
            "${archive.url}/release-group/group/front-500",
            discord.shown.last()!!.getJSONObject("assets").getString("large_image"),
        )
    }

    @Test
    fun showsSongsWithoutACover() {
        archive.close() // Nobody answers there any more.
        play()
        eventually("the song is shown") { shownTitle() == "First" }
        assertFalse(discord.shown.last()!!.getJSONObject("assets").has("large_image"))
    }

    @Test
    fun switchingItOffHidesTheSong() {
        isAllowed.value = false
        play()
        // As long as it would take to be shown.
        runBlocking { delay(2.seconds) }
        assertEquals("connections", 0, discord.connections)
        assertEquals("questions", emptyList<String>(), archive.requests)

        isAllowed.value = true
        eventually("the song is shown") { shownTitle() == "First" }
        isAllowed.value = false
        eventually("nothing is shown") { discord.shown.last() == null && !discord.isBound }
    }

    @Test
    fun findsRevenge() {
        discord.installed = "app.revenge"
        play()
        eventually("the song is shown") { shownTitle() == "First" }
    }

    @Test
    fun usesTheChosenApp() {
        discord.installed = "com.example.discord"
        play()
        // As long as it would take to be shown.
        runBlocking { delay(2.seconds) }
        assertEquals("connections", 0, discord.connections)

        apps.value = listOf("com.example.discord")
        eventually("the song is shown") { shownTitle() == "First" }
        apps.value = DISCORD_APPS
        eventually("nothing is shown") { discord.shown.last() == null && !discord.isBound }
    }

    @Test
    fun connectsAgain() {
        discord.refuses = true
        play()
        eventually("it keeps trying") { discord.connections >= 2 }
        discord.refuses = false
        eventually("the song is shown") { shownTitle() == "First" }

        discord.shown.clear()
        discord.closeConnection()
        eventually("it is shown again") { shownTitle() == "First" }
    }

    /** Plays the first song over and over. */
    private fun play() = onMain {
        player = ExoPlayer.Builder(context).build()
        player.volume = 0f
        player.repeatMode = Player.REPEAT_MODE_ONE
        val covers = CoverArtArchive("test").also { it.server = archive.url }
        val connection = DiscordConnection(discord, 1, apps, firstPause = 100.milliseconds)
        val presence = DiscordPresence(database.library(), covers, connection, isAllowed)
        player.addListener(presence)
        scope.launch { presence.run() }
        player.play(songs)
    }

    private fun shownTitle() = discord.shown.lastOrNull()?.getString("details")

    private fun onMain(action: () -> Unit) = instrumentation.runOnMainSync(action)

    private fun eventually(what: String, condition: () -> Boolean) = runBlocking {
        try {
            withTimeout(20.seconds) { while (!condition()) delay(20.milliseconds) }
        } catch (e: TimeoutCancellationException) {
            throw AssertionError("Not after 20 seconds: $what", e)
        }
    }

    private fun song(title: String) =
        Song(
            path = "$folder/$title.opus",
            albumFolder = folder.path,
            size = 1,
            modified = 1,
            format = "OPUS",
            key = title,
            title = title,
            artist = "Artist",
            album = "Album",
            albumArtist = "Artist",
            disc = 1,
            track = 1,
            durationMs = 4000,
            artwork = null,
            hasLyrics = false,
            lyricsFile = null,
            recordingId = null,
            trackGain = null,
            trackPeak = null,
            albumGain = null,
            albumPeak = null,
            r128TrackGain = null,
            r128AlbumGain = null,
        )
}
