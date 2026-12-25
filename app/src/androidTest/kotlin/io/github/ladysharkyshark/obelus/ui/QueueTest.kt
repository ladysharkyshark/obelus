package io.github.ladysharkyshark.obelus.ui

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.test.swipeDown
import androidx.media3.common.Player
import io.github.ladysharkyshark.obelus.QueuePosition
import io.github.ladysharkyshark.obelus.R
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.Parameterized

/** Drags songs with a finger that moves in small steps, with the queue on either side. */
@RunWith(Parameterized::class)
class QueueTest(private val position: QueuePosition) : MovableListTest() {
    companion object {
        @JvmStatic @Parameterized.Parameters(name = "{0}") fun positions() = QueuePosition.entries
    }

    @Before
    fun choosePosition() = runBlocking { app.settings.queuePosition.set(position) }

    @Before
    @After
    fun removeFavorites() = runBlocking {
        val dao = app.database.listening()
        for (favorite in dao.allFavorites()) dao.removeFavorite(favorite.songKey)
    }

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
    fun swipingDownClosesThePlayer() {
        queue(shortAlbum.title)
        openPlayer()
        quickSwipeDown()
        waitForLibrary()

        // Slowly, and with something that can be touched below the finger.
        openPlayer()
        val finger = Finger(centerOf(hasContentDescription(string(R.string.next))))
        repeat(6) { finger.moveBy(Offset(0f, -rootHeight * 0.1f)) }
        finger.lift()
        if (position == QueuePosition.Below) {
            waitForQueuePage()
            tap(R.string.back_to_player)
        }
        waitForPlayerPage()
        compose.waitForIdle()
        compose.onRoot().performTouchInput {
            swipe(Offset(centerX, height * 0.2f), Offset(centerX, height * 0.8f), 2_000)
        }
        waitForLibrary()
        assertEquals("nothing was tapped", "Alpha", currentSong())
    }

    @Test
    fun playerFollowsTheFingerAndReturnsIfItGoesBack() {
        queue(shortAlbum.title)
        openPlayer()
        compose.waitForIdle()
        val slider = hasContentDescription(string(R.string.position))
        val before = boundsOf(slider)
        val finger = Finger(Offset(rootWidth / 2, rootHeight * 0.2f))
        val start = finger.position
        repeat(4) { finger.moveBy(Offset(0f, rootHeight * 0.05f)) }
        compose.waitForIdle()
        val moved = boundsOf(slider).top - before.top
        val slop = 40 * app.resources.displayMetrics.density
        assertEquals("follows the finger", finger.position.y - start.y, moved, slop)
        assertTrue("the library appears behind it", isShownInLibrary())

        repeat(3) { finger.moveBy(Offset(0f, -rootHeight * 0.05f)) }
        finger.lift()
        eventually("the player is back in its place") { boundsOf(slider) == before }
        eventually("the library is gone") { !isShownInLibrary() }
        openQueuePage()
    }

    @Test
    fun swipingDownFromTheQueueStopsAtThePlayer() {
        openQueue(shortAlbum)
        select("Bravo")
        when (position) {
            QueuePosition.Below ->
                compose.onRoot().performTouchInput {
                    // Further than the player's page is high, so there is some left at its start.
                    swipe(Offset(centerX, height * 0.12f), Offset(centerX, height * 0.98f), 600)
                }
            QueuePosition.Right -> {
                quickSwipeDown()
                compose.waitForIdle()
                assertTrue("the queue is still open", isShown(selected(1)))
                // Android stretches the list and catches fingers until it is back in shape, in real
                // time that Compose doesn't wait for.
                Thread.sleep(2_000)
                quickSwipeBack()
            }
        }
        waitForPlayerPage()
        compose.waitForIdle()
        waitForPlayerPage()
        // Also with a selection left behind on the queue's page.
        quickSwipeDown()
        waitForLibrary()
    }

    @Test
    fun swipingDownOverLyricsScrollsThem() {
        queue(shortAlbum.title)
        openPlayer()
        tap(R.string.lyrics)
        waitForText("Second line")
        compose.waitForIdle()
        quickSwipeDown()
        compose.waitForIdle()
        waitForPlayerPage()
        // Beside them, it works.
        compose.onNode(hasText("Alpha")).performTouchInput {
            swipe(center, center + Offset(0f, rootHeight * 0.2f), 100)
        }
        waitForLibrary()
    }

