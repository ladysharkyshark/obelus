package io.github.ladysharkyshark.obelus.library

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.TextStyle
import java.time.temporal.TemporalAdjusters
import java.time.temporal.WeekFields
import java.util.Locale

/**
 * A part of the listening history. Each end is the first moment after it. Plays have a time in
 * milliseconds since 1970. [ImportedPlays] have year * 100 + month, so a year begins with month 0,
 * for those that are known only by year.
 */
data class Span(val since: Long, val until: Long, val importedSince: Int, val importedUntil: Int) {
    /** Everything earlier, including imported plays that may only have been earlier. */
    fun before() = Span(0, since, 0, importedSince)

    companion object {
        val ALL = Span(0, Long.MAX_VALUE, 0, Int.MAX_VALUE)
    }
}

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

    /** From its start until now, and whatever comes next. */
    fun span(today: LocalDate) =
        Span.ALL.copy(
            since = start(today).startMillis(),
            importedSince =
                when (this) {
                    Week -> Int.MAX_VALUE // Nothing is known by week.
                    Month -> today.year * 100 + today.monthValue
                    Year -> today.year * 100
                    All -> 0
                },
        )
}

fun LocalDate.startMillis(): Long =
    atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()

/** All album artists that were heard, longest first. Joint albums count in full for each artist. */
fun topArtists(artists: List<Artist>, heard: List<HeardSong>): List<ListeningTime> {
    val byFolder =
        artists
            .flatMap { artist -> artist.albums.map { it.folder to artist } }
            .groupBy({ it.first }, { it.second })
    val byName = artists.associateBy { it.name }
    return heard
        .flatMap { song ->
            val name = song.heardAlbumArtist.ifEmpty { song.heardArtist }
            val credited =
                song.song?.let { byFolder[it.albumFolder] } ?: listOfNotNull(byName[name])
            if (credited.isEmpty()) listOf(Triple(null, name, song))
            else credited.map { Triple(it.key, it.name, song) }
        }
        .groupBy({ (key, name) -> key to name }, { (_, _, song) -> song })
        .map { (artist, songs) ->
            listeningTime(key = artist.first, name = artist.second, artist = null, songs)
        }
        .longestFirst()
}

/** All albums that were heard, longest first. */
fun topAlbums(albums: List<Album>, heard: List<HeardSong>): List<ListeningTime> {
    val byFolder = albums.associateBy { it.folder }
    val byName = albums.associateBy { it.title to it.artist }
    return heard
        .groupBy { song ->
            val name = song.heardAlbum to song.heardAlbumArtist.ifEmpty { song.heardArtist }
            val album = song.song?.let { byFolder[it.albumFolder] } ?: byName[name]
            if (album == null) Triple(null, name.first, name.second)
            else Triple(album.folder, album.title, album.artist)
        }
        .map { (album, songs) ->
            listeningTime(key = album.first, name = album.second, artist = album.third, songs)
        }
        .longestFirst()
}

private fun listeningTime(key: String?, name: String, artist: String?, songs: List<HeardSong>) =
    ListeningTime(
        key = key,
        name = name,
        artist = artist,
        artwork =
            songs.sortedByDescending { it.listenedMs }.firstNotNullOfOrNull { it.song?.artwork },
        listenedMs = songs.sumOf { it.listenedMs },
    )

/** Leaves out songs whose tags said nothing. */
private fun List<ListeningTime>.longestFirst() =
    filter { it.name.isNotEmpty() }.sortedByDescending { it.listenedMs }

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
