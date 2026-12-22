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

    private fun sections(albums: List<Album>, order: LibraryOrder) =
        sections(albums, artists(albums, emptyList(), emptyList(), separately = true), order)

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
    fun sortsByLanguageRules() {
        val names = listOf("ß", "Zed", "10 cc", "élan", "Б", "eland", "柏", "2 Chairs", "Elan", "あ")
        val sorted = sections(names.map { album(it) }, LibraryOrder.Artist)
        assertEquals(
            listOf("2 Chairs", "10 cc", "Elan", "élan", "eland", "ß", "Zed", "Б", "あ", "柏"),
            sorted.map { it.title },
        )
        assertEquals(
            listOf("#", "#", "E", "E", "E", "S", "Z", "Б", "あ", "…"),
            sorted.map { it.label },
        )
    }

    @Test
    fun usesTheSortNameOfAnyAlbum() {
        val albums = listOf(album("柏", "1999", sort = "Kashiwa"), album("柏", "2005"))
        assertEquals("K", sections(albums, LibraryOrder.Artist).single().label)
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

    @Test
    fun sortsGenresIntoFamilies() {
        val albums = listOf(album("A"), album("B"))
        fun genre(key: String, name: String, vararg albums: Album) =
            Genre(key, name, albums.toList())
        val genres =
            listOf(
                genre("shoegaze", "Shoegaze", albums[0], albums[1]),
                genre("rock", "Rock", albums[0]),
                genre("idm", "IDM", albums[1]),
                genre("misc", "Misc", albums[0]),
                genre("vibes", "Vibes", albums[0]),
            )

        val usual = groups(genres, emptyList())
        assertEquals(listOf("Rock", "Electronic"), usual.families.map { it.name })
        assertEquals(listOf("Shoegaze", "Rock"), usual.families[0].genres.map { it.name })
        assertEquals("each album once", albums, usual.families[0].albums)
        assertEquals(listOf("Misc", "Vibes"), usual.unsorted.map { it.name })

        val choices =
            listOf(
                GenreChoice("shoegaze", "pop"),
                GenreChoice("misc", "electronic"),
                GenreChoice("vibes", "vibes"),
            )
        val chosen = groups(genres, choices)
        assertEquals(
            mapOf(
                "Pop" to listOf("Shoegaze"),
                "Electronic" to listOf("IDM", "Misc"),
                "Rock" to listOf("Rock"),
                "Vibes" to listOf("Vibes"),
            ),
            chosen.families.associate { family -> family.name to family.genres.map { it.name } },
        )
        assertEquals(emptyList<Genre>(), chosen.unsorted)
    }
}