    @Test
    fun swipingDownCanBeTurnedOff() {
        runBlocking { app.settings.playerSwipeDown.set(false) }
        queue(shortAlbum.title)
        openPlayer()
        compose.waitForIdle()
        quickSwipeDown()
        compose.waitForIdle()
        waitForPlayerPage()

        // The setting for the queue is another one.
        runBlocking {
            app.settings.playerSwipeDown.set(true)
            app.settings.queueSwipe.set(false)
        }
        compose.waitForIdle()
        eventually("the player closes") {
            quickSwipeDown()
            isShownInLibrary() && !isShownInPlayer()
        }
    }

    @Test
    fun menuStaysInTheBottomCorner() {
        val menu = hasContentDescription(string(R.string.more))
        queue(shortAlbum.title)
        openPlayer()
        val before = boundsOf(menu)
        assertTrue(
            "within reach of the thumb",
            before.top > compose.onRoot().fetchSemanticsNode().boundsInRoot.height * 0.75f,
        )
        openQueuePage()
        assertEquals("the menu on the queue's page", before, boundsOf(menu))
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

    @Test
    fun earlierSongsStayAndCanBePlayedAgain() {
        // The test songs would end too soon.
        onMain { player.repeatMode = Player.REPEAT_MODE_ONE }
        openQueue(longAlbum, at = 20)
        assertTrue("opens at the current song", isAtTop("Number 21"))
        assertFalse(isOnScreen(hasText("Number 20")))
        scrollToEarlierSongs()
        compose.onNode(hasText("Number 20")).performClick()
        eventuallyEquals("the current song", "Number 20") { currentSong() }
        eventuallyEquals("the songs after it", longAlbum.songs.drop(20)) { upcoming() }
        eventually("the list goes to it") { isAtTop("Number 20") }

        scrollToEarlierSongs()
        tap(R.string.back_to_player)
        waitForPlayerPage()
        openQueuePage()
        eventually("opens at the current song again") { isAtTop(currentSong()) }
    }

    @Test
    fun listFollowsTheCurrentSong() {
        openQueue(longAlbum, at = 20)
        for (next in listOf("Number 22", "Number 23")) {
            onMain { player.seekToNextMediaItem() }
            eventually("“$next” is at the top") { isAtTop(next) }
        }
        scrollToEarlierSongs()
        assertTrue("the song that was just played", isOnScreen(hasText("Number 22")))
    }

    @Test
    fun draggingToTheTopStopsAtTheCurrentSong() {
        openQueue(longAlbum, at = 20)
        compose.onRoot().performTouchInput {
            swipe(Offset(centerX, height * 0.7f), Offset(centerX, height * 0.3f), 1_000)
        }
        eventually("scrolled down") { !isOnScreen(rowOf("Number 22")) }
        assertTrue("the current song is still shown", isAtTop("Number 21"))
        val song = "Number 29"
        val finger = Finger(centerOf(handleOf(song)))
        val place = boundsOf(hasText("Number 21") and isInQueue)
        while (finger.position.y > place.bottom) finger.moveBy(Offset(0f, -rowHeight / 4))
        eventually("scrolled to the top") {
            finger.moveBy(Offset.Zero)
            isOnScreen(rowOf("Number 22"))
        }
        repeat(20) { finger.moveBy(Offset.Zero) }
        // The list can't be told apart by its scrolling now, because dragging switches that off.
        val places = compose.onAllNodes(hasText("Number 21")).fetchSemanticsNodes()
        assertTrue("the current song stays in place", places.any { it.boundsInRoot == place })
        finger.lift()
        eventuallyEquals("the next song", song) { upcoming().first() }
    }

    @Test
    fun earlierSongsAreMovedAndRemovedWithTheOthers() {
        openQueue(shortAlbum, at = 2)
        scrollToFirstSong()
        select("Bravo", "Golf")
        tapText(string(R.string.play_next))
        eventuallyEquals("the queue", "Alpha Charlie Bravo Golf Delta Echo Foxtrot Hotel India") {
            queued()
        }
        select("Alpha", "Echo")
        tapText(string(R.string.remove))
        eventuallyEquals("the queue", "Charlie Bravo Golf Delta Foxtrot Hotel India") { queued() }
        assertEquals("the current song", "Charlie", currentSong())
    }

    @Test
    fun earlierSongsComeAlongWhenTheSelectionIsDragged() {
        openQueue(shortAlbum, at = 2)
        scrollToFirstSong()
        select("Alpha", "Foxtrot")
        drag("Foxtrot", past = "Delta")
        assertOrder("Alpha Foxtrot Delta Echo Golf Hotel India")
        assertEquals("Bravo Charlie Alpha Foxtrot Delta Echo Golf Hotel India", queued())
        assertEquals("the current song", "Charlie", currentSong())
    }

    @Test
    fun selectingAllLeavesOutTheCurrentSong() {
        openQueue(shortAlbum, at = 2)
        select("Delta")
        tap(R.string.select_all)
        waitForText(selected(shortAlbum.songs.size - 1))
    }

    @Test
    fun selectedSongsBecomeFavoritesUnlessOneIsAlready() {
        val add = string(R.string.add_favorite)
        val remove = string(R.string.remove_favorite)
        openQueue(shortAlbum, at = 2)
        scrollToFirstSong()
        select("Bravo", "Delta")
        assertFalse("none is a favorite", isShown(remove))
        tapText(add)
        eventuallyEquals("the favorites", setOf("Bravo", "Delta")) { favorites() }

        select("Bravo", "Echo")
        waitForText(remove)
        assertFalse("one is a favorite", isShown(add))
        tapText(remove)
        eventuallyEquals("the favorites", setOf("Delta")) { favorites() }
    }

    /** With the song at [at] as the current one. */
    private fun openQueue(album: TestAlbum, at: Int = 0) {
        queue(album.title)
        onMain { player.seekToDefaultPosition(at) }
        openPlayer()
        openQueuePage()
    }

    /** Not with a finger, which could pull too far. The list would then still be moving back. */
    private fun scrollToFirstSong() {
        val isList =
            hasScrollToIndexAction() and
                !hasAnyDescendant(hasScrollToIndexAction()) and
                hasAnyDescendant(hasText(string(R.string.playing_next)))
        compose.onNode(isList).performScrollToIndex(0)
        compose.waitForIdle()
    }

    /** Slowly, and not far enough to lose sight of the current song's neighbors. */
    private fun scrollToEarlierSongs() {
        compose.onRoot().performTouchInput {
            swipe(Offset(centerX, height * 0.4f), Offset(centerX, height * 0.6f), 1_000)
        }
        compose.waitForIdle()
    }

    /** Whether [song] is the current one, right below the title of the page. */
    private fun isAtTop(song: String): Boolean {
        // All others can be tapped.
        val isCurrent = hasText(song) and isInQueue and !hasClickAction()
        val found = compose.onAllNodes(isCurrent).fetchSemanticsNodes().singleOrNull()
        return found != null &&
            found.boundsInRoot.top - boundsOf(hasText(string(R.string.queue))).bottom < rowHeight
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

    /** Short but fast, and across the cover. */
    private fun quickSwipeDown() {
        compose.onRoot().performTouchInput {
            val start = Offset(centerX, height * 0.25f)
            swipe(start, start + Offset(0f, height * 0.2f), durationMillis = 100)
        }
    }

    private fun waitForLibrary() =
        eventually("the player is closed") { isShownInLibrary() && !isShownInPlayer() }

    /** Looks for an album at the top of the library that isn't in the player, which shows its title. */
    private fun isShownInLibrary() =
        compose.onAllNodes(album("Album 10")).fetchSemanticsNodes().isNotEmpty()

    private fun isShownInPlayer() = isOnScreen(hasContentDescription(string(R.string.position)))

    private val rootHeight
        get() = compose.onRoot().fetchSemanticsNode().boundsInRoot.height

    private val rootWidth
        get() = compose.onRoot().fetchSemanticsNode().boundsInRoot.width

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

    private val isBackButton = hasContentDescription(string(R.string.back_to_player))

    /** The player's page can also show the current song. */
    private val isInQueue = hasAnyAncestor(hasScrollToIndexAction())

    private fun favorites() = runBlocking {
        app.database.listening().favorites().first().map { it.title }.toSet()
    }

    private fun queued(): String = onMain {
        (0 until player.mediaItemCount).joinToString(" ") {
            "${player.getMediaItemAt(it).mediaMetadata.title}"
        }
    }

    private fun currentSong() = onMain { player.currentMediaItem!!.mediaMetadata.title.toString() }

    private fun upcoming(): List<String> = onMain {
        (player.currentMediaItemIndex + 1 until player.mediaItemCount).map {
            player.getMediaItemAt(it).mediaMetadata.title.toString()
        }
    }
}
