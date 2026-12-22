package io.github.ladysharkyshark.obelus

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Test

class SettingsDocumentTest {
    /** The names, levels and defaults in docs/settings.md have to be the ones in the code. */
    @Test
    fun documentsEverySetting() {
        val row = Regex("""\| `(\w+)` \| (\w+|–) \| (?:`(.*?)`|not set) \| .+ \|""")
        val documented =
            File("../docs/settings.md").readLines().mapNotNull(row::matchEntire).associate {
                it.groupValues[1] to it.groupValues.drop(2)
            }
        val actual =
            Settings(MemoryDataStore()).all.associate {
                it.name to listOf(it.level?.name ?: "–", (it.storedDefault ?: "").toString())
            }
        assertEquals(actual.toSortedMap(), documented.toSortedMap())
    }
}
