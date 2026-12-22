package io.github.ladysharkyshark.obelus.ui

import android.content.Intent
import androidx.datastore.preferences.core.edit
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.ladysharkyshark.obelus.MainActivity
import io.github.ladysharkyshark.obelus.dataStore
import io.github.ladysharkyshark.obelus.gain.Measure
import io.github.ladysharkyshark.obelus.obelus
import kotlinx.coroutines.runBlocking
import org.junit.Test
import org.junit.runner.RunWith

/** TEMPORARY: leaves the app with a library, for checks from outside. */
@RunWith(AndroidJUnit4::class)
class ClosedCheckTest {
    @Test
    fun prepare() {
        val i = InstrumentationRegistry.getInstrumentation()
        val app = i.targetContext.obelus
        i.uiAutomation.executeShellCommand("appops set ${app.packageName} MANAGE_EXTERNAL_STORAGE allow").close()
        runBlocking {
            app.dataStore.edit { it.clear() }
            app.settings.gainMeasure.set(Measure.NOTHING_NEW)
            app.settings.libraryFolder.set(testLibrary.path)
        }
        ActivityScenario.launch<MainActivity>(Intent(app, MainActivity::class.java))
        Thread.sleep(15_000)
        check(app.albums.value?.size == testAlbums.size)
    }
}
