package io.github.ladysharkyshark.obelus.ui

import android.app.Activity
import android.app.Instrumentation.ActivityMonitor
import android.app.Instrumentation.ActivityResult
import android.content.ClipboardManager
import android.content.Intent
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.ladysharkyshark.obelus.R
import io.github.ladysharkyshark.obelus.library.ScannedAlbum
import io.github.ladysharkyshark.obelus.musicbrainz.FakeMusicBrainz
import io.github.ladysharkyshark.obelus.sharing.StreamingService
import java.io.File
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** Asks a server on the phone itself. The test library has no tags, so this gives an album an ID. */
@RunWith(AndroidJUnit4::class)
class ShareTest : AppTest() {
    private val group = "00000000-0000-0000-0000-000000000001"
    private val address = "https://tidal.com/album/1"
    private val server =
        FakeMusicBrainz(
            lookedUp =
                """{"releases":[{"id":"1","relations":[
                    {"type":"streaming","url":{"resource":"$address"}}]}]}"""
        )
    private var shared: Intent? = null

    /** Takes the place of Android's page to share things. */
    private val monitor =
        object : ActivityMonitor() {
            override fun onStartActivity(intent: Intent): ActivityResult? {
                if (intent.action != Intent.ACTION_CHOOSER) return null
                shared = intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
                return ActivityResult(Activity.RESULT_OK, null)
            }
        }

    @Before
    fun addIds() {
        File(app.cacheDir, "links").deleteRecursively()
        app.musicBrainz.server = server.url
        onMain {
            val dao = app.database.library()
            val album = app.albums.value!!.single { it.title == shortAlbum.title }
            val songs = dao.songsOfAlbum(album.folder).first()
            val tagged = album.copy(releaseGroupId = group)
            dao.store(
                listOf(
                    ScannedAlbum(tagged, songs, emptyList(), emptyList(), emptyList(), emptyList())
                )
            )
        }
        eventually("the album has its ID") {
            app.albums.value!!.any { it.releaseGroupId == group }
        }
        instrumentation.addMonitor(monitor)
    }

    @After
    fun removeIds() {
        instrumentation.removeMonitor(monitor)
        server.close()
        // Makes the next scan read them again.
        runBlocking { app.database.library().deleteAlbums(app.albums.value!!.map { it.folder }) }
    }

    @Test
    fun albumIsSharedWithTheServiceThatWasTapped() {
        onMain { app.settings.internet.set(true) }
        openAlbumSheet()
        waitForText("Tidal")
        waitForText("MusicBrainz")
        tapText("Tidal")
        eventually("something is shared") { shared != null }
        assertEquals(
            string(R.string.share_text, shortAlbum.title, shortAlbum.artist) + "\n" + address,
            shared!!.getStringExtra(Intent.EXTRA_TEXT),
        )
        // It is saved while Android's page is already opening.
        eventuallyEquals("the last service", StreamingService.Tidal) {
            onMain { app.settings.lastSharedService.first() }
        }
    }

    @Test
    fun buttonOnlyCopiesTheLink() {
        onMain { app.settings.internet.set(true) }
        openAlbumSheet()
        waitForDescription(string(R.string.copy_link, "Tidal"))
        compose
            .onAllNodes(
                hasContentDescription(string(R.string.copy_link, "Tidal"))
            )
            .onFirst()
            .performClick()
        val clipboard = app.getSystemService(ClipboardManager::class.java)
        eventuallyEquals("what was copied", address) {
            onMain { clipboard.primaryClip?.getItemAt(0)?.text?.toString().orEmpty() }
        }
        assertEquals(null, shared)
    }

    @Test
    fun offlineTheMusicBrainzPageAndSearchesAreLeft() {
        openAlbumSheet()
        waitForText(string(R.string.share_search))
        waitForText("MusicBrainz")
        tapText("MusicBrainz")
        eventually("something is shared") { shared != null }
        assertTrue(
            shared!!
                .getStringExtra(Intent.EXTRA_TEXT)!!
                .endsWith("https://musicbrainz.org/release-group/$group")
        )
        assertTrue("nobody is asked", server.requests.isEmpty())
    }

    @Test
    fun menuOfASongCanAlsoShareItsAlbum() {
        openAlbum()
        waitForText("Bravo")
        compose.onNode(hasText("Bravo")).performTouchInput { longClick() }
        tapText(string(R.string.share))
        // The song has no ID, so only searches can be shared.
        waitForText(string(R.string.share_search))
        assertFalse(isShown("MusicBrainz"))
        tapText(string(R.string.share_album))
        waitForText("MusicBrainz")
    }

    private fun openAlbum() {
        eventually("the album is in the library") {
            compose.onAllNodes(album(shortAlbum.title)).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onAllNodes(album(shortAlbum.title)).onFirst().performClick()
    }

    private fun openAlbumSheet() {
        openAlbum()
        waitForText("Bravo")
        // Every song has such a button as well. The one of the album is above them.
        compose
            .onAllNodes(hasContentDescription(string(R.string.more)))
            .onFirst()
            .performClick()
        tapText(string(R.string.share))
    }
}
