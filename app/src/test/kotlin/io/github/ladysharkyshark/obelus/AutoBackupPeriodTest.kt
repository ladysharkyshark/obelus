package io.github.ladysharkyshark.obelus

import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Test

class AutoBackupPeriodTest {
    private fun firstDayDue(period: AutoBackupPeriod, last: String): String {
        val lastDay = LocalDate.parse(last)
        return generateSequence(lastDay) { it.plusDays(1) }
            .first { period.isDue(lastDay, it) }
            .toString()
    }

    @Test
    fun waitsForTheWholePeriod() {
        assertEquals("2027-01-01", firstDayDue(AutoBackupPeriod.Daily, "2026-12-31"))
        assertEquals("2027-01-07", firstDayDue(AutoBackupPeriod.Weekly, "2026-12-31"))
        assertEquals("2027-01-31", firstDayDue(AutoBackupPeriod.Monthly, "2026-12-31"))
        assertEquals("a shorter month", "2027-02-28", firstDayDue(AutoBackupPeriod.Monthly, "2027-01-31"))
    }

    @Test
    fun theFirstOneIsDueAtOnce() {
        val today = LocalDate.parse("2026-12-31")
        val due = AutoBackupPeriod.entries.filter { it.isDue(null, today) }
        assertEquals(AutoBackupPeriod.entries - AutoBackupPeriod.Never, due)
    }

    @Test
    fun aClockThatWasAheadDoesNotStopBackups() {
        val today = LocalDate.parse("2026-12-31")
        assertEquals(true, AutoBackupPeriod.Monthly.isDue(LocalDate.parse("2036-01-01"), today))
        assertEquals(false, AutoBackupPeriod.Never.isDue(LocalDate.parse("2036-01-01"), today))
    }
}
