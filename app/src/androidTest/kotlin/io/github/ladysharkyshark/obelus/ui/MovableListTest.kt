package io.github.ladysharkyshark.obelus.ui

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import io.github.ladysharkyshark.obelus.R
import kotlin.math.sign
import org.junit.Assert.assertTrue

/** For pages with a list of songs that can be selected and dragged. */
abstract class MovableListTest : AppTest() {
    protected fun select(vararg songs: String) {
        for (song in songs) {
            // Not by its handle, because songs before the current one have none.
            val isInList = hasAnyAncestor(hasScrollToIndexAction())
            compose.onNode(hasText(song) and hasClickAction() and isInList).performTouchInput {
                longClick()
            }
            compose.waitForIdle()
        }
        assertTrue("${songs.size} are selected", isShown(selected(songs.size)))
    }

    protected fun selected(count: Int) =
        app.resources.getQuantityString(R.plurals.selected, count, count)

    /** Drags [song] by its handle until it has just passed [past], then lets go. */
    protected fun drag(song: String, past: String) {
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
    protected inner class Finger(var position: Offset) {
        init {
            compose.onRoot().performTouchInput {
                down(position)
                advanceEventTime(100)
            }
        }

        fun moveBy(offset: Offset) {
            position += offset
            compose.onRoot().performTouchInput {
                moveTo(position, delayMillis = 50)
                // Real fingers also report that they stay where they are. The handle ignores that,
                // and after two in a row, the list or the page behind it can take over the finger.
                repeat(2) { moveTo(position) }
            }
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

    protected fun shownSongs(songs: List<String>) =
        songs
            .filter { compose.onAllNodes(rowOf(it)).fetchSemanticsNodes().size == 1 }
            .sortedBy { centerOf(rowOf(it)).y }

    /** All rows are the same, and some can be partly out of sight. */
    protected val rowHeight by lazy {
        val isRow = hasClickAction() and hasAnyDescendant(isHandle)
        compose.onAllNodes(isRow).fetchSemanticsNodes().first().size.height.toFloat()
    }

    /** Only songs in the list can be moved, unlike the current one above the queue. */
    protected fun rowOf(vararg songs: String): SemanticsMatcher =
        songs.map { hasText(it) }.reduce(SemanticsMatcher::or) and
            hasAnyDescendant(isHandle)

    protected fun handleOf(song: String) = isHandle and hasAnyAncestor(hasText(song))

    protected val isHandle = hasContentDescription(string(R.string.move))

    protected fun boundsOf(matcher: SemanticsMatcher): Rect =
        compose.onNode(matcher).fetchSemanticsNode().boundsInRoot

    protected fun centerOf(matcher: SemanticsMatcher) = boundsOf(matcher).center
}
