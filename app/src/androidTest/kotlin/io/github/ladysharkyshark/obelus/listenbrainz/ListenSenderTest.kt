package io.github.ladysharkyshark.obelus.listenbrainz

import androidx.room3.Room
import androidx.sqlite.driver.AndroidSQLiteDriver
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.ladysharkyshark.obelus.Log
import io.github.ladysharkyshark.obelus.library.Album
import io.github.ladysharkyshark.obelus.library.Favorite
import io.github.ladysharkyshark.obelus.library.LibraryDatabase
import io.github.ladysharkyshark.obelus.library.Play
import io.github.ladysharkyshark.obelus.library.ScannedAlbum
import io.github.ladysharkyshark.obelus.library.Song
import java.io.File
import java.io.IOException
import java.util.UUID
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** Sends to a server on the phone itself, never the real one. */
@RunWith(AndroidJUnit4::class)
class ListenSenderTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val database =
        Room.inMemoryDatabaseBuilder<LibraryDatabase>(context)
            .setDriver(AndroidSQLiteDriver())
            .build()
    private val isAllowed = MutableStateFlow(true)
    private val sendLoves = MutableStateFlow(true)
    private val withAsleep = MutableStateFlow<Boolean?>(false)
    private val file = File(context.cacheDir, "listenbrainz-${UUID.randomUUID()}.json")
    private val server = FakeListenBrainz(accounts = mapOf("token" to "aya", "new" to "aya"))
    private val sender =
        ListenSender(
            database,
            ListenBrainz("1.2").also { it.server = server.url },
            isAllowed,
            sendLoves,
            withAsleep,
            file,
        )

    @Before
    fun connect() = runBlocking {
        assertEquals(ConnectResult.Connected, sender.connect("token"))
        server.requests.clear()
    }

    @After
    fun close() {
        server.close()
        database.close()
        file.delete()
    }

    @Test
    fun sendsEverythingHeardLongEnoughOnce() = runBlocking {
        store(song("key", recordingId = id(1)))
        play("†††", listenedMs = 100_000, songKey = "key")
        play("Skipped", listenedMs = 99_999)
        play("Long", listenedMs = 240_000, durationMs = 3_600_000)
        play("Of unknown length", listenedMs = 5_000, durationMs = 0)
        play("By nobody", artist = "")
        sender.send()
        assertEquals(listOf("†††", "Long"), server.submitted)

        val request = server.requests.single()
        assertEquals("POST /1/submit-listens HTTP/1.1", request.line)
        assertEquals("Token token", request.authorization)
        assertEquals("import", request.json.getString("listen_type"))
        val first = request.json.getJSONArray("payload").getJSONObject(0)
        assertEquals("in seconds", 1_800_000_000, first.getLong("listened_at"))
        val ids = first.getJSONObject("track_metadata").getJSONObject("additional_info")
        assertEquals(id(1), ids.getString("recording_mbid"))
        assertFalse("not an ID", ids.has("track_mbid"))

        sender.send()
        assertEquals("nothing twice", 1, server.requests.size)
        play("New")
        sender.send()
        assertEquals("single", server.requests.last().json.getString("listen_type"))
        assertEquals(listOf("†††", "Long", "New"), server.submitted)
    }

    @Test
    fun aSongIsSentOnceItWasHeardForLongEnough() = runBlocking {
        val id = play("Playing", listenedMs = 50_000)
        sender.send()
        assertEquals(emptyList<String>(), server.submitted)
        database.listening().updatePlay(id, 100_000)
        assertEquals(1, sender.waiting.first())
        sender.send()
        assertEquals(listOf("Playing"), server.submitted)
        assertEquals(0, sender.waiting.first())
    }

    @Test
    fun keepsWhatCouldNotBeSent() = runBlocking {
        repeat(ListenBrainz.MAX_LISTENS + 1) { play("$it") }
        server.onRequest = { if (server.requests.size == 2) server.status = 503 }
        assertThrows(IOException::class.java) { runBlocking { sender.send() } }
        assertEquals(ListenBrainz.MAX_LISTENS, server.submitted.size)
        assertEquals(1, sender.waiting.first())

        server.onRequest = {}
        server.status = 200
        sender.send()
        assertEquals(List(ListenBrainz.MAX_LISTENS + 1) { "$it" }, server.submitted)
    }

    @Test
    fun oneWrongPlayDoesNotHoldUpTheOthers() = runBlocking {
        for (title in listOf("A", "B", "Wrong", "C", "D")) play(title)
        server.wrongTitle = "Wrong"
        sender.send()
        assertEquals(listOf("A", "B", "C", "D"), server.submitted)
        assertEquals(0, sender.waiting.first())
        val account = sender.account.first()!!
        assertEquals("only what was accepted counts", 4, account.sent)
        assertEquals(1, account.leftOut)
        assertTrue("the log says which", Log.entries().any { "Leaving out" in it && "Wrong" in it })
    }

    @Test
    fun forgetsNothingIfEverythingIsRefused() = runBlocking {
        play("A")
        play("B")
        server.status = 400
        assertThrows(RefusedException::class.java) { runBlocking { sender.send() } }
        assertEquals(2, sender.waiting.first())
    }

    @Test
    fun sendingNowTellsHowItWent() = runBlocking {
        play("Skipped", listenedMs = 1_000)
        sender.sendNow()
        assertEquals(Progress.Done(sent = 0, there = 0), sender.progress.value)
        assertNull(sender.account.first()!!.sentAt)

        play("A")
        play("B")
        sender.sendNow()
        assertEquals(Progress.Done(sent = 2, there = 2), sender.progress.value)
        assertEquals(2, sender.account.first()!!.sent)

        play("C")
        server.status = 503
        sender.sendNow()
        assertTrue(sender.progress.value is Progress.Failed)
        assertEquals(1, sender.waiting.first())

        isAllowed.value = false
        val asked = server.requests.size
        sender.sendNow()
        assertNull(sender.progress.value)
        assertEquals("stays offline", asked, server.requests.size)
    }

    @Test
    fun everythingCanBeSentAgain() = runBlocking {
        play("A")
        sender.send()
        sender.startOver()
        assertEquals(1, sender.waiting.first())
        sender.send()
        assertEquals(listOf("A", "A"), server.submitted)
        assertEquals(1, sender.account.first()!!.sent)
    }

    @Test
    fun theTokenStaysOutOfTheLog() = runBlocking {
        val token = "secret-${UUID.randomUUID()}"
        server.status = 403
        server.refusal = "$token isn't allowed"
        assertEquals(ConnectResult.Unreachable, sender.connect(token))
        assertTrue(Log.entries().any { "(token) isn't allowed" in it })
        assertFalse(Log.entries().any { token in it })
    }

    @Test
    fun waitsForTheSleepTimer() = runBlocking {
        play("Awake")
        play("Asleep")
        withAsleep.value = null
        sender.send()
        assertEquals(0, server.requests.size)

        val plays = database.listening().allPlays()
        database.listening().markAsleep(plays[1].startedAt, plays[1].startedAt)
        withAsleep.value = false
        sender.send()
        assertEquals(listOf("Awake"), server.submitted)
    }

    @Test
    fun staysOfflineUnlessAllowed() = runBlocking {
        play("A")
        isAllowed.value = false
        sender.send()
        assertEquals(ConnectResult.Unreachable, sender.connect("new"))
        assertEquals(0, server.requests.size)

        // Also when that changes while it is sending.
        isAllowed.value = true
        repeat(ListenBrainz.MAX_LISTENS) { play("$it") }
        server.onRequest = {
            isAllowed.value = false
            // So that it is still waiting for the answer when it is told to stop.
            Thread.sleep(500)
        }
        sender.send()
        assertEquals(1, server.requests.size)
    }

    @Test
    fun aNewTokenOfTheSameAccountContinues() = runBlocking {
        play("A")
        sender.send()
        play("B")
        server.status = 401
        sender.send()
        assertTrue(sender.account.first()!!.isRefused)
        val asked = server.requests.size
        sender.send()
        assertEquals("not again with that token", asked, server.requests.size)

        server.status = 200
        assertEquals(ConnectResult.WrongToken, sender.connect("wrong"))
        assertEquals(ConnectResult.WrongToken, sender.connect("not\na token"))
        assertEquals(ConnectResult.Connected, sender.connect("new"))
        sender.send()
        assertEquals(listOf("A", "B"), server.submitted)

        sender.disconnect()
        assertNull(sender.account.first())
        assertFalse("the token is gone", "new" in file.readText())
        play("C")
        sender.send()
        assertEquals("nothing without an account", listOf("A", "B"), server.submitted)
    }

    @Test
    fun favoritesAreLovedUntilTheyAreRemoved() = runBlocking {
        val listening = database.listening()
        store(song("a", id(1)), song("b", id(2)), song("c", null), song("d", "not an ID"))
        for (key in listOf("a", "b", "c", "d")) listening.addFavorite(Favorite(key, 1))
        sendLoves.value = false
        sender.send()
        assertEquals(0, server.requests.size)

        sendLoves.value = true
        sender.send()
        sender.send()
        assertEquals(listOf(id(1) to 1, id(2) to 1), server.feedback)

        listening.removeFavorite("a")
        // Its file is gone, but it is still a favorite.
        database.library().deleteAlbums(listOf("/"))
        sender.send()
        assertEquals(id(1) to 0, server.feedback.last())
        assertEquals(3, server.feedback.size)
    }

    private fun id(number: Int) = "00000000-0000-4000-8000-%012d".format(number)

    private var plays = 0L

    private suspend fun play(
        title: String,
        listenedMs: Long = 200_000,
        durationMs: Long = 200_000,
        artist: String = "Artist",
        songKey: String = "/$title",
    ) =
        database
            .listening()
            .startPlay(
                Play(
                    songKey = songKey,
                    startedAt = 1_800_000_000_999 + 300_000 * plays++,
                    listenedMs = listenedMs,
                    durationMs = durationMs,
                    title = title,
                    artist = artist,
                    album = "Album",
                    albumArtist = artist,
                )
            )

    private suspend fun store(vararg songs: Song) {
        val album =
            Album(
                folder = "/",
                fingerprint = 0,
                title = "Album",
                artist = "Artist",
                artistKey = "artist",
                artistSort = "Artist",
                date = "",
                artwork = null,
                songCount = songs.size,
                durationMs = 0,
                addedAt = 0,
                releaseId = null,
                releaseGroupId = null,
            )
        val none = emptyList<Nothing>()
        database.library().store(listOf(ScannedAlbum(album, songs.asList(), none, none, none, none)))
    }

    private fun song(key: String, recordingId: String?) =
        Song(
            path = "/$key",
            albumFolder = "/",
            size = 1,
            modified = 1,
            format = "OPUS",
            key = key,
            title = key,
            artist = "Artist",
            album = "Album",
            albumArtist = "Artist",
            disc = 1,
            track = 1,
            durationMs = 200_000,
            artwork = null,
            hasLyrics = false,
            lyricsFile = null,
            recordingId = recordingId,
            trackGain = null,
            trackPeak = null,
            albumGain = null,
            albumPeak = null,
            r128TrackGain = null,
            r128AlbumGain = null,
        )
}
