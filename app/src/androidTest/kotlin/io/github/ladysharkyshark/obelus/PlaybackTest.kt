package io.github.ladysharkyshark.obelus

import android.app.Activity
import android.content.ComponentName
import android.content.Intent
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.net.Uri
import androidx.media3.common.MediaItem
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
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
    private val settings = Settings(context)
    private val videoFocus =
        AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MOVIE)
                    .build()
            )
            .setOnAudioFocusChangeListener {}
            .build()

    private var playAlongsideBefore = false
    private lateinit var activity: Activity
    private lateinit var player: MediaController

    @Before
    fun connect() = runBlocking {
        playAlongsideBefore = settings.playAlongside.first()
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
        audioManager.abandonAudioFocusRequest(videoFocus)
        onMain {
            player.stop()
            player.clearMediaItems()
            player.release()
            activity.finish()
        }
        settings.setPlayAlongside(playAlongsideBefore)
    }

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
    fun usesFileNameWithoutTags() = runBlocking {
        play("untagged.ogg")
        eventually("title is the file name") { player.mediaMetadata.title == "untagged.ogg" }
        assertAdvancing()
    }

    @Test
    fun otherAppPausesByDefault() = runBlocking {
        settings.setPlayAlongside(false)
        play("tagged.ogg")
        startVideo()
        eventually("paused by the video") { !player.isPlaying }
    }

    @Test
    fun otherAppDoesNotPauseWhenPlayingAlongside() = runBlocking {
        settings.setPlayAlongside(true)
        play("tagged.ogg")
        startVideo()
        delay(2.seconds)
        assertAdvancing()
    }

    @Test
    fun callPausesAndResumesWhenPlayingAlongside() = runBlocking {
        settings.setPlayAlongside(true)
        play("tagged.ogg")
        audioManager.mode = AudioManager.MODE_IN_COMMUNICATION
        eventually("paused by the call") { !player.isPlaying }
        audioManager.mode = AudioManager.MODE_NORMAL
        eventually("resumed after the call") { player.isPlaying }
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

    /** Asks for audio focus, as a video player does when a video starts. */
    private fun startVideo() {
        assertEquals(
            AudioManager.AUDIOFOCUS_REQUEST_GRANTED,
            audioManager.requestAudioFocus(videoFocus),
        )
    }

    private suspend fun assertAdvancing() {
        assertTrue("still playing", onMain { player.isPlaying })
        val before = onMain { player.currentPosition }
        delay(1.seconds)
        assertTrue("position advances", onMain { player.currentPosition } > before)
    }

    private suspend fun eventually(what: String, condition: suspend () -> Boolean) {
        try {
            withTimeout(5.seconds) { while (!onMain(condition)) delay(50) }
        } catch (e: TimeoutCancellationException) {
            throw AssertionError("Timed out waiting until: $what", e)
        }
    }

    private suspend fun <T> onMain(block: suspend () -> T): T =
        withContext(Dispatchers.Main) { block() }
}
