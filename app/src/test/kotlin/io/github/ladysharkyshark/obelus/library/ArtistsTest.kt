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

    private val untagged = album("the a", "name:the a", "2010")

    @Test
    fun aMissingIdDoesNotSplitAnArtist() {
        val artists = artists(listOf(untagged, alone), emptyList(), emptyList(), separately = true)
        assertEquals(listOf("1"), artists.map { it.key })
        assertEquals(listOf("2001", "2010"), artists.single().albums.map { it.date })
    }

    @Test
    fun aSongCanTellTheIdOfAnAlbumArtist() {
        val guest = listOf(ArtistName("1", "The A"))
        val artists = artists(listOf(untagged), emptyList(), guest, separately = true)
        assertEquals(listOf("1"), artists.map { it.key })
    }

    @Test
    fun differentIdsWithTheSameNameStaySeparate() {
        val namesake = album("The A", "9", "2003")
        val artists =
            artists(listOf(alone, namesake, untagged), emptyList(), emptyList(), separately = true)
        assertEquals(setOf("1", "9", "name:the a"), artists.map { it.key }.toSet())
    }

    @Test
    fun albumArtistsGoBeforeGuestsOfTheSameName() {
        val guest = listOf(ArtistName("9", "The A"))
        val artists = artists(listOf(alone, untagged), emptyList(), guest, separately = true)
        assertEquals(listOf("1"), artists.map { it.key })
    }

    @Test
    fun jointAlbumsWithoutIdsAreListedLikeThoseWithThem() {
        val other = album("A & B", "name:a & b", "2007")
        val names = listOf(ArtistName("2", "B"))
        val artists = artists(listOf(joint, alone, other), unnamed, names, separately = true)
        assertEquals(
            mapOf("The A" to listOf("2001", "2005", "2007"), "B" to listOf("2005", "2007")),
            artists.dates(),
        )
    }

    @Test
    fun findsEveryKeyOfAnArtistFromAnyOfThem() {
        val keys = ArtistKeys(listOf(alone, untagged), emptyList(), emptyList())
        assertEquals(listOf("1", "name:the a"), keys.all("name:the a"))
        assertEquals(listOf("1", "name:the a"), keys.all("1"))
        assertEquals(listOf("name:x"), keys.all("name:x"))
    }
}
