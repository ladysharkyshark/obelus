package io.github.ladysharkyshark.obelus

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import java.io.File
import kotlinx.coroutines.flow.flowOf
import org.junit.Assert.assertEquals
import org.junit.Test

class SettingsDocumentTest {
    private val nothingStored =
        object : DataStore<Preferences> {
            override val data = flowOf(emptyPreferences())

            override suspend fun updateData(transform: suspend (Preferences) -> Preferences) =
                throw UnsupportedOperationException()
        }

    /** The names and defaults in docs/settings.md have to be the ones in the code. */
    @Test
    fun documentsEverySetting() {
        val row = Regex("""\| `(\w+)` \| (?:`(.*?)`|not set) \| .+ \|""")
        val documented =
            File("../docs/settings.md")
                .readLines()
                .mapNotNull(row::matchEntire)
                .associate { it.groupValues[1] to it.groupValues[2] }
        val actual =
            Settings(nothingStored).all.associate { it.name to (it.storedDefault ?: "").toString() }
        assertEquals(actual.toSortedMap(), documented.toSortedMap())
    }
}
