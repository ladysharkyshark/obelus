package io.github.ladysharkyshark.obelus.ui

import android.content.ComponentName
import android.content.Intent
import androidx.annotation.StringRes
import androidx.datastore.preferences.core.edit
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.BySelector
import androidx.test.uiautomator.Direction
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import io.github.ladysharkyshark.obelus.MainActivity
import io.github.ladysharkyshark.obelus.R
import io.github.ladysharkyshark.obelus.Settings
import io.github.ladysharkyshark.obelus.Visualizer
import io.github.ladysharkyshark.obelus.dataStore
import io.github.ladysharkyshark.obelus.gain.Measure
import io.github.ladysharkyshark.obelus.library.Favorite
import io.github.ladysharkyshark.obelus.library.Play
import io.github.ladysharkyshark.obelus.library.Song
import io.github.ladysharkyshark.obelus.obelus
import io.github.ladysharkyshark.obelus.playback.PlaybackService
import io.github.ladysharkyshark.obelus.playback.toMediaItem
import java.io.File
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.random.Random
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.guava.await
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assume.assumeTrue
import org.junit.BeforeClass
import org.junit.Test
import org.junit.runner.RunWith

/** An album that doesn't exist. Its cover in the assets is named after it. */
private class StoreAlbum(
    val artist: String,
    val year: Int,
    val title: String,
    vararg val songs: String,
)

private val storeAlbums =
    listOf(
        StoreAlbum("Amber Relay", 2019, "Copper Weather", "Weathervane", "Copper", "Lowland Lights", "Slow Signal", "Half a Mile", "Overcast", "The Long Way Down", "Porchlight"),
        StoreAlbum("Amber Relay", 2023, "Night Ferry", "Harbour", "Night Ferry", "Salt", "Two Lanterns", "Undertow", "Landfall"),
        StoreAlbum("Bjørk & Ask", 2021, "Høstlys", "Høstlys", "Over fjellet", "Bål", "Stille vann", "Elva", "Hjem"),
        StoreAlbum("Cassette Garden", 2017, "Soft Machinery", "Boot Sequence", "Soft Machinery", "Neon Moss", "Rewind", "Pastel Engine", "Tape Hiss", "Standby"),
        StoreAlbum("Cassette Garden", 2022, "Greenhouse FM", "Seedling", "Greenhouse FM", "Humidity", "Glass Roof", "Vines", "Broadcast"),
        StoreAlbum("Dune Atlas", 2015, "Meridian", "Meridian", "Dust", "Mirage", "Cairn", "Horizon Line", "Oasis"),
        StoreAlbum("Ember & Tide", 2020, "Equal Parts", "Equal Parts", "Driftwood", "Kindling", "Slack Water", "Afterglow", "Ash"),
        StoreAlbum("Fjordlight", 2018, "Polar Day", "Polar Day", "Basalt", "Iceworks", "Northbound", "White Noise", "Thaw"),
        StoreAlbum("Glass Harbour", 2024, "Low Tide Radio", "Low Tide Radio", "Static", "Pier 9", "Gulls", "Undersea Cable", "Sign Off"),
        StoreAlbum("Hollow Orchard", 2016, "Windfall", "Windfall", "Ladder", "Bramble", "First Frost", "Cider", "Bare Branches"),
        StoreAlbum("Kaleido", 2022, "Prism Theory", "Refraction", "Prism Theory", "Spectrum", "Mirror Maze", "Violet Shift", "Lens"),
        StoreAlbum("Marble Arcade", 2014, "High Score", "Insert Coin", "High Score", "Extra Life", "Boss Room", "Game Over", "Continue?"),
        StoreAlbum("夜の駅", 2020, "最終電車", "最終電車", "改札", "雨のホーム", "街灯", "始発"),
        StoreAlbum("Paper Satellites", 2021, "Orbit Letters", "Dear Apollo", "Orbit Letters", "Fold", "Re-entry", "Signal Lost", "Splashdown"),
        StoreAlbum("Quiet Engine", 2023, "Idle", "Idle", "Hum", "Coolant", "Neutral", "Warm Metal", "Ignition"),
        StoreAlbum("Velvet Static", 2019, "Afterimage", "Afterimage", "Velvet", "Slow Blink", "Black Lacquer", "Smoke Test", "Curtain"),
    )

