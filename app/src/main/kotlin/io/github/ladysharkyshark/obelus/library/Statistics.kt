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
}

/** The bars of the chart: a label, which can be empty, and the time listened in milliseconds. */
fun bars(period: Period, days: List<DayTotal>, today: LocalDate): List<Pair<String, Long>> {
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
            java.time.Month.entries.map {
                it.getDisplayName(TextStyle.NARROW, locale) to byMonth[it].orEmpty().sum()
            }
        }
        Period.All -> {
            val byYear = byDay.entries.groupBy({ it.key.year }, { it.value })
            val first = byYear.keys.minOrNull() ?: today.year
            (first..today.year).map { "$it" to byYear[it].orEmpty().sum() }
        }
    }
}
