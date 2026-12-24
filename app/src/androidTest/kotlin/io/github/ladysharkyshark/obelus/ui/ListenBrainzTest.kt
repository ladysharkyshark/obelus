package io.github.ladysharkyshark.obelus.ui

import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.room3.executeSQL
import androidx.room3.useWriterConnection
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.ladysharkyshark.obelus.Log
import io.github.ladysharkyshark.obelus.R
import io.github.ladysharkyshark.obelus.library.Play
import io.github.ladysharkyshark.obelus.listenbrainz.FakeListenBrainz
import java.io.ByteArrayOutputStream
import java.util.zip.GZIPInputStream
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** From the switch in the settings to the server, which is one on the phone itself. */
@RunWith(AndroidJUnit4::class)
class ListenBrainzTest : AppTest() {
    private val server = FakeListenBrainz(accounts = mapOf("secret-token" to "somebody"))

    @Before
    fun startOver() {
        runBlocking { app.listenSender.disconnect() }
        forgetPlays()
        app.listenBrainz.server = server.url
    }

    @After
    fun disconnect() {
        runBlocking { app.listenSender.disconnect() }
        forgetPlays()
        server.close()
    }

    /** Other tests count them as well. */
    private fun forgetPlays() = runBlocking {
        app.database.useWriterConnection { it.executeSQL("DELETE FROM Play") }
    }

    @Test
    fun sendsPlaysOnceItIsSwitchedOnAndConnected() {
        play("Before connecting")
        runBlocking {
            assertFalse("off by default", app.settings.listenBrainzListens.first())
            // Only this is about ListenBrainz.
            app.settings.popularSongs.set(false)
            app.settings.musicBrainzGenres.set(false)
            app.settings.internet.set(true)
        }
        tap(R.string.settings)
        waitForText(string(R.string.listenbrainz_listens))
        assertFalse(isShown(string(R.string.listenbrainz_account)))
        scrollAndTap(string(R.string.listenbrainz_listens))
        waitForText(string(R.string.listenbrainz_account))
        scrollAndTap(string(R.string.listenbrainz_account))

        enterToken("wrong")
        waitForText(string(R.string.listenbrainz_wrong_token))
        assertEquals(emptyList<String>(), server.submitted)
        enterToken("secret-token")
        eventually("the earlier play is sent") { "Before connecting" in server.submitted }
        // Followed by when that was.
        val sent = string(R.string.listenbrainz_account_sent, "somebody", 1, "")
        eventually("it says what was sent") { isShown(sent.dropLast(1), substring = true) }

        scrollAndTap(string(R.string.listenbrainz_send_now))
        waitForText(string(R.string.listenbrainz_send_done, 0, 1))

        play("After connecting")
        eventually("a new play is sent by itself") { "After connecting" in server.submitted }

        val backup = ByteArrayOutputStream()
        runBlocking { app.backups.write(backup) }
        val text = GZIPInputStream(backup.toByteArray().inputStream()).reader().readText()
        assertFalse("the token stays out of backups", "secret-token" in text)
        assertFalse("and the log", Log.entries().any { "secret-token" in it })
    }

    private fun scrollAndTap(text: String) {
        compose.onNode(hasText(text)).performScrollTo().performClick()
    }

    private fun enterToken(token: String) {
        eventually("the dialog is open") {
            compose.onAllNodes(hasSetTextAction()).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNode(hasSetTextAction()).performTextReplacement(token)
        tapInDialog(string(R.string.listenbrainz_connect))
    }

    private fun play(title: String) = runBlocking {
        app.database
            .listening()
            .startPlay(
                Play(
                    songKey = "/$title",
                    startedAt = System.currentTimeMillis(),
                    listenedMs = 4_000,
                    durationMs = 4_000,
                    title = title,
                    artist = "Artist",
                    album = "Album",
                    albumArtist = "Artist",
                )
            )
    }
}
