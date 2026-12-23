package io.github.ladysharkyshark.obelus.ui

import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTouchInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.ladysharkyshark.obelus.Level
import io.github.ladysharkyshark.obelus.R
import io.github.ladysharkyshark.obelus.library.SongGenre
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** The test library has no tags, so these give it genres. */
@RunWith(AndroidJUnit4::class)
class GenresTest : AppTest() {
    private val dao = app.database.genres()

    @Before
    fun addGenres() = onMain {
        for ((title, names) in
            listOf(
                shortAlbum.title to listOf("Shoegaze", "Rock"),
                longAlbum.title to listOf("Shoegaze"),
                "Album 10" to listOf("IDM"),
                "Album 11" to listOf("Misc"),
            )) {
            val folder = app.albums.value!!.single { it.title == title }.folder
            val songs = app.database.library().songsOfAlbum(folder).first()
            app.database
                .library()
                .insertGenres(
                    songs.flatMap { song -> names.map { SongGenre(song.path, it.lowercase(), it) } }
                )
        }
    }

    @After
    fun removeGenres() = runBlocking {
        // Deleting the albums makes the next scan read them again.
        app.database.library().deleteAlbums(app.albums.value!!.map { it.folder })
        dao.choices().first().forEach { dao.forgetChoice(it.genreKey) }
    }

    @Test
    fun relatedGenresAreGrouped() {
        tapText(string(R.string.genres))
        waitForText("Rock")
        waitForText("Electronic")
        waitForText("Shoegaze 2")

        tapText("Rock")
        waitForText("Rock 1")
        waitForDescriptionOrText(shortAlbum.title)
        waitForDescriptionOrText(longAlbum.title)
        tapText(string(R.string.play))
        eventuallyEquals("songs of all genres of the family", 49) {
            onMain { player.mediaItemCount }
        }

        tapText("Rock 1")
        waitForDescriptionOrText(shortAlbum.title)
        eventually("only albums of the genre itself") {
            compose.onAllNodes(album(longAlbum.title)).fetchSemanticsNodes().isEmpty()
        }
    }

    @Test
    fun genresLeadToTheirPagesWhereverTheyAreListed() {
        val library = compose.onNode(hasScrollToIndexAction())
        library.performScrollToNode(album(shortAlbum.title))
        tapText(shortAlbum.artist)
        tapText("Rock")
        waitForGenrePage("Rock", other = "Shoegaze")

        compose.onNode(album(shortAlbum.title)).performClick()
        tapText("Shoegaze")
        waitForGenrePage("Shoegaze", other = "Rock")

        compose.onNode(album(shortAlbum.title)).performClick()
        waitForText("Bravo")
        compose.onNode(hasText("Bravo")).performTouchInput { longClick() }
        tapText(string(R.string.view_metadata))
        tapText("Shoegaze")
        waitForGenrePage("Shoegaze", other = "Rock")
    }

    /** The pages that lead there list the [other] genre as well. */
    private fun waitForGenrePage(name: String, other: String) =
        eventually("the page of $name is open") { isShown(name) && !isShown(other) }

    @Test
    fun genresWithoutFamilyCanBeSortedOut() {
        tapText(string(R.string.genres))
        waitForText(app.resources.getQuantityString(R.plurals.unsorted_genres, 1, 1))
        tapText(string(R.string.sort_genres))
        tapText(string(R.string.choose_genre_family))
        tapText("Metal")
        waitForText(string(R.string.all_genres_sorted))
        assertEquals("metal", runBlocking { dao.choices().first().single().familyKey })

        // Android's own Back could still go to the sheet, which is just closing.
        tap(R.string.back)
        waitForText("Misc 1")
    }

    @Test
    fun genresCanBeMovedAndMovedBack() {
        tapText(string(R.string.genres))
        tapText("Shoegaze 2")
        tap(R.string.more)
        tapText(string(R.string.choose_genre_family))
        tapText("Pop")
        eventuallyEquals("the family", listOf("pop")) {
            runBlocking { dao.choices().first().map { it.familyKey } }
        }

        eventually("the sheet is closed") { !isShown("Metal") }
        tap(R.string.more)
        tapText(string(R.string.choose_genre_family))
        tapText(string(R.string.usual_genre_family, "Rock"))
        eventually("nothing is chosen") { runBlocking { dao.choices().first().isEmpty() } }
    }

    @Test
    fun groupingCanBeTurnedOff() {
        tapText(string(R.string.genres))
        waitForText("Electronic")
        runBlocking { app.settings.genreFamilies.set(false) }
        waitForText("IDM")
        waitForText("Misc")
        eventually("no families") { !isShown("Electronic") }
    }

    @Test
    fun theMasterSwitchGoesBeforeTheOthers() {
        assertEquals(false, runBlocking { app.settings.findGenresOnline.first() })
        runBlocking { app.settings.level.set(Level.Advanced) }
        tap(R.string.settings)
        waitForText(string(R.string.use_internet))
        assertEquals("hidden while offline", false, isShown(string(R.string.musicbrainz_genres)))
        compose.onNode(hasText(string(R.string.use_internet))).performScrollTo().performClick()
        waitForText(string(R.string.musicbrainz_genres))
        eventually("genres are looked up") {
            runBlocking { app.settings.findGenresOnline.first() }
        }
        compose
            .onNode(hasText(string(R.string.musicbrainz_genres)))
            .performScrollTo()
            .performClick()
        eventually("no more") { !runBlocking { app.settings.findGenresOnline.first() } }
    }

    private fun waitForDescriptionOrText(title: String) =
        eventually("“$title” is shown") {
            compose.onAllNodes(album(title)).fetchSemanticsNodes().isNotEmpty()
        }
}
