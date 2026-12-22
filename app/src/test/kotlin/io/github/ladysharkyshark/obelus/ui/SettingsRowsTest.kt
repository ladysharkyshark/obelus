package io.github.ladysharkyshark.obelus.ui

import io.github.ladysharkyshark.obelus.MemoryDataStore
import io.github.ladysharkyshark.obelus.Settings
import org.junit.Assert.assertEquals
import org.junit.Test

class SettingsRowsTest {
    private val settings = Settings(MemoryDataStore())
    private val rows = settingsGroups(settings, open = {}).flatMap { it.rows }

    /** Otherwise nobody could find, reset or restore it. */
    @Test
    fun everySettingWithALevelHasOneRow() {
        val expected = settings.all.filter { it.level != null }.map { it.name to it.level }
        val actual = rows.mapNotNull { row -> row.setting?.let { it.name to row.level } }
        assertEquals(expected.sortedBy { it.first }, actual.sortedBy { it.first })
    }

    /** The page tells rows apart by them. */
    @Test
    fun titlesAreDifferent() {
        assertEquals(rows.size, rows.distinctBy { it.title }.size)
    }
}
