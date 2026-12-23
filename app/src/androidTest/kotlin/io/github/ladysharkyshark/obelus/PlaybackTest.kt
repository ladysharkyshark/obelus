package io.github.ladysharkyshark.obelus

import android.app.Activity
import android.content.ComponentName
import android.content.Intent
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.net.Uri
import android.os.ParcelFileDescriptor.AutoCloseInputStream
import androidx.media3.common.MediaItem
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.ladysharkyshark.obelus.playback.PlaybackService
import java.io.File
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.guava.await
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Plays quiet generated tones through the real service. Runs on a phone, which should have its
 * screen on and nothing else playing.
 */
@RunWith(AndroidJUnit4::class)
class PlaybackTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val audioManager = context.getSystemService(AudioManager::class.java)
    private val settings = Settings(context.dataStore)
    private val interruptionSettings =
        with(settings) {
            listOf(
                playAlongside,
                otherAppMinutes,
                shortSounds,
                resumeAfterCalls,
                pauseWhenUnplugged,
                unpluggedMinutes,
                pauseWhenSilent,
                silenceMinutes,
            )
        }
    private val videoAttributes =
        AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_MOVIE)
            .build()
    private val videoFocus = focusRequest(AudioManager.AUDIOFOCUS_GAIN)
    private val callFocus = focusRequest(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
    private val notificationFocus = focusRequest(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)

    /** Undoes what the test changed in the settings. */
    private lateinit var restoreSettings: suspend () -> Unit
    private lateinit var activity: Activity
    private lateinit var player: MediaController

    @Before
    fun connect() = runBlocking {
        val restore = interruptionSettings.map { remember(it) }
        restoreSettings = { restore.forEach { it() } }
        // Android only lets a visible app start background playback.
        activity =
            instrumentation.startActivitySync(
                Intent(context, MainActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        val token = SessionToken(context, ComponentName(context, PlaybackService::class.java))
        player = onMain { MediaController.Builder(context, token).buildAsync().await() }
    }

    @After
    fun disconnect() = runBlocking {
        audioManager.mode = AudioManager.MODE_NORMAL
        for (focus in listOf(videoFocus, callFocus, notificationFocus)) {
            audioManager.abandonAudioFocusRequest(focus)
        }
        onMain {
            player.stop()
            player.clearMediaItems()
            player.release()
            activity.finish()
        }
        restoreSettings()
    }

    /** Sets the default, and returns how to go back. */
    private suspend fun <T> remember(setting: Setting<T>): suspend () -> Unit {
        val before = setting.first()
        setting.set(setting.default)
        return { setting.set(before) }
    }

    private fun focusRequest(gain: Int): AudioFocusRequest =
        AudioFocusRequest.Builder(gain)
            .setAudioAttributes(videoAttributes)
            .setOnAudioFocusChangeListener {}
            .build()

    @Test
    fun playsAndReadsTags() = runBlocking {
        play("tagged.ogg")
        val metadata = onMain { player.mediaMetadata }
        assertEquals("†††", metadata.title.toString())
        assertEquals("Test Artist", metadata.artist.toString())
        assertEquals("†††", metadata.albumArtist.toString())
        assertNotNull(metadata.artworkData)
    }

    @Test
    fun otherAppPausesByDefault() = runBlocking {
        play("tagged.ogg")
        takeFocus(videoFocus)
        eventually("paused by the video") { !player.isPlaying }
    }

    @Test
    fun otherAppDoesNotPauseWhenPlayingAlongside() = runBlocking {
        settings.playAlongside.set(true)
        play("tagged.ogg")
        takeFocus(videoFocus)
        delay(2.seconds)
        assertAdvancing()
    }

    @Test
    fun callPausesAndResumesWhenPlayingAlongside() = runBlocking {
        settings.playAlongside.set(true)
        play("tagged.ogg")
        audioManager.mode = AudioManager.MODE_IN_COMMUNICATION
        eventually("paused by the call") { !player.isPlaying }
        audioManager.mode = AudioManager.MODE_NORMAL
        eventually("resumed after the call") { player.isPlaying }
    }

    @Test
    fun resumesOnceTheOtherAppIsQuiet() = runBlocking {
        settings.otherAppMinutes.set(5)
        play("tagged.ogg")
        takeFocus(videoFocus)
        eventually("paused by the video") { !player.isPlaying }
        withSound {
            delay(8.seconds)
            assertFalse("resumed during the video", onMain { player.isPlaying })
        }
        eventually("resumed after the video", 10.seconds) { player.isPlaying }
    }

    @Test
    fun staysPausedAfterTheOtherAppByDefault() = runBlocking {
        play("tagged.ogg")
        takeFocus(videoFocus)
        eventually("paused by the video") { !player.isPlaying }
        withSound { delay(2.seconds) }
        delay(8.seconds)
        assertFalse(onMain { player.isPlaying })
    }

    @Test
    fun shortInterruptionPausesAndResumes() = runBlocking {
        play("tagged.ogg")
        takeFocus(callFocus)
        eventually("paused by the call") { !player.isPlaying }
        audioManager.abandonAudioFocusRequest(callFocus)
        eventually("resumed after the call") { player.isPlaying }
    }

    @Test
    fun staysStoppedAfterCalls() = runBlocking {
        play("tagged.ogg")
        takeFocus(callFocus)
        eventually("paused by the call") { !player.isPlaying }
        onMain { player.stop() }
        audioManager.abandonAudioFocusRequest(callFocus)
        delay(2.seconds)
        assertFalse(onMain { player.playWhenReady })
    }

    @Test
    fun staysPausedAfterCallsIfToldTo() = runBlocking {
        settings.resumeAfterCalls.set(false)
        play("tagged.ogg")
        takeFocus(callFocus)
        eventually("paused by the call") { !player.isPlaying }
        audioManager.abandonAudioFocusRequest(callFocus)
        delay(2.seconds)
        assertFalse(onMain { player.isPlaying })
    }

    @Test
    fun notificationSoundsPauseOnlyIfToldTo() = runBlocking {
        for (choice in listOf(ShortSounds.Lower, ShortSounds.Ignore)) {
            settings.shortSounds.set(choice)
            play("tagged.ogg")
            takeFocus(notificationFocus)
            delay(1.seconds)
            assertAdvancing()
            audioManager.abandonAudioFocusRequest(notificationFocus)
        }

        // Also applies to what is playing already.
        settings.shortSounds.set(ShortSounds.Pause)
        delay(1.seconds)
        takeFocus(notificationFocus)
        eventually("paused by the notification") { !player.isPlaying }
        audioManager.abandonAudioFocusRequest(notificationFocus)
        eventually("resumed after the notification") { player.isPlaying }
    }

    @Test
    fun disconnectingHeadphonesPausesUnlessToldNotTo() = runBlocking {
        play("tagged.ogg")
        disconnectHeadphones()
        eventually("paused") { !player.isPlaying }

        settings.pauseWhenUnplugged.set(false)
        play("tagged.ogg")
        delay(1.seconds)
        disconnectHeadphones()
        delay(1.seconds)
        assertAdvancing()
    }

    /** Only the system may send this, and the emulator lets us act as the system. */
    private fun disconnectHeadphones() {
        val command = "su 0 am broadcast --user 0 -a ${AudioManager.ACTION_AUDIO_BECOMING_NOISY}"
        val output =
            AutoCloseInputStream(instrumentation.uiAutomation.executeShellCommand(command))
                .bufferedReader()
                .use { it.readText() }
        assertTrue(output, "Broadcast completed" in output)
    }

    /** Runs [block] while something other than the player makes a sound, although a silent one. */
    private suspend fun withSound(block: suspend () -> Unit) {
        val rate = 48_000
        val track =
            AudioTrack.Builder()
                .setAudioAttributes(videoAttributes)
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setSampleRate(rate)
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .build()
                )
                .setTransferMode(AudioTrack.MODE_STATIC)
                .setBufferSizeInBytes(rate * 2)
                .build()
        try {
            track.write(ShortArray(rate), 0, rate)
            track.setLoopPoints(0, rate, -1)
            track.play()
            block()
        } finally {
            track.release()
        }
    }

    private suspend fun play(asset: String) {
        val file = File(context.cacheDir, asset)
        instrumentation.context.assets.open(asset).use { input ->
            file.outputStream().use { input.copyTo(it) }
        }
        onMain {
            player.setMediaItem(MediaItem.fromUri(Uri.fromFile(file)))
            player.prepare()
            player.play()
        }
        eventually("playing") { player.isPlaying && player.currentPosition > 0 }
    }

    /** Asks for audio focus, as other apps do before they make a sound. */
    private fun takeFocus(request: AudioFocusRequest) {
        assertEquals(
            AudioManager.AUDIOFOCUS_REQUEST_GRANTED,
            audioManager.requestAudioFocus(request),
        )
    }

    private suspend fun assertAdvancing() {
        assertTrue("still playing", onMain { player.isPlaying })
        val before = onMain { player.currentPosition }
        delay(1.seconds)
        assertTrue("position advances", onMain { player.currentPosition } > before)
    }

    private suspend fun eventually(
        what: String,
        timeout: Duration = 5.seconds,
        condition: suspend () -> Boolean,
    ) {
        try {
            withTimeout(timeout) { while (!onMain(condition)) delay(50) }
        } catch (e: TimeoutCancellationException) {
            throw AssertionError("Timed out waiting until: $what", e)
        }
    }

    private suspend fun <T> onMain(block: suspend () -> T): T =
        withContext(Dispatchers.Main) { block() }
}
