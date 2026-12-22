package io.github.ladysharkyshark.obelus.library

import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.ladysharkyshark.obelus.LibraryOrder
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

/** Needs Android for its alphabets. */
@RunWith(AndroidJUnit4::class)
class SectionsTest {
    private fun album(artist: String, date: String = "2001", sort: String = artist) =
        Album(
            folder = "$artist $date",
            fingerprint = 0,
            title = "Title",
            artist = artist,
            artistKey = artist,
            artistSort = sort,
            date = date,
            artwork = null,
            songCount = 1,
            durationMs = 0,
            addedAt = 0,
            releaseId = null,
            releaseGroupId = null,
        )

    @Test
    fun filesArtistsUnderTheirSortName() {
        val albums =
            listOf(album("Zed"), album("The Arc", sort = "Arc, The"), album("†††"), album("Élan"))
        assertEquals(
            listOf("†††" to "#", "The Arc" to "A", "Élan" to "E", "Zed" to "Z"),
            sections(albums, LibraryOrder.Artist).map { it.title to it.label },
        )
    }

    @Test
    fun putsOldAlbumsOfAnArtistFirstAndNewYearsFirst() {
        val albums = listOf(album("A", "2003"), album("A", "1999-05"))
        assertEquals(
            listOf("1999-05", "2003"),
            sections(albums, LibraryOrder.Artist).single().albums.map { it.date },
        )
        assertEquals(listOf("2003", "1999"), sections(albums, LibraryOrder.Year).map { it.title })
    }

    @Test
    fun mergesSpellingsOfAGenre() {
        val albums = listOf(album("A"), album("B"))
        val rows =
            listOf(
                GenreAlbum("synthpop", "Synth-Pop", albums[0].folder, 9),
                GenreAlbum("synthpop", "synthpop", albums[1].folder, 2),
                GenreAlbum("gone", "Gone", "no longer there", 1),
            )
        val genre = genres(rows, albums).single()
        assertEquals("Synth-Pop", genre.name)
        assertEquals(albums, genre.albums)
    }
}
