package io.github.ladysharkyshark.obelus.library

import java.time.LocalDate
import java.util.Locale
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

class StatisticsTest {
    private val localeBefore = Locale.getDefault()
    private val today = LocalDate.of(2026, 3, 4) // A Wednesday.

    @Before fun useGermanWeeks() = Locale.setDefault(Locale.GERMANY)

    @After fun restoreLocale() = Locale.setDefault(localeBefore)

    @Test
    fun weekStartsOnTheFirstDayOfTheCountry() {
        assertEquals(LocalDate.of(2026, 3, 2), Period.Week.start(today))
        Locale.setDefault(Locale.US)
        assertEquals(LocalDate.of(2026, 3, 1), Period.Week.start(today))
    }

    @Test
    fun weekHasABarForEachDay() {
        val bars = bars(Period.Week, listOf(DayTotal("2026-03-03", 5)), today)
        assertEquals(listOf(0L, 5L, 0L, 0L, 0L, 0L, 0L), bars.map { it.second })
    }

    @Test
    fun monthLabelsEverySeventhDay() {
        val bars = bars(Period.Month, listOf(DayTotal("2026-03-31", 5)), today)
        assertEquals(31, bars.size)
        assertEquals(5L, bars.last().second)
        assertEquals(listOf("1", "8", "15", "22", "29"), bars.map { it.first }.filter { it != "" })
    }

    @Test
    fun yearAddsUpMonths() {
        val days = listOf(DayTotal("2026-02-01", 5), DayTotal("2026-02-28", 7))
        assertEquals(12L, bars(Period.Year, days, today)[1].second)
    }

    @Test
    fun allTimeIncludesYearsWithoutMusic() {
        val days = listOf(DayTotal("2024-02-01", 5), DayTotal("2026-02-28", 7))
        assertEquals(
            listOf("2024" to 5L, "2025" to 0L, "2026" to 7L),
            bars(Period.All, days, today),
        )
    }

    @Test
    fun allTimeWithoutHistoryShowsThisYear() =
        assertEquals(listOf("2026" to 0L), bars(Period.All, emptyList(), today))
}
