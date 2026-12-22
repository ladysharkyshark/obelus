package io.github.ladysharkyshark.obelus.ui

import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.room3.executeSQL
import androidx.room3.useWriterConnection
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.ladysharkyshark.obelus.R
import io.github.ladysharkyshark.obelus.library.Favorite
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** Selects favorites with a finger, to change several at once. */
@RunWith(AndroidJUnit4::class)
class FavoritesTest : AppTest() {
    private val dao = app.database.listening()

    @Before
    @After
    fun removeFavorites() = runBlocking {
        for (favorite in dao.allFavorites()) dao.removeFavorite(favorite.songKey)
    }

    @Test
    fun selectedFavoritesAreRemovedAndComeBackAsTheyWere() {
        open("Alpha", "Bravo", "Charlie", "Delta")
        val before = stored()
        select("Alpha")
        select("Charlie", count = 2)
        tap(R.string.select_between)
        waitForText(selected(3))
        tapText(string(R.string.remove))
        eventuallyEquals("the favorites", listOf("Delta")) { titles() }
        assertFalse("still selecting", isShown(selected(3)))

        tapText(string(R.string.undo))
        eventuallyEquals("the favorites with their dates", before) { stored() }
        waitForText("Alpha")
    }

    @Test
    fun allForgottenFavoritesAreRemovedTogether() {
        // Other tests play the same songs, on a slow machine for long enough to count.
        runBlocking { app.database.useWriterConnection { it.executeSQL("DELETE FROM Play") } }
        open("Alpha", "Bravo")
        tapText(string(R.string.forgotten))
        select("Bravo")
        tap(R.string.select_all)
        waitForText(selected(2))
        tapText(string(R.string.remove))
        eventuallyEquals("the favorites", emptyList<Favorite>()) { stored() }
        // The message is also there when nothing else is.
        tapText(string(R.string.undo))
        eventuallyEquals("the favorites", listOf("Alpha", "Bravo")) { titles() }
    }

    @Test
    fun selectedFavoritesAreQueuedAndTheRestIsPlayed() {
        open("Alpha", "Bravo", "Charlie")
        select("Alpha")
        select("Charlie", count = 2)
        tapText(string(R.string.queue))
        eventuallyEquals("the queue", listOf("Alpha", "Charlie")) { queued() }
        assertFalse("still selecting", isShown(selected(2)))
        // Without a selection, a tap plays again.
        compose.onNode(rowOf("Bravo")).performClick()
        eventuallyEquals("the queue", listOf("Alpha", "Bravo", "Charlie")) { queued() }
    }

    /** Makes [songs] favorites, the first one last, and opens their page. */
    private fun open(vararg songs: String) {
        runBlocking {
            val folder = app.albums.value!!.single { it.title == shortAlbum.title }.folder
            val album = app.database.library().songsOfAlbum(folder).first().associateBy { it.title }
            songs.reversed().forEachIndexed { index, title ->
                dao.addFavorite(Favorite(album.getValue(title).key, addedAt = index + 1L))
            }
        }
        tapText(string(R.string.playlists))
        tapText(string(R.string.favorites))
        waitForText(songs.last())
    }

    private fun select(song: String, count: Int = 1) {
        eventually("“$song” is shown") {
            compose.onAllNodes(rowOf(song)).fetchSemanticsNodes().size == 1
        }
        compose.onNode(rowOf(song)).performTouchInput { longClick() }
        waitForText(selected(count))
    }

    private fun rowOf(song: String) =
        hasText(song) and hasText(shortAlbum.artist) and hasClickAction()

    private fun selected(count: Int) =
        app.resources.getQuantityString(R.plurals.selected, count, count)

    private fun stored() = runBlocking { dao.allFavorites() }

    private fun titles() = runBlocking { dao.favorites().first().map { it.title } }

    private fun queued(): List<String> = onMain {
        List(player.mediaItemCount) { "${player.getMediaItemAt(it).mediaMetadata.title}" }
    }
}
