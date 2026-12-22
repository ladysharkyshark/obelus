package io.github.ladysharkyshark.obelus.ui

import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.ladysharkyshark.obelus.R
import io.github.ladysharkyshark.obelus.library.ImportedPlays
import io.github.ladysharkyshark.obelus.library.ImportedSong
import io.github.ladysharkyshark.obelus.library.ImportedSongWithPlays
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** Looks back at last month, which was played in another app, so that no test history is needed. */
@RunWith(AndroidJUnit4::class)
class WrappedTest : AppTest() {
    private val month = LocalDate.now().withDayOfMonth(1).minusMonths(1)
    private val monthFormat = DateTimeFormatter.ofPattern("LLLL yyyy")
    private val monthName = month.format(monthFormat)

    @Before
    fun fillHistory() = runBlocking {
        val folder = app.albums.value!!.single { it.title == shortAlbum.title }.folder
        val songs = app.database.library().songsOfAlbum(folder).first()
        fun imported(key: String, title: String, artist: String, plays: Int) =
            ImportedSongWithPlays(
                ImportedSong(
                    songKey = key,
                    title = title,
                    artist = artist,
                    album = "Lost Album",
                    albumArtist = artist,
                    durationMs = 60_000,
                    lastPlayedAt = 0,
                ),
                listOf(ImportedPlays(0, month.year, month.monthValue, plays)),
            )
        app.database
            .imports()
            .replace(
                listOf(
                    imported(songs[1].key, "Bravo", shortAlbum.artist, plays = 90),
                    imported("gone", "Lost Song", "Lost Artist", plays = 30),
                )
            )
    }

    @After fun clearHistory() = runBlocking { app.database.imports().clear() }

    private fun openMonth() {
        tapText(string(R.string.stats))
        waitForText(monthName)
        compose.onNode(hasText(monthName)).performScrollTo().performClick()
        waitForText(string(R.string.wrapped_time))
    }

    private fun swipeTo(title: Int) {
        // Across the whole screen would be more than one card.
        compose.onRoot().performTouchInput { swipeLeft(startX = right * 0.8f, endX = right * 0.3f) }
        eventually("the card “${string(title)}”") { isOnScreen(hasText(string(title))) }
        compose.waitForIdle()
    }

    @Test
    fun cardsTellAboutTheMonth() {
        openMonth()
        waitForText(string(R.string.hours_minutes, 2, 0))
        waitForText(app.resources.getQuantityString(R.plurals.plays, 120, 120))
        swipeTo(R.string.wrapped_artist)
        waitForText("Lost Artist")
        swipeTo(R.string.wrapped_album)
        waitForText("Lost Album")
        swipeTo(R.string.wrapped_songs)
        compose.onNode(hasText("Bravo")).performScrollTo().performClick()
        eventuallyEquals("what plays", "Bravo") {
            onMain { "${player.currentMediaItem?.mediaMetadata?.title}" }
        }
    }

    @Test
    fun backFromAnArtistLeadsToTheSameCard() {
        openMonth()
        swipeTo(R.string.wrapped_artist)
        compose.onAllNodes(hasText(shortAlbum.artist)).onFirst().performClick()
        waitForText(string(R.string.albums))
        pressBack()
        eventually("the card with the artist") {
            isOnScreen(hasText(string(R.string.wrapped_artist)))
        }
    }

    @Test
    fun allMonthsAndYearsAreListed() {
        runBlocking {
            val dao = app.database.imports()
            dao.replace(dao.all().map { it.copy(plays = it.plays + ImportedPlays(0, 2001, 3, 1)) })
        }
        tapText(string(R.string.stats))
        waitForText(string(R.string.wrapped_all))
        compose.onNode(hasText(string(R.string.wrapped_all))).performScrollTo().performClick()
        tapText(LocalDate.of(2001, 3, 1).format(monthFormat))
        waitForText(string(R.string.wrapped_time))
    }
}
