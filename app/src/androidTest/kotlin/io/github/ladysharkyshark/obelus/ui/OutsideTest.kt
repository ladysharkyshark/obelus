package io.github.ladysharkyshark.obelus.ui

import android.Manifest
import android.app.ActivityManager
import android.content.ComponentName
import android.content.Intent
import android.content.pm.ShortcutManager
import android.media.session.MediaSessionManager
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.ladysharkyshark.obelus.R
import io.github.ladysharkyshark.obelus.Shortcut
import io.github.ladysharkyshark.obelus.playback.PlayTile
import io.github.ladysharkyshark.obelus.playback.PlaybackService
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.guava.await
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

/** Playing from outside of the app: its icon, the quick settings, and buttons on headphones. */
@RunWith(AndroidJUnit4::class)
class OutsideTest : AppTest() {
    @Test
    fun iconOffersShortcuts() {
        val offered = app.getSystemService(ShortcutManager::class.java).dynamicShortcuts
        assertEquals(
            Shortcut.entries.map { string(it.label) },
            offered.sortedBy { it.rank }.map { it.shortLabel.toString() },
        )
    }

    @Test
    fun shortcutContinuesPlaying() {
        queue(shortAlbum.title)
        choose(Shortcut.Continue)
        eventually("it plays") { onMain { player.isPlaying } }
        waitForPlayerPage()
    }

    @Test
    fun shortcutShufflesAllSongs() {
        choose(Shortcut.ShuffleSongs)
        eventually("it plays") { onMain { player.isPlaying } }
        val all = testAlbums.flatMap { it.songs }
        val queue = onMain { titlesInQueue() }
        assertEquals("every song once", all.sorted(), queue.sorted())
        waitForPlayerPage()
    }

    @Test
    fun shortcutShufflesFavorites() {
        val favorites = onMain {
            val folder = app.albums.value!!.single { it.title == shortAlbum.title }.folder
            app.database.library().songsOfAlbum(folder).first().take(3)
        }
        onMain { favorites.forEach { app.setFavorite(it, true) } }
        try {
            choose(Shortcut.ShuffleFavorites)
            eventually("it plays") { onMain { player.isPlaying } }
            assertEquals(shortAlbum.songs.take(3), onMain { titlesInQueue() }.sorted())
        } finally {
            onMain { favorites.forEach { app.setFavorite(it, false) } }
        }
    }

    @Test
    fun shortcutOpensSearch() {
        choose(Shortcut.Search)
        waitForText(string(R.string.search_hint))
    }

    @Test
    fun tilePlaysAndPauses() {
        val tile = ComponentName(app, PlayTile::class.java).flattenToString()
        queue(shortAlbum.title)
        shell("cmd statusbar add-tile $tile")
        try {
            Thread.sleep(2_000) // Android says nothing when the tile can be tapped.
            shell("cmd statusbar click-tile $tile")
            eventually("it plays") { onMain { player.isPlaying } }
            shell("cmd statusbar click-tile $tile")
            eventually("it is paused") { onMain { !player.playWhenReady } }
        } finally {
            shell("cmd statusbar remove-tile $tile")
        }
    }

    @Test
    fun playButtonContinuesTheQueueAfterClosing() {
        queue(shortAlbum.title)
        onMain { player.shuffleModeEnabled = true }
        eventually("it is shuffled") { onMain { titlesInQueue() } != shortAlbum.songs }
        val shuffled = onMain {
            player.seekTo(3, 0)
            player.play()
            titlesInQueue()
        }
        eventually("it plays") { onMain { player.isPlaying } }
        onMain {
            player.pause()
            // The songs are short. On a slow machine, this one could be over before the test looks.
            player.seekTo(3, 0)
        }
        eventually("the queue is stored") {
            onMain {
                val state = app.database.queue().state()
                state?.index == 3 &&
                    state.positionMs == 0L &&
                    app.database.queue().songs(original = false).size == shuffled.size
            }
        }

        closePlayer()
        shell("cmd media_session dispatch play")
        eventually("the player starts") { isServiceRunning() }
        connect()
        eventually("it plays") { onMain { player.isPlaying } }
        onMain {
            assertEquals(shuffled, titlesInQueue())
            assertEquals(3, player.currentMediaItemIndex)
            assertEquals("still shuffled", true, player.shuffleModeEnabled)
        }
    }

    private fun choose(shortcut: Shortcut) {
        val offered = app.getSystemService(ShortcutManager::class.java).dynamicShortcuts
        val intent = offered.single { it.id == shortcut.name }.intent!!
        app.startActivity(Intent(intent).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    private suspend fun titlesInQueue() =
        List(player.mediaItemCount) { "${player.getMediaItemAt(it).mediaMetadata.title}" }

    /** What happens some time after pausing and leaving the app. */
    private fun closePlayer() {
        activity.close()
        onMain { player.release() }
        // Both at once: Android sends buttons to the session for as long as there is one, and Media3
        // can start the service, with a new session, once more to update the notification. Mostly it
        // stops that by itself. Stopping it too soon crashes the app, so leave it some time.
        var next = TimeSource.Monotonic.markNow()
        eventually("the service and its session are gone") {
            if (next.hasPassedNow()) {
                app.stopService(Intent(app, PlaybackService::class.java))
                next += 3.seconds
            }
            !hasSession() && !isServiceRunning()
        }
    }

    private fun connect() {
        val token = SessionToken(app, ComponentName(app, PlaybackService::class.java))
        player = onMain { MediaController.Builder(app, token).buildAsync().await() }
    }

    private fun hasSession(): Boolean {
        val automation = instrumentation.uiAutomation
        automation.adoptShellPermissionIdentity(Manifest.permission.MEDIA_CONTENT_CONTROL)
        try {
            return app.getSystemService(MediaSessionManager::class.java).getActiveSessions(null)
                .any { it.packageName == app.packageName }
        } finally {
            automation.dropShellPermissionIdentity()
        }
    }

    @Suppress("DEPRECATION") // Still works for an app's own services.
    private fun isServiceRunning() =
        app.getSystemService(ActivityManager::class.java).getRunningServices(100).any {
            it.service.className == PlaybackService::class.java.name
        }
}
