package io.github.ladysharkyshark.obelus.library

import org.junit.Assert.assertEquals
import org.junit.Test

class SearchTest {
    private fun album(artist: String, title: String, sort: String = artist) =
        Album(
            folder = "$artist/$title",
            fingerprint = 0,
            title = title,
            artist = artist,
            artistKey = artist,
            artistSort = sort,
            date = "2001",
            artwork = null,
            songCount = 1,
            durationMs = 0,
            addedAt = 0,
            releaseId = null,
            releaseGroupId = null,
        )

    private val albums =
        listOf(
            album("†††", "Öde", sort = "Crosses"),
            album("霧の階段", "青い波", sort = "Kiri no Kaidan"),
            album("R.E.X.", "The Hip‐Hop Mix"),
        )

    private val index =
        SearchIndex(
            artists(albums, emptyList(), emptyList(), separately = true),
            albums,
            listOf(
                SearchableSong("1", "Over the Sea", "Öde", "††† Crosses"),
                SearchableSong("2", "Sea Song", "青い波", "霧の階段 feat. Björn Guest"),
                SearchableSong("3", "Don’t", "The Hip‐Hop Mix", "R.E.X."),
                SearchableSong("4", "...", "The Hip‐Hop Mix", "R.E.X."),
            ),
            naturalOrder(),
        )

    private fun artists(query: String) = index.search(query).artists.map { it.name }

    private fun songs(query: String) = index.search(query).songs

    @Test
    fun findsArtistsInAnyWriting() {
        assertEquals(listOf("†††"), artists("††"))
        assertEquals(listOf("†††"), artists("crosses"))
        assertEquals(listOf("霧の階段"), artists("階段"))
        assertEquals(listOf("霧の階段"), artists("KAIDAN kiri"))
        assertEquals(listOf("R.E.X."), artists("rex"))
    }

    @Test
    fun ignoresAccentsAndPunctuation() {
        assertEquals(listOf("Öde"), index.search("ode").albums.map { it.title })
        assertEquals(listOf("3"), songs("don't"))
        assertEquals(listOf("4", "3"), songs("hip hop"))
        assertEquals(listOf("4"), songs("..."))
    }

    @Test fun findsGuests() = assertEquals(listOf("2"), songs("bjorn"))

    @Test fun putsTheBestMatchFirst() = assertEquals(listOf("2", "1"), songs("sea"))

    @Test
    fun findsNothingForNothing() {
        assertEquals(emptyList<String>(), songs("  "))
        assertEquals(emptyList<String>(), songs("sea unknown"))
    }
}
