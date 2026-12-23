package io.github.ladysharkyshark.obelus.ui

import android.app.Notification
import android.app.NotificationManager
import androidx.media3.common.Player
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.ladysharkyshark.obelus.OutsideButton
import io.github.ladysharkyshark.obelus.R
import io.github.ladysharkyshark.obelus.playback.addToQueue
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import org.junit.runner.RunWith

/** Ending playback for good, with and without the queue. */
@RunWith(AndroidJUnit4::class)
class StopTest : AppTest() {
    @Test
    fun stoppingKeepsTheQueue() {
        playFourthSong()
        openPlayer()
        choose(R.string.stop)
        assertStopped()
        val index = onMain { player.currentMediaItemIndex }
        assertEquals(shortAlbum.songs.size, onMain { player.mediaItemCount })

        waitForText(shortAlbum.songs[index])
        tap(R.string.play)
        eventually("it plays again") { onMain { player.isPlaying } }
        assertEquals("the song", index, onMain { player.currentMediaItemIndex })
        eventually("the notification is back") { hasNotification() }
    }

    @Test
    fun clearingEmptiesTheQueue() {
        playFourthSong()
        openPlayer()
        openQueuePage()
        choose(R.string.clear_queue)
        waitForText(string(R.string.clear_queue_title))
        tapInDialog(string(R.string.cancel))
        eventually("the question is gone") { !isShown(string(R.string.clear_queue_title)) }
        assertEquals(shortAlbum.songs.size, onMain { player.mediaItemCount })

        // The songs are short, so make sure that one is still playing.
        onMain { player.seekTo(3, 0) }
        choose(R.string.clear_queue)
        waitForText(string(R.string.clear_queue_title))
        tapInDialog(string(R.string.clear))
        assertStopped()
        eventually("the queue is empty") { onMain { player.mediaItemCount } == 0 }
        eventually("the small player is gone") { shortAlbum.songs.none(::isShown) }
        eventually("the empty queue is stored") {
            onMain { app.database.queue().songs(original = false).isEmpty() }
        }

        onMain {
            val folder = app.albums.value!!.single { it.title == shortAlbum.title }.folder
            player.addToQueue(app.database.library().songsOfAlbum(folder).first())
        }
        eventually("the next queue is ready") {
            onMain { player.playbackState == Player.STATE_READY }
        }
        assertFalse("plays by itself", onMain { player.playWhenReady })
    }

    @Test
    fun clearingAPausedQueueDoesNotAsk() {
        queue(shortAlbum.title)
        openPlayer()
        choose(R.string.clear_queue)
        eventually("the queue is empty") { onMain { player.mediaItemCount } == 0 }
    }

    @Test
    fun outsideButtonStops() {
        runBlocking {
            app.settings.outsideButtons.set(
                listOf(OutsideButton.Stop, OutsideButton.None, OutsideButton.None)
            )
        }
        playFourthSong()
        val label = string(R.string.stop)
        eventually("the notification has the button") {
            notification()?.actions.orEmpty().any { it.title == label }
        }
        notification()!!.actions.single { it.title == label }.actionIntent.send()
        assertStopped()
        assertEquals(shortAlbum.songs.size, onMain { player.mediaItemCount })
    }

    private fun playFourthSong() {
        queue(shortAlbum.title)
        onMain {
            player.seekTo(3, 0)
            player.play()
        }
        eventually("it plays") { onMain { player.isPlaying } }
        eventually("there is a notification") { hasNotification() }
    }

    private fun choose(item: Int) {
        tap(R.string.more)
        tapText(string(item))
    }

    private fun assertStopped() {
        eventually("it is stopped") {
            onMain { player.playbackState == Player.STATE_IDLE && !player.playWhenReady }
        }
        eventually("the notification is gone") { !hasNotification() }
    }

    private fun hasNotification() = notification() != null

    /** The one with the media controls. */
    private fun notification(): Notification? =
        app.getSystemService(NotificationManager::class.java)
            .activeNotifications
            .map { it.notification }
            .find { it.extras.containsKey(Notification.EXTRA_MEDIA_SESSION) }
}
