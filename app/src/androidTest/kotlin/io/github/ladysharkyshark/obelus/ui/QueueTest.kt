package io.github.ladysharkyshark.obelus.ui

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.test.swipeDown
import io.github.ladysharkyshark.obelus.QueuePosition
import io.github.ladysharkyshark.obelus.R
import kotlin.math.sign
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.Parameterized

/** Drags songs with a finger that moves in small steps, with the queue on either side. */
@RunWith(Parameterized::class)
class QueueTest(private val position: QueuePosition) : AppTest() {
    companion object {
        @JvmStatic @Parameterized.Parameters(name = "{0}") fun positions() = QueuePosition.entries
    }

    @Before
    fun choosePosition() = runBlocking { app.settings.queuePosition.set(position) }

    @Test
    fun songsStayWhereTheyAreDropped() {
        openQueue(shortAlbum)
        drag("Bravo", past = "Delta")
        assertOrder("Charlie Delta Bravo Echo Foxtrot Golf Hotel India")
        drag("Hotel", past = "Charlie")
        assertOrder("Hotel Charlie Delta Bravo Echo Foxtrot Golf India")
        drag("Bravo", past = "India")
        assertOrder("Hotel Charlie Delta Echo Foxtrot Golf India Bravo")
        drag("Bravo", past = "India")
        assertOrder("Hotel Charlie Delta Echo Foxtrot Golf Bravo India")
        assertOrderAfterReopening("Hotel Charlie Delta Echo Foxtrot Golf Bravo India")
    }

    @Test
    fun groupStaysTogetherWhereItIsDropped() {
        openQueue(shortAlbum)
        select("Delta", "Echo")
        drag("Delta", past = "Bravo")
        assertOrder("Delta Echo Bravo Charlie Foxtrot Golf Hotel India")
        drag("Delta", past = "Charlie")
        assertOrder("Bravo Charlie Delta Echo Foxtrot Golf Hotel India")
        drag("Echo", past = "India")
        assertOrder("Bravo Charlie Foxtrot Golf Hotel India Delta Echo")
        drag("Echo", past = "Golf")
        assertOrder("Bravo Charlie Foxtrot Delta Echo Golf Hotel India")
        assertTrue("still selected", isShown(selected(2)))
        assertOrderAfterReopening("Bravo Charlie Foxtrot Delta Echo Golf Hotel India")
    }

    @Test
    fun songsThatWereApartGatherWhereTheyAreDropped() {
        openQueue(shortAlbum)
        select("Bravo", "Echo", "Hotel")
        drag("Echo", past = "Golf")
        assertOrder("Charlie Delta Foxtrot Golf Bravo Echo Hotel India")
    }

    @Test
    fun otherSongCanBeDraggedDuringSelection() {
        openQueue(shortAlbum)
        select("Bravo", "Charlie")
        drag("Golf", past = "Echo")
        assertOrder("Bravo Charlie Delta Golf Echo Foxtrot Hotel India")
    }

    @Test
    fun pageStaysStillWhileDragging() {
        openQueue(shortAlbum)
        select("Bravo", "Charlie")
        val header = hasText(selected(2))
        val before = boundsOf(header)
        val finger = Finger(centerOf(handleOf("Bravo")))
        // Down across the page, up again, and further than the first song.
        for (direction in listOf(1, -1)) {
            repeat(30) {
                finger.moveBy(Offset(0f, direction * rowHeight / 4))
                assertEquals("the header while dragging", before, boundsOf(header))
            }
        }
        finger.lift()
        eventually("the queue is still open") { boundsOf(header) == before }
    }

    @Test
    fun swipingWorksAfterDragging() {
        openQueue(shortAlbum)
        drag("Bravo", past = "Charlie")
        assertOrder("Charlie Bravo Delta Echo Foxtrot Golf Hotel India")
        compose.onRoot().performTouchInput {
            when (position) {
                QueuePosition.Below -> swipeDown(startY = height * 0.2f, endY = height * 0.8f)
                QueuePosition.Right ->
                    swipe(Offset(width * 0.1f, centerY), Offset(width * 0.9f, centerY))
            }
        }
        waitForPlayerPage()
    }

    @Test
    fun quickSwipeOverSongsLeadsToPlayer() {
        openQueue(shortAlbum)
        quickSwipeBack()
        waitForPlayerPage()
    }

    @Test
    fun scrollingUpFastStopsAtTheFirstSong() {
        assumeTrue(position == QueuePosition.Below)
        openQueue(longAlbum)
        compose.onRoot().performTouchInput {
            swipe(Offset(centerX, height * 0.7f), Offset(centerX, height * 0.5f), 400)
        }
        eventually("scrolled down") { !isOnScreen(rowOf("Number 2")) }
        quickSwipeBack()
        eventually("scrolled up") { isOnScreen(rowOf("Number 2")) }
        compose.waitForIdle()
        assertTrue("the queue is still open", isOnScreen(isBackButton))
    }

