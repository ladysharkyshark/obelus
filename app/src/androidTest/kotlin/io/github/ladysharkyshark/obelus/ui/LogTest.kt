package io.github.ladysharkyshark.obelus.ui

import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.ladysharkyshark.obelus.Log
import io.github.ladysharkyshark.obelus.R
import java.io.IOException
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class LogTest : AppTest() {
    @Test
    fun settingsLeadToTheLog() {
        Log.clear()
        Log.w("LogTest", "It broke", IOException("because"))
        tap(R.string.settings)
        waitForText(string(R.string.log))
        compose.onNode(hasText(string(R.string.log))).performScrollTo().performClick()
        eventually("the entry has its error") {
            isShown("W LogTest: It broke\n  java.io.IOException: because", substring = true)
        }
        Log.i("LogTest", "Later")
        eventually("new entries appear") { isShown("I LogTest: Later", substring = true) }
        tapText(string(R.string.log_clear))
        eventually("the log is empty") { !isShown("LogTest", substring = true) }
        assertFalse(Log.entries().any { "LogTest" in it })
    }

    @Test
    fun theOldestEntriesMakeRoom() {
        Log.clear()
        val long = "x".repeat(300_000)
        Log.i("LogTest", "First $long")
        Log.i("LogTest", "Second $long")
        assertTrue("both files count", Log.entries().any { "First" in it })
        Log.i("LogTest", "Third")
        assertFalse(Log.entries().any { "First" in it })
        assertTrue(Log.entries().any { "Second" in it })
        Log.clear()
    }
}
