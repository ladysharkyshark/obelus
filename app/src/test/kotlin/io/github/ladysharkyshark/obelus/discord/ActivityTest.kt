package io.github.ladysharkyshark.obelus.discord

import io.github.ladysharkyshark.obelus.library.Song
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

/** Discord ignores the whole song if one of its texts isn't as long as it wants. */
class ActivityTest {
    @Test
    fun keepsNamesInAnyScript() = assertEquals("†††", shownTitle("†††"))

    @Test
    fun fillsUpShortTitles() = assertEquals("7\u200B", shownTitle("7"))

    @Test
    fun shortensLongTitles() {
        assertEquals("a".repeat(128), shownTitle("a".repeat(200)))
        // Not in the middle of an emoji, which is two characters here.
        assertEquals("a".repeat(127), shownTitle("a".repeat(127) + "🎵"))
    }

    @Test
    fun leavesOutWhatIsUnknown() {
        val activity = activity(song("Title", artist = "", album = "", durationMs = 0), 5, null)
        assertFalse("state" in activity)
        assertEquals(emptySet<String>(), activity.getValue("assets").jsonObject.keys)
        assertEquals(setOf("start"), activity.getValue("timestamps").jsonObject.keys)
    }

    private fun shownTitle(title: String) =
        activity(song(title), 0, null).getValue("details").jsonPrimitive.content

    private fun song(
        title: String,
        artist: String = "Artist",
        album: String = "Album",
        durationMs: Long = 1000,
    ) =
        Song(
            path = "/song",
            albumFolder = "/",
            size = 1,
            modified = 1,
            format = "OPUS",
            key = "/song",
            title = title,
            artist = artist,
            album = album,
            albumArtist = artist,
            disc = 1,
            track = 1,
            durationMs = durationMs,
            artwork = null,
            hasLyrics = false,
            lyricsFile = null,
            recordingId = null,
            trackGain = null,
            trackPeak = null,
            albumGain = null,
            albumPeak = null,
            r128TrackGain = null,
            r128AlbumGain = null,
        )
}
