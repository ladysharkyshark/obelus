package io.github.ladysharkyshark.obelus.musicolet

import java.time.LocalDateTime
import java.time.YearMonth
import java.time.ZoneId
import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Test

/** Musicolet's counts overlap, and some are out of date. Ours have to add up. */
class PeriodsTest {
    private val finishedMonths = listOf(YearMonth.of(2025, 12), YearMonth.of(2026, 1))

    private fun periods(
        song: MusicoletSong,
        months: Map<YearMonth, Int> = emptyMap(),
        years: Map<Int, Int> = emptyMap(),
        zone: ZoneId = ZoneOffset.UTC,
    ): List<PeriodPlays> {
        fun <T> counts(finished: List<T>, played: Map<T, Int>) =
            finished.associateWith { period ->
                played[period]?.let { mapOf(song.uri to it) }.orEmpty()
            }
        val backup =
            MusicoletBackup(
                createdAt = 0,
                songs = mapOf(song.uri to song),
                months = counts(finishedMonths, months),
                years = counts(listOf(2024, 2025), years),
                favorites = emptyList(),
                playlists = emptyMap(),
            )
        return backup.periodsOf(song, zone)
    }

    private fun song(plays: Int, last: LocalDateTime?, inMonth: Int = 0, inYear: Int = 0) =
        MusicoletSong(
            uri = "uri",
            title = "",
            artist = "",
            album = "",
            plays = plays,
            lastPlayedAt = last?.toInstant(ZoneOffset.UTC)?.toEpochMilli() ?: 0,
            playsInLastMonth = inMonth,
            playsInLastYear = inYear,
        )

    @Test
    fun everyPlayIsInOnePeriod() {
        val periods =
            periods(
                song(plays = 20, LocalDateTime.of(2026, 2, 3, 12, 0), inMonth = 2, inYear = 7),
                months = mapOf(YearMonth.of(2025, 12) to 3, YearMonth.of(2026, 1) to 5),
                years = mapOf(2025 to 10),
            )
        assertEquals(
            listOf(
                PeriodPlays(0, 0, 3), // 20 less those of both years.
                PeriodPlays(2025, 0, 7),
                PeriodPlays(2025, 12, 3),
                PeriodPlays(2026, 1, 5),
                PeriodPlays(2026, 2, 2),
            ),
            periods,
        )
    }

    /** The counts of the last month and year stay as they were when a new one begins. */
    @Test
    fun aSongFromLastYearHasNoPlaysThisYear() =
        assertEquals(
            listOf(PeriodPlays(2025, 0, 1), PeriodPlays(2025, 12, 4)),
            periods(
                song(plays = 5, LocalDateTime.of(2025, 12, 9, 12, 0), inMonth = 4, inYear = 5),
                months = mapOf(YearMonth.of(2025, 12) to 4),
                years = mapOf(2025 to 5),
            ),
        )

    /** Musicolet only keeps the files of the last twelve months. */
    @Test
    fun theLastMonthIsKnownWithoutItsFile() =
        assertEquals(
            listOf(PeriodPlays(2024, 0, 2), PeriodPlays(2024, 6, 1)),
            periods(
                song(plays = 3, LocalDateTime.of(2024, 6, 9, 12, 0), inMonth = 1, inYear = 3),
                years = mapOf(2024 to 3),
            ),
        )

    /** At midnight it depends on the time zone in which month a play was. */
    @Test
    fun anotherTimeZoneNeverCountsTwice() {
        val song = song(plays = 1, LocalDateTime.of(2026, 1, 31, 23, 30), inMonth = 1, inYear = 1)
        for (hours in listOf(0, 2)) {
            assertEquals(
                listOf(PeriodPlays(2026, 1, 1)),
                periods(song, mapOf(YearMonth.of(2026, 1) to 1), zone = ZoneOffset.ofHours(hours)),
            )
        }
    }

    @Test
    fun aSongThatWasNeverPlayedHasNone() =
        assertEquals(emptyList<PeriodPlays>(), periods(song(plays = 0, last = null)))
}