private val lyrics =
    listOf(
        "Lights go down along the shore",
        "Hear the engines, one last call",
        "I was never here before",
        "Now I know it after all",
        "Hold the lantern, hold it high",
        "Let the water carry sound",
        "Every signal in the sky",
        "Tells us we are homeward bound",
    )

/**
 * Takes the pictures for the app's page in stores and in the README, for screenshots.sh. Not a test,
 * so it does nothing when all tests run.
 *
 * Unlike [AppTest] this leaves the clock to Android, or nothing that moves would be in the pictures.
 */
@RunWith(AndroidJUnit4::class)
class StoreScreenshots {
    companion object {
        @JvmStatic
        @BeforeClass
        fun onlyForTheScript() =
            assumeTrue(InstrumentationRegistry.getArguments().containsKey("screenshots"))
    }

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val device = UiDevice.getInstance(instrumentation)
    private val app = instrumentation.targetContext.obelus
    private val folder = "/data/local/tmp/obelus-screenshots"
    private lateinit var player: Player
    private lateinit var songs: Map<String, Song>

    @Test
    fun takeAll() {
        prepareStatusBar()
        val library = File(app.filesDir, "store-library")
        writeMusic(library)
        useSettings(library)
        device.executeShellCommand("cmd uimode night no")
        device.executeShellCommand("appops set ${app.packageName} MANAGE_EXTERNAL_STORAGE allow")
        ActivityScenario.launch<MainActivity>(Intent(app, MainActivity::class.java)).use {
            connectPlayer()
            runBlocking {
                withTimeout(60.seconds) {
                    app.albums.first { it?.size == storeAlbums.size }
                    songs = app.database.library().allSongs().associateBy { it.title }
                }
                val now = System.currentTimeMillis()
                app.database
                    .listening()
                    .addFavorites(
                        listOf("Two Lanterns", "Refraction").map { Favorite(song(it).key, now) }
                    )
            }

            queue("Polar Day")
            find(By.text("Polar Day"))
            take(1)

            device.executeShellCommand("cmd uimode night yes")
            queue("Two Lanterns")
            find(By.text("Two Lanterns")).click()
            find(By.desc(string(R.string.position)))
            take(2, atMs = 13_300)
            set { showLyrics.set(true) }
            take(3, atMs = 22_300)
            set { showLyrics.set(false) }
            queue("Refraction")
            set { showVisualizer.set(true) }
            take(4, atMs = 29_300)
            set { showVisualizer.set(false) }

            queue("Polar Day", "Black Lacquer", "Game Over", "Bramble", "The Long Way Down", "First Frost", "Iceworks", "Oasis", "Gulls")
            find(By.desc(string(R.string.queue))).click()
            find(By.desc(string(R.string.back_to_player)))
            take(5, atMs = 5_000)
            // To the player, and then out of it.
            device.pressBack()
            find(By.desc(string(R.string.position)))
            device.pressBack()

            val month = LocalDate.now().withDayOfMonth(1).minusMonths(1)
            runBlocking {
                val listening = app.database.listening()
                listening.insertPlays(plays(month.minusMonths(1), 425) + plays(month, 560))
                app.settings.pureBlack.set(true)
            }
            queue("Prism Theory")
            find(By.text(string(R.string.stats))).click()
            val name = By.text(month.format(DateTimeFormatter.ofPattern("LLLL yyyy")))
            find(By.text(string(R.string.month)))
            if (!device.hasObject(name)) {
                device
                    .findObject(By.scrollable(true))
                    .scrollUntil(Direction.DOWN, Until.hasObject(name))
            }
            find(name).click()
            find(By.text(string(R.string.wrapped_time)))
            take(6, atMs = 5_000)
            onMain {
                player.stop()
                player.release()
            }
        }
    }

    /** Also after a failure, because the emulator keeps its state for the tests that come next. */
    @After
    fun restoreAndroid() {
        device.executeShellCommand("cmd uimode night no")
        statusBar("exit")
    }

    private fun prepareStatusBar() {
        device.executeShellCommand("settings put global sysui_demo_allowed 1")
        statusBar("enter")
        statusBar("clock -e hhmm 1000")
        statusBar("battery -e level 100 -e plugged false")
        statusBar("network -e mobile hide -e wifi show -e level 4 -e fully true")
        statusBar("notifications -e visible false")
    }