    @Test
    fun longQueueScrollsWhileDraggingNearItsEnd() {
        openQueue(longAlbum)
        val finger = Finger(centerOf(handleOf("Number 2")))
        val bottom = compose.onRoot().fetchSemanticsNode().boundsInRoot.bottom
        while (finger.position.y < bottom - rowHeight * 1.5f) {
            finger.moveBy(Offset(0f, rowHeight / 4))
        }
        eventually("scrolled to the end") {
            finger.moveBy(Offset.Zero)
            compose.onAllNodes(hasText("Number 40")).fetchSemanticsNodes().isNotEmpty()
        }
        finger.lift()
        eventually("the song was moved far down") { upcoming().indexOf("Number 2") > 30 }
        assertEquals(longAlbum.songs.drop(1).toSet(), upcoming().toSet())
    }

    private fun openQueue(album: TestAlbum) {
        queue(album.title)
        openPlayer()
        openQueuePage()
    }

    /** Towards the player: short but fast, and across the songs. */
    private fun quickSwipeBack() {
        compose.onRoot().performTouchInput {
            val start = Offset(width * 0.3f, height * 0.45f)
            val way =
                when (position) {
                    QueuePosition.Below -> Offset(0f, height * 0.2f)
                    QueuePosition.Right -> Offset(width * 0.3f, 0f)
                }
            swipe(start, start + way, durationMillis = 100)
        }
    }

    private fun select(vararg songs: String) {
        for (song in songs) {
            compose.onNode(rowOf(song)).performTouchInput { longClick() }
            compose.waitForIdle()
        }
        assertTrue(isShown(selected(songs.size)))
    }

    private fun selected(count: Int) =
        app.resources.getQuantityString(R.plurals.selected, count, count)

    /** Drags [song] by its handle until it has just passed [past], then lets go. */
    private fun drag(song: String, past: String) {
        val finger = Finger(centerOf(handleOf(song)))
        val direction = (centerOf(rowOf(past)).y - finger.position.y).sign
        fun distance() = (centerOf(rowOf(past)).y - centerOf(rowOf(song)).y) * direction
        repeat(100) {
            if (distance() < 0) return@repeat
            finger.moveBy(Offset(0f, direction * rowHeight / 4))
        }
        assertTrue("“$song” gets past “$past”", distance() < 0)
        finger.lift()
    }

    /** One finger on the screen, wherever the things below it go. */
    private inner class Finger(var position: Offset) {
        init {
            compose.onRoot().performTouchInput {
                down(position)
                advanceEventTime(100)
            }
        }

        fun moveBy(offset: Offset) {
            position += offset
            compose.onRoot().performTouchInput { moveTo(position, delayMillis = 50) }
            compose.waitForIdle()
        }

        /** Holds still first, so that nothing is thrown. */
        fun lift() {
            compose.onRoot().performTouchInput {
                advanceEventTime(300)
                up()
            }
        }
    }

    /** Checks what will be played and what is on the screen, once a drop is over. */
    private fun assertOrder(songs: String) {
        val expected = songs.split(' ')
        // Neither a drop that is undone nor one that is still on its way should pass.
        compose.mainClock.advanceTimeBy(1_000)
        eventuallyEquals("the player's queue", expected) { upcoming() }
        eventuallyEquals("the queue on the screen", expected) { shownSongs(expected) }
    }

    private fun assertOrderAfterReopening(songs: String) {
        if (isShown(selected(2))) tap(R.string.stop_selecting)
        tap(R.string.back_to_player)
        waitForPlayerPage()
        openQueuePage()
        assertOrder(songs)
    }

    private fun upcoming(): List<String> = onMain {
        (player.currentMediaItemIndex + 1 until player.mediaItemCount).map {
            player.getMediaItemAt(it).mediaMetadata.title.toString()
        }
    }

    private fun shownSongs(songs: List<String>) =
        songs
            .filter { compose.onAllNodes(rowOf(it)).fetchSemanticsNodes().size == 1 }
            .sortedBy { centerOf(rowOf(it)).y }

    private val rowHeight by lazy { boundsOf(rowOf("Bravo", "Number 2")).height }

    /** Only songs in the queue can be moved, unlike the current one. */
    private fun rowOf(vararg songs: String): SemanticsMatcher =
        songs.map { hasText(it) }.reduce(SemanticsMatcher::or) and
            hasAnyDescendant(isHandle)

    private fun handleOf(song: String) = isHandle and hasAnyAncestor(hasText(song))

    private val isHandle = hasContentDescription(string(R.string.move))

    private val isBackButton = hasContentDescription(string(R.string.back_to_player))

    private fun boundsOf(matcher: SemanticsMatcher): Rect =
        compose.onNode(matcher).fetchSemanticsNode().boundsInRoot

    private fun centerOf(matcher: SemanticsMatcher) = boundsOf(matcher).center
}
