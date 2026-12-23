package io.github.ladysharkyshark.obelus.ui

import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.ladysharkyshark.obelus.R
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

/** The licenses of others are in the app. */
@RunWith(AndroidJUnit4::class)
class LicensesTest : AppTest() {
    @Test
    fun settingsLeadToTheLicenses() {
        tap(R.string.settings)
        waitForText(string(R.string.licenses))
        compose.onNode(hasText(string(R.string.licenses))).performScrollTo().performClick()
        // One found by Gradle, and one from Rust.
        for (library in listOf("Java Native Access", "symphonia")) {
            eventually("the list has $library") {
                // It is there before the libraries are read.
                val list = compose.onAllNodes(hasScrollToNodeAction()).fetchSemanticsNodes()
                list.size == 1 && list.single().children.isNotEmpty()
            }
            compose.onNode(hasScrollToNodeAction()).performScrollToNode(hasText(library))
        }
    }

    @Test
    fun everyLibraryComesWithItsLicense() {
        val libraries = loadLibraries(app.resources).libraries
        assertEquals(emptyList<String>(), libraries.filter { it.licenses.isEmpty() }.map { it.name })
    }
}
