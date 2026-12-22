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
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class MetadataTest : AppTest() {
    /** The only tag of the generated songs is the encoder. Everything else is from the path. */
    @Test
    fun songMenuLeadsToWhatIsInTheFileAndWhatObelusMakesOfIt() {
        compose.onNode(hasScrollToIndexAction()).performScrollToNode(album(shortAlbum.title))
        compose.onNode(album(shortAlbum.title)).performClick()
        waitForText("Bravo")
        compose.onNode(hasText("Bravo")).performTouchInput { longClick() }
        tapText(string(R.string.view_metadata))

        waitForText(string(R.string.metadata_in_obelus))
        for (text in
            listOf(
                "Bravo",
                shortAlbum.artist,
                string(R.string.metadata_known_by_name),
                "No title in the tags",
                string(R.string.metadata_in_file, "Vorbis comments"),
                "Lavc libopus",
            )) {
            compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasText(text))
        }

        pressBack()
        eventually("the album is open again") {
            isOnScreen(hasContentDescription(string(R.string.more))) && isShown("Charlie")
        }
    }
}
