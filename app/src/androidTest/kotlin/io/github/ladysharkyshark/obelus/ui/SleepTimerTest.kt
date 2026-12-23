package io.github.ladysharkyshark.obelus.ui

import android.app.KeyguardManager
import android.os.PowerManager
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.media3.common.Player
import androidx.room3.executeSQL
import androidx.room3.useWriterConnection
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.ladysharkyshark.obelus.R
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** Uses the real lock screen. While it is showing, Compose stands still, so nothing here waits for it. */
@RunWith(AndroidJUnit4::class)
class SleepTimerTest : AppTest() {
    private val isLocked
        get() = app.getSystemService(KeyguardManager::class.java).isKeyguardLocked

    private val isAwake
        get() = app.getSystemService(PowerManager::class.java).isInteractive

    private lateinit var wasLockScreenOff: String

    /** The emulator comes without a lock screen. This one opens with a swipe. */
    @Before
    fun switchLockScreenOn() {
        wasLockScreenOff = shell("locksettings get-disabled").trim()
        shell("locksettings set-disabled false")
    }

    @Before
    fun forgetPlays() {
        runBlocking { app.database.useWriterConnection { it.executeSQL("DELETE FROM Play") } }
    }

    @After
    fun unlockAgain() {
        app.sleepTimer.value = null
        unlock()
        shell("locksettings set-disabled $wasLockScreenOff")
    }

    @Test
    fun buttonOffersTimes() {
        queue(shortAlbum.title)
        openPlayer()
        val button = compose.onNodeWithContentDescription(string(R.string.sleep_timer))
        button.assertIsOff()
        tap(R.string.sleep_timer)
        tapText(string(R.string.minutes, 30))
        eventuallyEquals("the time", 30.minutes) { app.sleepTimer.value }
        button.assertIsOn()

        tap(R.string.sleep_timer)
        tapText(string(R.string.off))
        eventuallyEquals("the time", null) { app.sleepTimer.value }
        button.assertIsOff()
    }

    @Test
    fun standsStillWhileThePhoneIsInUse() {
        playForever()
        app.sleepTimer.value = 1.seconds
        Thread.sleep(3_000)
        assertPlaying()
    }

    @Test
    fun stopsTheMusicAndMarksWhatNobodyHeard() {
        playForever()
        app.sleepTimer.value = 7.seconds
        lock()
        waitUntil("the music stops") { !isPlaying() }
        waitUntil("the timer is off") { app.sleepTimer.value == null }
        waitUntil("the songs are marked") { plays().any { it.asleep } }
        // They last four seconds, so the timer ran during at least one more.
        val plays = plays()
        assertEquals("the one that was playing", false, plays.first().asleep)
        assertTrue("$plays", plays.drop(1).all { it.asleep })
    }

    @Test
    fun aLitLockScreenIsNoUse() {
        playForever()
        app.sleepTimer.value = 6.seconds
        lock()
        val locked = TimeSource.Monotonic.markNow()
        Thread.sleep(3_000)
        shell("input keyevent KEYCODE_WAKEUP")
        waitUntil("the screen is on") { isAwake }
        assertTrue("the lock screen is showing", isLocked)
        waitUntil("the music stops") { !isPlaying() }
        val time = locked.elapsedNow()
        assertTrue("not started over, but stopped after $time", time < 8.seconds)
    }

    @Test
    fun unlockingStopsTheCountdown() {
        playForever()
        app.sleepTimer.value = 6.seconds
        lock()
        Thread.sleep(2_000)
        unlock()
        Thread.sleep(6_000)
        assertPlaying()
        assertTrue("nothing is marked", plays().none { it.asleep })
    }

    @Test
    fun unlockingForAMomentStartsOver() {
        playForever()
        app.sleepTimer.value = 6.seconds
        lock()
        Thread.sleep(3_000)
        unlock()
        lock()
        Thread.sleep(3_500)
        assertPlaying()
        waitUntil("the music stops") { !isPlaying() }
    }

    @Test
    fun withoutALockScreenTheScreenDecides() {
        shell("locksettings set-disabled true")
        playForever()
        app.sleepTimer.value = 6.seconds
        shell("input keyevent KEYCODE_SLEEP")
        waitUntil("the screen is off") { !isAwake }
        Thread.sleep(2_000)
        shell("input keyevent KEYCODE_WAKEUP")
        waitUntil("the screen is on") { isAwake }
        assertTrue("there is no lock screen", !isLocked)
        Thread.sleep(6_000)
        assertPlaying()

        shell("input keyevent KEYCODE_SLEEP")
        waitUntil("the music stops") { !isPlaying() }
    }

    @Test
    fun controllingTheMusicStartsOver() {
        playForever()
        app.sleepTimer.value = 6.seconds
        lock()
        Thread.sleep(3_500)
        shell("cmd media_session dispatch next")
        Thread.sleep(3_500)
        assertPlaying()
        waitUntil("the music stops") { !isPlaying() }
    }

    @Test
    fun waitsWhileTheMusicIsPaused() {
        playForever()
        app.sleepTimer.value = 6.seconds
        lock()
        shell("cmd media_session dispatch pause")
        waitUntil("it is paused") { !isPlaying() }
        Thread.sleep(7_000)
        assertNotNull("still on", app.sleepTimer.value)
        shell("cmd media_session dispatch play")
        waitUntil("it plays again") { isPlaying() }
        waitUntil("the timer is over") { app.sleepTimer.value == null }
        assertTrue("the music has stopped", !isPlaying())
    }

    private fun playForever() {
        queue(shortAlbum.title)
        onMain {
            player.repeatMode = Player.REPEAT_MODE_ALL
            player.play()
        }
        waitUntil("it plays") { onMain { player.isPlaying } }
    }

    private fun isPlaying() = onMain { player.playWhenReady }

    private fun assertPlaying() {
        assertTrue("the music plays", isPlaying())
        assertNotNull("the timer is on", app.sleepTimer.value)
    }

    private fun plays() = runBlocking { app.database.listening().allPlays() }

    private fun lock() {
        shell("input keyevent KEYCODE_SLEEP")
        waitUntil("the phone is locked") { !isAwake && isLocked }
    }

    private fun unlock() {
        shell("input keyevent KEYCODE_WAKEUP")
        shell("wm dismiss-keyguard")
        waitUntil("the phone is unlocked") { isAwake && !isLocked }
    }

    private fun waitUntil(what: String, condition: () -> Boolean) {
        val start = TimeSource.Monotonic.markNow()
        while (!condition()) {
            assertTrue(
                "waited in vain until $what (awake: $isAwake, locked: $isLocked)",
                start.elapsedNow() < 15.seconds,
            )
            Thread.sleep(50)
        }
    }
}
