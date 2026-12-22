package io.github.ladysharkyshark.obelus.library

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.TextStyle
import java.time.temporal.TemporalAdjusters
import java.time.temporal.WeekFields
import java.util.Locale

/** The current calendar week, month or year, or everything. */
enum class Period {
    Week,
    Month,
    Year,
    All;

    fun start(today: LocalDate): LocalDate =
        when (this) {
            Week -> {
                val firstDay: DayOfWeek = WeekFields.of(Locale.getDefault()).firstDayOfWeek
                today.with(TemporalAdjusters.previousOrSame(firstDay))
            }
            Month -> today.withDayOfMonth(1)
            Year -> today.withDayOfYear(1)
            All -> LocalDate.EPOCH
        }

    fun startMillis(today: LocalDate): Long =
        start(today).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()

    /**
     * The same for [ImportedPlays], as year * 100 + month. A year begins with month 0, for plays that
     * are known only by year. Nothing is known by week.
     */
    fun importedSince(today: LocalDate): Int =
        when (this) {
            Week -> Int.MAX_VALUE
            Month -> today.year * 100 + today.monthValue
            Year -> today.year * 100
            All -> 0
        }
}

/**
 * The bars of the chart: a label, which can be empty, and the time listened in milliseconds. Leaves
 * out [imported] plays that are known less precisely than the bars.
 */
fun bars(
    period: Period,
    days: List<DayTotal>,
    imported: List<ImportedMonth>,
    today: LocalDate,
): List<Pair<String, Long>> {
    val byDay = days.associate { LocalDate.parse(it.day) to it.listenedMs }
    val start = period.start(today)
    val locale = Locale.getDefault()
    return when (period) {
        Period.Week ->
            List(7) { start.plusDays(it.toLong()) }
                .map { it.dayOfWeek.getDisplayName(TextStyle.SHORT, locale) to (byDay[it] ?: 0) }
        Period.Month ->
            List(today.lengthOfMonth()) { start.plusDays(it.toLong()) }
                .map { (if (it.dayOfMonth % 7 == 1) "${it.dayOfMonth}" else "") to (byDay[it] ?: 0) }
        Period.Year -> {
            val byMonth = byDay.entries.groupBy({ it.key.month }, { it.value })
            java.time.Month.entries.map { month ->
                val before = imported.filter { it.month == month.value }.sumOf { it.listenedMs }
                month.getDisplayName(TextStyle.NARROW, locale) to
                    byMonth[month].orEmpty().sum() + before
            }
        }
        Period.All -> {
            val byYear = byDay.entries.groupBy({ it.key.year }, { it.value })
            val importedByYear = imported.filter { it.year > 0 }.groupBy { it.year }
            val first = (byYear.keys + importedByYear.keys).minOrNull() ?: today.year
            (first..today.year).map { year ->
                val before = importedByYear[year].orEmpty().sumOf { it.listenedMs }
                "$year" to byYear[year].orEmpty().sum() + before
            }
        }
    }
}
