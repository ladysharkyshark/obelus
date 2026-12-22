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

    private fun artists(albums: List<Album>, sortNames: Boolean = false) =
        artists(albums, emptyList(), emptyList(), separately = true, sortNames)

    private fun sections(albums: List<Album>, order: LibraryOrder, sortNames: Boolean = false) =
        sections(albums, artists(albums, sortNames), order)

    @Test
    fun filesArtistsUnderTheirNameOrSortName() {
        val albums =
            listOf(
                album("Zed"),
                album("The Arc", sort = "Arc, The"),
                album("†††"),
                album("Jo Hall", "2019", sort = "Hall, Jo"),
                album("Élan"),
                album("Jo Hall", "2023"),
            )
        fun labels(sortNames: Boolean) =
            sections(albums, LibraryOrder.Artist, sortNames).map { it.title to it.label }
        assertEquals(
            listOf("†††" to "#", "Élan" to "E", "Jo Hall" to "J", "The Arc" to "T", "Zed" to "Z"),
            labels(sortNames = false),
        )
        assertEquals(
            listOf("†††" to "#", "The Arc" to "A", "Élan" to "E", "Jo Hall" to "H", "Zed" to "Z"),
            labels(sortNames = true),
        )
    }

    @Test
    fun listsAlbumsInTheOrderOfTheirArtists() {
        val albums = listOf(album("Zed"), album("Jo Hall", sort = "Hall, Jo"), album("Ida"))
        fun order(sortNames: Boolean) =
            artists(albums, sortNames).albumsInOrder().map { it.artist }
        assertEquals(listOf("Ida", "Jo Hall", "Zed"), order(sortNames = false))
        assertEquals(listOf("Jo Hall", "Ida", "Zed"), order(sortNames = true))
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
        assertEquals("K", sections(albums, LibraryOrder.Artist, sortNames = true).single().label)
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

        val usual = groups(genres, emptyList(), albums)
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
        val chosen = groups(genres, choices, albums)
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
