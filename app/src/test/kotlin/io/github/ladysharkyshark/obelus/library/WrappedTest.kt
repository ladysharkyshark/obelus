package io.github.ladysharkyshark.obelus.library

import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Test

class WrappedTest {
    private fun album(artist: String, title: String = "Title") =
        Album(
            folder = "$artist/$title",
            fingerprint = 0,
            title = title,
            artist = artist,
            artistKey = artist,
            artistSort = artist,
            date = "2001",
            artwork = null,
            songCount = 1,
            durationMs = 0,
            addedAt = 0,
            releaseId = null,
            releaseGroupId = null,
        )

    private fun heard(album: Album, listenedMs: Long, artwork: String? = null) =
        gone(album.artist, album.title, listenedMs)
            .copy(
                song =
                    Song(
                        path = "${album.folder}/$listenedMs",
                        albumFolder = album.folder,
                        size = 1,
                        modified = 1,
                        format = "OPUS",
                        key = "$listenedMs",
                        title = "Song",
                        artist = album.artist,
                        album = album.title,
                        albumArtist = album.artist,
                        disc = 1,
                        track = 1,
                        durationMs = 60_000,
                        artwork = artwork,
                        hasLyrics = false,
                        lyricsFile = null,
                        recordingId = null,
                        trackGain = null,
                        trackPeak = null,
                        albumGain = null,
                        albumPeak = null,
                        r128TrackGain = null,
                        r128AlbumGain = null,
                    )
            )

    /** Heard once, but no longer in the library. */
    private fun gone(artist: String, album: String, listenedMs: Long) =
        HeardSong(
            song = null,
            heardKey = "$listenedMs",
            heardTitle = "Song",
            heardArtist = "Guest",
            heardAlbum = album,
            heardAlbumArtist = artist,
            listenedMs = listenedMs,
            plays = 1,
        )

    private val joint = album("A & B")
    private val alone = album("A")
    private val artists =
        listOf(Artist("1", "A", "A", listOf(joint, alone)), Artist("2", "B", "B", listOf(joint)))

    private fun List<ListeningTime>.times() = map { it.name to it.listenedMs }

    @Test
    fun jointAlbumsCountForEachArtist() {
        val top = topArtists(artists, listOf(heard(joint, 10), heard(alone, 5)))
        assertEquals(listOf("A" to 15L, "B" to 10L), top.times())
        assertEquals(listOf("1", "2"), top.map { it.key })
    }

    /** Deleting music doesn't change what the past sounded like. */
    @Test
    fun songsThatAreGoneStillCount() {
        val heard = listOf(heard(alone, 5), gone("A", "Title", 20), gone("C", "Lost", 10))
        val topArtists = topArtists(artists, heard)
        assertEquals(listOf("A" to 25L, "C" to 10L), topArtists.times())
        assertEquals(listOf("1", null), topArtists.map { it.key })

        val topAlbums = topAlbums(listOf(joint, alone), heard)
        assertEquals(listOf("Title" to 25L, "Lost" to 10L), topAlbums.times())
        assertEquals(listOf(alone.folder, null), topAlbums.map { it.key })
    }

    @Test
    fun songsWithoutAlbumArtistCountForTheirArtist() =
        assertEquals(listOf("Guest" to 5L), topArtists(artists, listOf(gone("", "", 5))).times())

    @Test
    fun albumsWithTheSameTitleStayApart() {
        val top = topAlbums(listOf(joint, alone), listOf(heard(joint, 10), heard(alone, 5)))
        assertEquals(listOf("A & B" to 10L, "A" to 5L), top.map { it.artist to it.listenedMs })
    }

    @Test
    fun theSongHeardLongestGivesTheArtwork() {
        val heard = listOf(heard(alone, 5, "small"), heard(alone, 9, "big"), heard(alone, 20))
        assertEquals("big", topArtists(artists, heard).single().artwork)
    }

    @Test
    fun periodsNeitherOverlapNorLeaveGaps() {
        val months = (1..12).map { WrappedPeriod(2026, it).span }
        val year = WrappedPeriod(2026).span
        assertEquals(year.since, months.first().since)
        assertEquals(year.until, months.last().until)
        for ((month, next) in months.zipWithNext()) {
            assertEquals(month.until, next.since)
            assertEquals(month.importedUntil, next.importedSince)
        }
        assertEquals(year.until, WrappedPeriod(2027).span.since)
        assertEquals(year.importedUntil, WrappedPeriod(2027).span.importedSince)
        // Plays known only by year are in the year, and in none of its months.
        assertEquals(202600, year.importedSince)
        assertEquals(202601, months.first().importedSince)
    }

    @Test
    fun periodsCountDownAndHaveAPreviousOne() {
        val today = LocalDate.of(2026, 12, 22)
        assertEquals(10, WrappedPeriod(2026, 12).daysLeft(today))
        assertEquals(10, WrappedPeriod(2026).daysLeft(today))
        assertEquals(0, WrappedPeriod(2026, 12).daysLeft(LocalDate.of(2027, 1, 1)))
        assertEquals(0, WrappedPeriod(2026, 11).daysLeft(today))
        assertEquals(WrappedPeriod(2025, 12), WrappedPeriod(2026, 1).previous)
        assertEquals(WrappedPeriod(2025), WrappedPeriod(2026).previous)
    }

    @Test
    fun listsPeriodsWithMusicNewestFirst() {
        val days =
            listOf(
                DayTotal("2025-12-31", 1),
                DayTotal("2026-01-01", 2),
                DayTotal("2026-02-01", 0),
            )
        val imported =
            listOf(
                ImportedMonth(0, 0, plays = 1, listenedMs = 1000),
                ImportedMonth(2024, 0, plays = 1, listenedMs = 10),
                ImportedMonth(2025, 0, plays = 1, listenedMs = 100),
                ImportedMonth(2025, 12, plays = 1, listenedMs = 20),
            )
        assertEquals(
            listOf(
                WrappedPeriod(2026) to 2L,
                WrappedPeriod(2026, 1) to 2L,
                WrappedPeriod(2025) to 121L,
                WrappedPeriod(2025, 12) to 21L,
                WrappedPeriod(2024) to 10L,
            ),
            wrappedPeriods(days, imported),
        )
    }

    @Test
    fun streaksCrossMonthsAndEndWithAGap() {
        fun days(vararg days: String) = days.map { DayTotal(it, 1) }
        assertEquals(0, longestStreak(emptyList()))
        assertEquals(1, longestStreak(days("2026-01-01", "2026-01-03")))
        assertEquals(
            3,
            longestStreak(days("2026-01-01", "2026-01-30", "2026-01-31", "2026-02-01", "2026-02-03")),
        )
    }
}
