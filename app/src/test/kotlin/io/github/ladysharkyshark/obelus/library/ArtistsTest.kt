package io.github.ladysharkyshark.obelus.library

import org.junit.Assert.assertEquals
import org.junit.Test

class ArtistsTest {
    private fun album(artist: String, key: String, date: String, sort: String = artist) =
        Album(
            folder = "$artist $date",
            fingerprint = 0,
            title = "Title",
            artist = artist,
            artistKey = key,
            artistSort = sort,
            date = date,
            artwork = null,
            songCount = 1,
            durationMs = 0,
            addedAt = 0,
            releaseId = null,
            releaseGroupId = null,
        )

    private val joint = album("A & B", "1+2", "2005")
    private val alone = album("The A", "1", "2001", sort = "A, The")

    /** What the scanner finds if there are IDs, but only one name for both. */
    private val unnamed =
        listOf("1", "2").mapIndexed { i, key -> AlbumArtist(joint.folder, i, key, null, null) }

    private fun List<Artist>.dates() = associate { artist -> artist.name to artist.albums.map { it.date } }

    @Test
    fun listsJointAlbumsUnderEachArtist() {
        val artists =
            artists(listOf(joint, alone), unnamed, listOf(ArtistName("2", "B")), separately = true)
        assertEquals(mapOf("The A" to listOf("2001", "2005"), "B" to listOf("2005")), artists.dates())
        assertEquals("A, The", artists.first { it.key == "1" }.sortName)
    }

    @Test
    fun keepsTheJointNameIfSomeoneIsUnknown() {
        val artists = artists(listOf(joint, alone), unnamed, emptyList(), separately = true)
        assertEquals(mapOf("A & B" to listOf("2005"), "The A" to listOf("2001")), artists.dates())
    }

    @Test
    fun keepsTheJointNameIfAskedTo() {
        val named = unnamed.map { it.copy(name = it.key) }
        val artists = artists(listOf(joint, alone), named, emptyList(), separately = false)
        assertEquals(mapOf("A & B" to listOf("2005"), "The A" to listOf("2001")), artists.dates())
    }

    @Test
    fun countsJointAlbumsForEachArtist() {
        val artists =
            artists(listOf(joint, alone), unnamed, listOf(ArtistName("2", "B")), separately = true)
        val times = listOf(AlbumTotal(joint.folder, 10), AlbumTotal(alone.folder, 5))
        assertEquals(
            listOf("The A" to 15L, "B" to 10L),
            topArtists(artists, times, limit = 5).map { it.name to it.listenedMs },
        )
    }
}
