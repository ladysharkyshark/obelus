package io.github.ladysharkyshark.obelus.ui

import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTouchInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.ladysharkyshark.obelus.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Going back, and coming back from other apps, leads to where one was. */
@RunWith(AndroidJUnit4::class)
class NavigationTest : AppTest() {
    @Test
    fun songTappedInAnAlbumPlaysItsAlbumFromThere() {
        openAlbum(shortAlbum.title)
        tapText("Charlie")
        eventuallyEquals("the whole album is in the queue", shortAlbum.songs) {
            onMain { List(player.mediaItemCount) { "${player.getMediaItemAt(it).mediaMetadata.title}" } }
        }
        eventually("it plays") { onMain { player.isPlaying && player.currentMediaItemIndex >= 2 } }
    }

    @Test
    fun backFromAnAlbumKeepsTheScrollPosition() {
        val before = scrollLibraryTo("Album 40")
        compose.onNode(album("Album 40")).performClick()
        waitForText("Song 40")
        pressBack()
        // The album's own page also shows its title.
        eventually("the album is closed") { !isShown("Song 40") }
        assertEquals("place of the album", before, boundsOfAlbum("Album 40"))
    }

    @Test
    fun backStopsSelectingThenLeavesTheQueueThenThePlayer() {
        queue(shortAlbum.title)
        openPlayer()
        openQueuePage()
        compose.onNode(hasText("Bravo")).performTouchInput { longClick() }
        waitForDescription(string(R.string.stop_selecting))

        pressBack()
        eventually("the queue without a selection") {
            isOnScreen(hasContentDescription(string(R.string.back_to_player)))
        }
        pressBack()
        waitForPlayerPage()
        pressBack()
        waitForDescription(shortAlbum.title)
        assertFalse(isOnScreen(hasContentDescription(string(R.string.position))))
    }

    @Test
    fun albumAndYearInThePlayerLeadToTheAlbum() {
        queue(shortAlbum.title)
        openPlayer()
        val album = hasText(shortAlbum.title) and hasText("2001", substring = true)
        eventually("the album and its year are shown") { isOnScreen(album) }
        compose.onNode(album).performClick()
        eventually("the player is closed") {
            !isOnScreen(hasContentDescription(string(R.string.position)))
        }
        waitForText("Bravo")
    }

    @Test
    fun switchingAppsKeepsTheScrollPosition() {
        val before = scrollLibraryTo("Album 40")
        switchAppAndBack()
        assertEquals("place of the album", before, boundsOfAlbum("Album 40"))
    }

    @Test
    fun switchingAppsKeepsLyricsOpen() {
        queue(shortAlbum.title)
        openPlayer()
        tap(R.string.lyrics)
        waitForText("Second line")
        switchAppAndBack()
        waitForText("Second line")
        waitForPlayerPage()
    }

    @Test
    fun switchingAppsKeepsTheQueueAndItsSelectionOpen() {
        queue(shortAlbum.title)
        openPlayer()
        openQueuePage()
        compose.onNode(hasText("Bravo")).performTouchInput { longClick() }
        waitForDescription(string(R.string.stop_selecting))
        switchAppAndBack()
        compose.waitForIdle()
        assertTrue(isOnScreen(hasContentDescription(string(R.string.stop_selecting))))
    }

    private fun openAlbum(title: String) {
        scrollLibraryTo(title)
        compose.onNode(album(title)).performClick()
    }

    private fun scrollLibraryTo(title: String): Rect {
        compose.onNode(hasScrollToIndexAction()).performScrollToNode(album(title))
        return boundsOfAlbum(title)
    }

    private fun boundsOfAlbum(title: String): Rect {
        eventually("“$title” is shown") {
            compose.onAllNodes(album(title)).fetchSemanticsNodes().isNotEmpty()
        }
        compose.waitForIdle()
        return compose.onNode(album(title)).fetchSemanticsNode().boundsInRoot
    }
}
