package io.github.ladysharkyshark.obelus.ui

import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.ladysharkyshark.obelus.R
import io.github.ladysharkyshark.obelus.library.Song
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** Makes playlists, and changes them with a finger. */
@RunWith(AndroidJUnit4::class)
class PlaylistTest : MovableListTest() {
    private val dao = app.database.playlists()

    @Before
    @After
    fun deletePlaylists() = runBlocking {
        for (entry in dao.recentFirst().first()) dao.delete(entry.playlist.id)
    }

    @Test
    fun playlistIsMadeFromAnAlbumThenRenamedThenDeleted() {
        compose.onNode(hasScrollToIndexAction())
            .performScrollToNode(hasContentDescription(shortAlbum.title))
        compose.onNode(hasContentDescription(shortAlbum.title)).performClick()
        waitForText("Alpha")
        // The one of the album is above those of its songs.
        openMenu()
        tapText(string(R.string.add_to_playlist))
        tapText(string(R.string.new_playlist))
        enterName("First name")
        tapText(string(R.string.create))
        eventuallyEquals("the songs", shortAlbum.songs) { stored("First name") }

        tapText(string(R.string.playlists))
        tapText("First name")
        waitForText("Alpha")
        tap(R.string.playlist_menu)
        tapText(string(R.string.rename))
        // The old name is selected, so typing replaces it.
        enterName("Second name")
        tapText(string(R.string.rename))
        waitForText("Second name")
        eventuallyEquals("the songs", shortAlbum.songs) { stored("Second name") }

        tap(R.string.playlist_menu)
        tapText(string(R.string.delete))
        waitForText(string(R.string.delete_playlist_title, "Second name"))
        tapText(string(R.string.delete))
        waitForText(string(R.string.no_playlists))
        assertFalse(isShown("Second name"))
    }

    @Test
    fun emptyPlaylistIsFilledFromTheMenuOfASong() {
        tapText(string(R.string.playlists))
        tapText(string(R.string.new_playlist))
        enterName("Mine")
        tapText(string(R.string.create))
        waitForText(string(R.string.playlist_empty))
        createPlaylist("Source", "Alpha")
        // Android's own Back could still go to the keyboard.
        tap(R.string.back)
        // Without a time, which would be "under 1 min".
        val noSongs = app.resources.getQuantityString(R.plurals.songs, 0, 0)
        eventually("the empty playlist only shows its count") {
            compose.onAllNodes(hasText("Mine") and hasText(noSongs)).fetchSemanticsNodes().size == 1
        }
        tapText("Source")
        waitForRow("Alpha")
        repeat(2) {
            openMenuOf("Alpha")
            tapText(string(R.string.add_to_playlist))
            tapText("Mine")
            // The second time, it is already there.
            eventuallyEquals("the songs", listOf("Alpha")) { stored("Mine") }
            compose.waitForIdle()
        }

        runBlocking { app.settings.playlistRepeats.set(true) }
        openMenuOf("Alpha")
        tapText(string(R.string.add_to_playlist))
        tapText("Mine")
        eventuallyEquals("the songs", listOf("Alpha", "Alpha")) { stored("Mine") }
        runBlocking { app.settings.playlistRepeats.set(false) }
    }

    @Test
    fun songsStayWhereTheyAreDropped() {
        openPlaylist("Alpha", "Bravo", "Charlie", "Delta", "Echo")
        drag("Alpha", past = "Charlie")
        assertOrder("Bravo Charlie Alpha Delta Echo")
        drag("Echo", past = "Bravo")
        assertOrder("Echo Bravo Charlie Alpha Delta")
        drag("Echo", past = "Delta")
        assertOrder("Bravo Charlie Alpha Delta Echo")
        reopen()
        assertOrder("Bravo Charlie Alpha Delta Echo")
    }

    @Test
    fun selectionIsDraggedAndRemovedTogether() {
        openPlaylist("Alpha", "Bravo", "Charlie", "Delta", "Echo")
        select("Alpha", "Charlie")
        // Not just past Delta, which moves up by itself while Charlie stands for both.
        drag("Charlie", past = "Echo")
        assertOrder("Bravo Delta Echo Alpha Charlie")
        assertTrue("still selected", isShown(selected(2)))
        tapText(string(R.string.remove))
        assertOrder("Bravo Delta Echo")
        assertFalse("still selecting", isShown(selected(2)))
        reopen()
        assertOrder("Bravo Delta Echo")
    }

    @Test
    fun tappedSongPlaysThePlaylistFromThere() {
        openPlaylist("Charlie", "Alpha", "Bravo")
        compose.onNode(rowOf("Alpha")).performClick()
        eventuallyEquals("the queue", listOf("Charlie", "Alpha", "Bravo")) { queued() }
        eventually("it plays") { onMain { player.isPlaying && player.currentMediaItemIndex >= 1 } }
    }

    @Test
    fun missingSongIsSkippedAndCanBeRemoved() {
        openPlaylist("Alpha", "Bravo", missing = "Gone")
        waitForText(string(R.string.missing_song, "Nobody"))
        // Its row does nothing.
        compose.onNode(rowOf("Gone")).performClick()
        compose.onNode(rowOf("Bravo")).performClick()
        eventuallyEquals("the queue", listOf("Alpha", "Bravo")) { queued() }
        tap(R.string.remove_from_playlist)
        assertOrder("Alpha Bravo")
    }

