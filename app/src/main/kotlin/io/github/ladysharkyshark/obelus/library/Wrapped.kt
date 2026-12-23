package io.github.ladysharkyshark.obelus.library

import io.github.ladysharkyshark.obelus.PlayRule
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import kotlinx.coroutines.flow.first
import kotlinx.serialization.Serializable

/** A calendar month to look back at, or a whole year if [month] is 0. */
@Serializable
data class WrappedPeriod(val year: Int, val month: Int = 0) {
    val isYear
        get() = month == 0

    val start: LocalDate
        get() = LocalDate.of(year, month.coerceAtLeast(1), 1)

    /** The first day after it. */
    val end: LocalDate
        get() = if (isYear) start.plusYears(1) else start.plusMonths(1)

    val previous: WrappedPeriod
        get() =
            if (isYear) WrappedPeriod(year - 1)
            else start.minusMonths(1).let { WrappedPeriod(it.year, it.monthValue) }

    val span: Span
        get() {
            val first = year * 100 + month
            return Span(
                since = start.startMillis(),
                until = end.startMillis(),
                importedSince = first,
                importedUntil = first + if (isYear) 100 else 1,
            )
        }

    /** Zero once it is over. */
    fun daysLeft(today: LocalDate): Int =
        ChronoUnit.DAYS.between(today, end).toInt().coerceAtLeast(0)
}

/**
 * Every month and year with music, and the time listened. Newest first, and years before their
 * months. Imported plays without a month only count for the year.
 */
fun wrappedPeriods(
    days: List<DayTotal>,
    imported: List<ImportedMonth>,
): List<Pair<WrappedPeriod, Long>> {
    val ownMonths =
        days.map {
            val day = LocalDate.parse(it.day)
            WrappedPeriod(day.year, day.monthValue) to it.listenedMs
        }
    val importedMonths =
        imported.filter { it.year > 0 }.map { WrappedPeriod(it.year, it.month) to it.listenedMs }
    return (ownMonths + importedMonths)
        .flatMap { (period, time) -> setOf(period, WrappedPeriod(period.year)).map { it to time } }
        .groupBy({ it.first }, { it.second })
        .map { (period, times) -> period to times.sum() }
        .filter { it.second > 0 }
        .sortedWith(
            compareByDescending<Pair<WrappedPeriod, Long>> { it.first.year }
                .thenByDescending { if (it.first.isYear) 13 else it.first.month }
        )
}

/** What a month or year sounded like. All lists begin with what was heard the most. */
data class Wrapped(
    val listenedMs: Long,
    /** Null if nothing is known about the period before, or this one isn't over yet. */
    val previousMs: Long?,
    val plays: Int,
    val importedPlays: Int,
    val bars: List<Pair<String, Long>>,
    val artists: List<ListeningTime>,
    val albums: List<ListeningTime>,
    /** By plays, unlike the others, or else long songs would always win. */
    val songs: List<HeardSong>,
    val genres: List<ListeningTime>,
    /** Artists who certainly weren't heard before. Empty if there is no earlier history at all. */
    val newArtists: List<ListeningTime>,
    // Only from our own plays, because imported ones have no day.
    val days: List<DayTotal>,
    /** The time listened in each of the 24 hours of the day. */
    val hours: List<Long>,
) {
    val busiestDay
        get() = days.maxByOrNull { it.listenedMs }

    val longestStreak
        get() = longestStreak(days)
}

/** The largest number of [days] in a row. */
fun longestStreak(days: List<DayTotal>): Int {
    var longest = 0
    var current = 0
    var before: LocalDate? = null
    for (day in days.map { LocalDate.parse(it.day) }.sorted()) {
        current = if (day == before?.plusDays(1)) current + 1 else 1
        longest = maxOf(longest, current)
        before = day
    }
    return longest
}

suspend fun LibraryDatabase.wrapped(
    period: WrappedPeriod,
    today: LocalDate,
    albums: List<Album>,
    artists: List<Artist>,
    rule: PlayRule,
    asleep: Boolean,
): Wrapped {
    suspend fun heardIn(span: Span) =
        listening()
            .heard(
                span.since,
                span.until,
                span.importedSince,
                span.importedUntil,
                rule.ms,
                rule.percent,
                asleep,
            )
            .first()

    val span = period.span
    val heard = heardIn(span)
    val days =
        listening().timePerDay(span.since, span.until, asleep).first().filter { it.listenedMs > 0 }
    val hours =
        listening().timePerHour(span.since, span.until, asleep).first().associate {
            it.hour to it.listenedMs
        }
    val imported = imports().months(span.importedSince, span.importedUntil).first()
    val topArtists = topArtists(artists, heard)
    val knownArtists = topArtists(artists, heardIn(span.before())).map { it.key to it.name }.toSet()
    return Wrapped(
        listenedMs = heard.sumOf { it.listenedMs },
        previousMs =
            if (period.daysLeft(today) > 0) null
            else heardIn(period.previous.span).sumOf { it.listenedMs }.takeIf { it > 0 },
        plays = heard.sumOf { it.plays },
        importedPlays = imported.sumOf { it.plays },
        bars =
            bars(
                if (period.isYear) Period.Year else Period.Month,
                days,
                imported,
                period.start,
            ),
        artists = topArtists,
        albums = topAlbums(albums, heard),
        songs =
            heard.sortedWith(
                compareByDescending(HeardSong::plays).thenByDescending(HeardSong::listenedMs)
            ),
        genres =
            listening()
                .topGenres(
                    span.since,
                    span.until,
                    span.importedSince,
                    span.importedUntil,
                    limit = 5,
                    asleep,
                )
                .first(),
        newArtists =
            if (knownArtists.isEmpty()) emptyList()
            else topArtists.filter { (it.key to it.name) !in knownArtists },
        days = days,
        hours = List(24) { hours[it] ?: 0 },
    )
}
