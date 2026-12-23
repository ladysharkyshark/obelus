package io.github.ladysharkyshark.obelus.library

import androidx.room3.Room
import androidx.sqlite.driver.AndroidSQLiteDriver
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.ladysharkyshark.obelus.PlayRule
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

/** Every play is in the month and year it belongs to, once, wherever it was counted. */
@RunWith(AndroidJUnit4::class)
class WrappedDatabaseTest {
    private val database =
        Room.inMemoryDatabaseBuilder<LibraryDatabase>(
                InstrumentationRegistry.getInstrumentation().targetContext
            )
            .setDriver(AndroidSQLiteDriver())
            .build()

    private val today = LocalDate.of(2026, 12, 22)

    @After fun close() = database.close()

    private suspend fun play(at: LocalDateTime, artist: String, listenedMs: Long = 60_000, asleep: Boolean = false) {
        database
            .listening()
            .startPlay(
                Play(
                    songKey = artist,
                    startedAt = at.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli(),
                    listenedMs = listenedMs,
                    durationMs = 60_000,
                    title = "Song by $artist",
                    artist = artist,
                    album = "Album",
                    albumArtist = artist,
                    asleep = asleep,
                )
            )
    }

    /** Each of [counts] is a year, a month and a number of plays. */
    private fun imported(artist: String, vararg counts: Triple<Int, Int, Int>) =
        ImportedSongWithPlays(
            ImportedSong(
                songKey = artist,
                title = "Song by $artist",
                artist = artist,
                album = "Album",
                albumArtist = artist,
                durationMs = 60_000,
                lastPlayedAt = 0,
            ),
            counts.map { (year, month, plays) -> ImportedPlays(0, year, month, plays) },
        )

    private suspend fun wrapped(year: Int, month: Int = 0, asleep: Boolean = false) =
        database.wrapped(
            WrappedPeriod(year, month),
            today,
            emptyList(),
            emptyList(),
            PlayRule.HalfOrThirtySeconds,
            asleep,
        )

    @Test
    fun playsAtMidnightBelongToOneMonthOnly() = runBlocking {
        play(LocalDateTime.of(2026, 10, 31, 23, 59, 59), "Before")
        play(LocalDateTime.of(2026, 11, 1, 0, 0), "First")
        play(LocalDateTime.of(2026, 11, 30, 23, 59, 59), "Last")
        play(LocalDateTime.of(2026, 12, 1, 0, 0), "After")
        val november = wrapped(2026, 11)
        assertEquals(setOf("First", "Last"), november.artists.map { it.name }.toSet())
        assertEquals(listOf("2026-11-01", "2026-11-30"), november.days.map { it.day })
        assertEquals(60_000L, november.hours[0])
        assertEquals(60_000L, november.hours[23])
        assertEquals(120_000L, november.hours.sum())
        assertEquals(60_000L, november.bars.first().second)
        assertEquals(60_000L, november.bars.last().second)
        assertEquals(60_000L, november.previousMs)
    }

    @Test
    fun importedPlaysCountOnceWhereTheyAreKnown() = runBlocking {
        play(LocalDateTime.of(2026, 11, 5, 12, 0), "Both")
        database
            .imports()
            .replace(
                listOf(
                    imported("Both", Triple(0, 0, 100), Triple(2026, 0, 10), Triple(2026, 11, 2)),
                    imported("Imported", Triple(2026, 11, 4), Triple(2025, 0, 1)),
                )
            )
        val november = wrapped(2026, 11)
        assertEquals(7, november.plays)
        assertEquals(6, november.importedPlays)
        assertEquals(7 * 60_000L, november.listenedMs)
        assertEquals(listOf("Imported" to 4, "Both" to 3), november.songs.map { it.artist to it.plays })
        // Nobody knows on which days, so they are only in the total.
        assertEquals(60_000L, november.bars.sumOf { it.second })
        assertEquals(1, november.days.size)

        val year = wrapped(2026)
        assertEquals(17, year.plays)
        assertEquals(7 * 60_000L, year.bars[10].second)
        assertEquals(null, year.previousMs)
        val all = Span.ALL
        assertEquals(
            118,
            database
                .listening()
                .heard(all.since, all.until, all.importedSince, all.importedUntil, 30_000, 50, false)
                .first()
                .sumOf { it.plays },
        )
    }

    @Test
    fun newArtistsWereCertainlyNotHeardBefore() = runBlocking {
        for (artist in listOf("New", "Known", "Same year", "Some time")) {
            play(LocalDateTime.of(2026, 11, 5, 12, 0), artist)
        }
        assertEquals("without a past", emptyList<Any>(), wrapped(2026, 11).newArtists)
        play(LocalDateTime.of(2026, 10, 5, 12, 0), "Known")
        database
            .imports()
            .replace(
                listOf(
                    imported("Same year", Triple(2026, 0, 1)),
                    imported("Some time", Triple(0, 0, 1)),
                )
            )
        assertEquals(listOf("New"), wrapped(2026, 11).newArtists.map { it.name })
        assertEquals(
            setOf("New", "Known", "Same year"),
            wrapped(2026).newArtists.map { it.name }.toSet(),
        )
    }

    @Test
    fun shortListeningIsTimeButNoPlay() = runBlocking {
        play(LocalDateTime.of(2026, 11, 5, 12, 0), "Skipped", listenedMs = 5_000)
        val november = wrapped(2026, 11)
        assertEquals(0, november.plays)
        assertEquals(5_000L, november.listenedMs)
    }

    @Test
    fun whatPlayedToASleeperOnlyCountsIfWanted() = runBlocking {
        play(LocalDateTime.of(2026, 11, 5, 23, 0), "Awake")
        play(LocalDateTime.of(2026, 11, 6, 2, 0), "Asleep", asleep = true)
        val heard = wrapped(2026, 11)
        assertEquals(listOf("Awake"), heard.artists.map { it.name })
        assertEquals(1, heard.plays)
        assertEquals(listOf("2026-11-05"), heard.days.map { it.day })
        assertEquals(60_000L, heard.hours.sum())
        val everything = wrapped(2026, 11, asleep = true)
        assertEquals(2, everything.plays)
        assertEquals(2, everything.days.size)
        assertEquals(120_000L, everything.hours.sum())
    }
}