    @Test
    fun playlistsStayWhereTheyAreDropped() {
        openPlaylists("Epsilon", "Omega", "Bravo", "Gamma", "Beta")
        drag("Epsilon", past = "Bravo")
        assertPlaylists("Omega Bravo Epsilon Gamma Beta")
        drag("Beta", past = "Omega")
        assertPlaylists("Beta Omega Bravo Epsilon Gamma")
        // Changing one doesn't move it.
        createPlaylist("New")
        runBlocking { dao.rename(dao.named("Gamma")!!, "Zeta", now = 9) }
        waitForRow("Zeta")
        tapText(string(R.string.library))
        tapText(string(R.string.playlists))
        assertPlaylists("New Beta Omega Bravo Epsilon Zeta")

        tapText(string(R.string.own_order))
        tapText(string(R.string.by_name))
        eventuallyEquals("those sorted by name can't be dragged", 0) {
            compose.onAllNodes(isHandle).fetchSemanticsNodes().size
        }
        tapText(string(R.string.by_name))
        tapText(string(R.string.own_order))
        assertPlaylists("New Beta Omega Bravo Epsilon Zeta")
    }

    @Test
    fun selectedPlaylistsAreDraggedAndDeletedTogether() {
        openPlaylists("Epsilon", "Omega", "Bravo", "Gamma", "Beta")
        select("Epsilon", "Bravo")
        drag("Bravo", past = "Beta")
        assertPlaylists("Omega Gamma Beta Epsilon Bravo")
        assertTrue("still selected", isShown(selected(2)))
        tapText(string(R.string.delete))
        waitForText(app.resources.getQuantityString(R.plurals.delete_playlists_title, 2, 2))
        compose
            .onNode(hasText(string(R.string.delete)) and hasAnyAncestor(isDialog()))
            .performClick()
        assertPlaylists("Omega Gamma Beta")
        assertFalse("still selecting", isShown(selected(2)))
    }

    @Test
    fun selectedPlaylistsAreQueuedInTheirOrder() {
        createPlaylist("Later", "Charlie", "Alpha")
        createPlaylist("Sooner", "Bravo")
        tapText(string(R.string.playlists))
        select("Later", "Sooner")
        tapText(string(R.string.queue))
        eventuallyEquals("the queue", listOf("Bravo", "Charlie", "Alpha")) { queued() }
    }

    @Test
    fun selectedSongsOfTheQueueBecomeAPlaylist() {
        queue(shortAlbum.title)
        openPlayer()
        openQueuePage()
        select("Delta", "Bravo")
        tapText(string(R.string.playlist))
        tapText(string(R.string.new_playlist))
        enterName("From the queue")
        tapText(string(R.string.create))
        // In the order of the queue.
        eventuallyEquals("the songs", listOf("Bravo", "Delta")) { stored("From the queue") }
        waitForQueuePage()
        assertFalse("still selecting", isShown(selected(2)))
    }

    private fun createPlaylist(name: String, vararg songs: String, missing: String? = null) =
        runBlocking {
            val folder = app.albums.value!!.single { it.title == shortAlbum.title }.folder
            val album = app.database.library().songsOfAlbum(folder).first().associateBy { it.title }
            val found: List<Song> = songs.map(album::getValue)
            val gone = missing?.let { found.first().copy(path = it, key = it, title = it, artist = "Nobody") }
            dao.create(name, found.take(1) + listOfNotNull(gone) + found.drop(1), now = 1)
        }

    private fun openPlaylist(vararg songs: String, missing: String? = null) {
        createPlaylist("Mine", *songs, missing = missing)
        tapText(string(R.string.playlists))
        tapText("Mine")
        waitForRow(songs.last())
    }

    private fun openPlaylists(vararg names: String) {
        for (name in names.reversed()) createPlaylist(name)
        tapText(string(R.string.playlists))
        waitForRow(names.last())
    }

    private fun assertPlaylists(names: String) {
        val expected = names.split(' ')
        compose.mainClock.advanceTimeBy(1_000)
        eventuallyEquals("the stored order", expected) {
            runBlocking { dao.allPlaylists().map { it.name } }
        }
        eventuallyEquals("the order on the screen", expected) { shownSongs(expected) }
    }

    private fun reopen() {
        pressBack()
        waitForText(string(R.string.your_playlists))
        tapText("Mine")
        waitForRow("Bravo")
    }

    private fun waitForRow(song: String) =
        eventually("“$song” is in the list") {
            compose.onAllNodes(rowOf(song)).fetchSemanticsNodes().isNotEmpty()
        }

    private fun openMenu() {
        compose.onAllNodes(hasContentDescription(string(R.string.more))).onFirst().performClick()
    }

    private fun openMenuOf(song: String) {
        waitForRow(song)
        openMenu()
    }

    private fun enterName(name: String) {
        eventually("the name can be typed") {
            compose.onAllNodes(hasSetTextAction()).fetchSemanticsNodes().size == 1
        }
        compose.onNode(hasSetTextAction()).performTextInput(name)
    }

    /** Checks what is stored and what is on the screen, once a drop is over. */
    private fun assertOrder(songs: String) {
        val expected = songs.split(' ')
        // Neither a drop that is undone nor one that is still on its way should pass.
        compose.mainClock.advanceTimeBy(1_000)
        eventuallyEquals("the stored playlist", expected) { stored("Mine") }
        eventuallyEquals("the playlist on the screen", expected) { shownSongs(shortAlbum.songs) }
    }

    private fun stored(name: String): List<String> = runBlocking {
        val playlist = dao.recentFirst().first().find { it.playlist.name == name }?.playlist
        playlist?.let { dao.entries(it.id).first().map { entry -> entry.place.lastTitle } }.orEmpty()
    }

    private fun queued(): List<String> = onMain {
        List(player.mediaItemCount) { "${player.getMediaItemAt(it).mediaMetadata.title}" }
    }
}
