package io.github.ladysharkyshark.obelus

import io.github.ladysharkyshark.obelus.core.GainMode
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Test

/** Resetting settings, and taking them to another phone. */
class SettingsTransferTest {
    private val settings = Settings(MemoryDataStore())

    private fun changesTo(vararg saved: Pair<String, JsonPrimitive>) = runBlocking {
        settings.changesTo(mapOf(*saved)).map { it.setting.name to it.to }
    }

    private suspend fun Settings.values() = all.associate { it.name to it.first() }

    private suspend fun Settings.changeSomeOfEachKind() {
        pureBlack.set(true)
        silenceMinutes.set(30)
        gainPreamp.set(-4.5f)
        gainMode.set(GainMode.ALBUM)
        outsideButtons.set(listOf(OutsideButton.Repeat, OutsideButton.None, OutsideButton.None))
    }

    @Test
    fun anotherPhoneGetsTheSameSettings() = runBlocking {
        settings.changeSomeOfEachKind()
        val file = Json.encodeToString(settings.saved.first())

        val other = Settings(MemoryDataStore())
        // Has to go back to its default.
        other.springyMotion.set(false)
        other.apply(other.changesTo(Json.decodeFromString(file)))
        assertEquals(settings.values(), other.values())
        assertEquals(emptyList<Change<*>>(), other.changesTo(Json.decodeFromString(file)))
    }

    @Test
    fun leavesOutWhatBelongsToThisPhone() = runBlocking {
        settings.libraryFolder.set("/music")
        settings.level.set(Level.Expert)
        val onThePage = settings.all.filter { it.level != null }.map { it.name }
        assertEquals(onThePage - "library_folder" - "auto_backup_folder", settings.saved.first().keys.toList())
        assertEquals(emptyList<Any>(), changesTo("library_folder" to JsonPrimitive("/other")))
    }

    @Test
    fun skipsWhatMakesNoSense() {
        val changes =
            changesTo(
                "from_the_future" to JsonPrimitive(true),
                "pure_black" to JsonPrimitive("yes"),
                "springy_motion" to JsonNull,
                "silence_minutes" to JsonPrimitive(-1),
                "visualizer_delay" to JsonPrimitive(1.5),
                "gain_mode" to JsonPrimitive("LOUDER"),
                "outside_buttons" to JsonPrimitive("Shuffle"),
                "queue_position" to JsonPrimitive("Right"),
            )
        assertEquals(listOf("queue_position" to QueuePosition.Right), changes)
    }

    /** Because nobody wants to find out about these with headphones on. */
    @Test
    fun neverGetsDangerouslyLoud() {
        for (loud in listOf("12.5", "100", "NaN", "Infinity", "1e40")) {
            val saved = JsonPrimitive(loud)
            assertEquals(loud, emptyList<Any>(), changesTo("gain_preamp" to saved))
        }
        assertEquals(listOf("gain_preamp" to 12f), changesTo("gain_preamp" to JsonPrimitive(12)))
    }

    @Test
    fun resettingLeadsBackToTheDefaults() = runBlocking {
        settings.changeSomeOfEachKind()
        settings.libraryFolder.set("/music")
        settings.libraryOrder.set(LibraryOrder.Year)
        val changes = settings.changesToDefaults.first()
        assertEquals(5, changes.size)

        settings.apply(changes)
        assertEquals(emptyList<Change<*>>(), settings.changesToDefaults.first())
        assertEquals("/music", settings.libraryFolder.first())
        assertEquals(LibraryOrder.Year, settings.libraryOrder.first())
    }
}