    /** SystemUI's demo mode, which is made for pictures like these. */
    private fun statusBar(command: String) {
        device.executeShellCommand(
            "am broadcast -a com.android.systemui.demo -e command $command"
        )
    }

    /** Without tags, so that everything is named after its file. */
    private fun writeMusic(library: File) {
        library.deleteRecursively()
        val assets = instrumentation.context.assets
        val sound = assets.open("store/song.opus").use { it.readBytes() }
        for (album in storeAlbums) {
            val folder = File(library, "${album.artist}/(${album.year}) ${album.title}")
            folder.mkdirs()
            File(folder, "cover.webp").outputStream().use { cover ->
                assets.open("store/${album.title}.webp").use { it.copyTo(cover) }
            }
            album.songs.forEachIndexed { index, song ->
                File(folder, "%02d - %s.opus".format(index + 1, song)).writeBytes(sound)
            }
            if (album.title == "Night Ferry") {
                val file = File(folder, "04 - Two Lanterns.lrc")
                file.writeText(
                    lyrics
                        .mapIndexed { index, line -> "[00:%02d.00]%s\n".format(2 + 6 * index, line) }
                        .joinToString("")
                )
            }
        }
    }

    private fun useSettings(library: File) = runBlocking {
        app.dataStore.edit { it.clear() }
        app.settings.internet.set(false)
        app.settings.gainMeasure.set(Measure.NOTHING_NEW)
        app.settings.visualizer.set(Visualizer.Ink)
        app.settings.libraryFolder.set(library.path)
    }

    private fun connectPlayer() {
        val token = SessionToken(app, ComponentName(app, PlaybackService::class.java))
        player = onMain { MediaController.Builder(app, token).buildAsync().await() }
    }

    private fun song(title: String) = songs.getValue(title)

    /** Puts songs in the queue, and all others after them. Paused at the first one. */
    private fun queue(vararg titles: String) = onMain {
        player.pause()
        player.setMediaItems((titles.toSet() + songs.keys).map { song(it).toMediaItem() })
        player.prepare()
    }

    /** Plays by chance, but the same ones every time: some songs often, and more in the evening. */
    private fun plays(month: LocalDate, count: Int): List<Play> {
        val random = Random(7)
        val all = songs.values.sortedBy { it.path }.shuffled(random)
        return List(count) {
            val song = all[(all.size * random.nextDouble() * random.nextDouble()).toInt()]
            val day = month.withDayOfMonth(random.nextInt(1, month.lengthOfMonth() + 1))
            val hour = maxOf(random.nextInt(8, 23), random.nextInt(8, 23))
            Play(
                songKey = song.key,
                startedAt =
                    day.atTime(hour, random.nextInt(60))
                        .atZone(ZoneId.systemDefault())
                        .toInstant()
                        .toEpochMilli(),
                listenedMs = random.nextLong(180_000, 270_000),
                durationMs = 270_000,
                title = song.title,
                artist = song.artist,
                album = song.album,
                albumArtist = song.albumArtist,
            )
        }
    }

    /**
     * Takes a picture. With [atMs], when the current song has played up to there, for which it starts
     * a little earlier. That also gives covers and animations the time they need.
     */
    private fun take(number: Int, atMs: Long? = null) {
        runBlocking { delay(1.seconds) }
        if (atMs != null) {
            onMain {
                player.seekTo(0, atMs - 4_000)
                player.play()
                while (player.currentPosition < atMs) delay(20.milliseconds)
            }
        } else {
            runBlocking { delay(3.seconds) }
        }
        device.executeShellCommand("mkdir -p $folder")
        device.executeShellCommand("screencap -p $folder/$number.png")
        onMain { player.pause() }
    }

    private fun find(what: BySelector) =
        checkNotNull(device.wait(Until.findObject(what), 10_000)) { "$what is not on the screen" }

    private fun set(change: suspend Settings.() -> Unit) =
        runBlocking { app.settings.change() }

    private fun string(@StringRes id: Int) = app.getString(id)

    private fun <T> onMain(block: suspend () -> T): T =
        runBlocking(Dispatchers.Main) { withTimeout(20.seconds) { block() } }
}
