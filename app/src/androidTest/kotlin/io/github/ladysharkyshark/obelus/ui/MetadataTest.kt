package io.github.ladysharkyshark.obelus.ui

import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTouchInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.ladysharkyshark.obelus.R
import java.io.File
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class MetadataTest : AppTest() {
    /** The only tag of the generated songs is the encoder. Everything else is from the path. */
    @Test
    fun songMenuLeadsToWhatIsInTheFileAndWhatObelusMakesOfIt() {
        openMetadata(shortAlbum.title, "Bravo")
        for (text in
            listOf(
                "Bravo",
                shortAlbum.artist,
                string(R.string.metadata_known_by_name),
                string(R.string.metadata_disc_track, 1, 2),
                "No title in the tags",
                string(R.string.metadata_in_file, "Vorbis comments"),
                "Lavc libopus",
            )) {
            scrollTo(text)
        }

        pressBack()
        eventually("the album is open again") {
            isOnScreen(hasContentDescription(string(R.string.more))) && isShown("Charlie")
        }
    }

    @Test
    fun longAndInvisibleTextIsPointedOut() {
        val folder = File(testLibrary, "Artist 49/(2001) Album 49")
        val song = File(folder, "01 - Song 49.opus")
        val before = song.readBytes()
        val lyrics = (1..30).joinToString("\n") { "Line $it" }
        val sound = instrumentation.context.assets.open("chord.mp3").use { it.readBytes() }
        try {
            song.writeBytes(id3("TPE1" to "A Band\u00a0", "TCOM" to lyrics) + sound)
            app.scanner.start(testLibrary.path)
            eventually("the song is read again") {
                onMain { app.database.library().findSong(song.path)?.artist == "A Band" }
            }
            openMetadata("Album 49", "Song 49")
            scrollTo(string(R.string.metadata_invisible, "U+00A0"))
            scrollTo(string(R.string.show_all))
            compose.onNode(hasText(string(R.string.show_all))).performClick()
            eventually("all of it is shown") { !isShown(string(R.string.show_all)) }
        } finally {
            song.writeBytes(before)
        }
    }

    private fun openMetadata(albumTitle: String, song: String) {
        compose.onNode(hasScrollToIndexAction()).performScrollToNode(album(albumTitle))
        compose.onNode(album(albumTitle)).performClick()
        waitForText(song)
        compose.onNode(hasText(song)).performTouchInput { longClick() }
        tapText(string(R.string.view_metadata))
        waitForText(string(R.string.metadata_in_obelus))
    }

    private fun scrollTo(text: String) {
        compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasText(text))
    }

    /** An ID3v2.4 tag with these text frames in UTF-8. */
    private fun id3(vararg frames: Pair<String, String>): ByteArray {
        // Seven bits in each byte.
        fun size(size: Int) = ByteArray(4) { (size shr (7 * (3 - it)) and 0x7f).toByte() }
        val body =
            frames.fold(ByteArray(0)) { all, (id, text) ->
                val content = byteArrayOf(3) + text.toByteArray()
                all + id.toByteArray() + size(content.size) + ByteArray(2) + content
            }
        return "ID3".toByteArray() + byteArrayOf(4, 0, 0) + size(body.size) + body
    }
}
