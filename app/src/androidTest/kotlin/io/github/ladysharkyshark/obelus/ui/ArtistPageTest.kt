package io.github.ladysharkyshark.obelus.ui

import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performScrollToNode
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.ladysharkyshark.obelus.R
import io.github.ladysharkyshark.obelus.library.Popularity
import io.github.ladysharkyshark.obelus.library.ScannedAlbum
import io.github.ladysharkyshark.obelus.library.SongArtist
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ArtistPageTest : AppTest() {
    /** The files of the test library have no IDs, so this gives one to some of them. */
    @Test
    fun showsAlbumsAndSongsWithAndWithoutTheIdOfTheArtist() {
        val id = "00000000-0000-4000-8000-000000000001"
        val name = "Artist 10"
        val library = app.database.library()
        val (other, guest, guestWithoutId) =
            (11..13).map { number -> app.albums.value!!.single { it.title == "Album $number" } }
        try {
            onMain {
                val songs = library.songsOfAlbum(other.folder).first()
                val changed = other.copy(artist = name, artistKey = id)
                val none = emptyList<Nothing>()
                library.store(listOf(ScannedAlbum(changed, songs, none, none, none, none)))
                library.insertArtists(
                    listOf(guest to id, guestWithoutId to "name:artist 10").map { (album, key) ->
                        SongArtist(library.songsOfAlbum(album.folder).first().single().path, key, name)
                    }
                )
            }
            eventually("the artist is there once") {
                app.artists.value!!.filter { it.name == name }.map { it.albums.size } == listOf(2)
            }
            compose.onNode(hasScrollToIndexAction()).performScrollToNode(album("Album 10"))
            tapText(name)
            waitForText(string(R.string.appears_on))
            for (title in listOf("Album 10", "Album 11", "Song 12", "Song 13")) waitForText(title)
        } finally {
            // The next scan reads them again.
            onMain { library.deleteAlbums(listOf(other, guest, guestWithoutId).map { it.folder }) }
        }
    }

    @Test
    fun listsEpsAndSinglesApartFromAlbums() {
        val name = "Artist 10"
        val library = app.database.library()
        val (single, album, ep) =
            (10..12).map { number -> app.albums.value!!.single { it.title == "Album $number" } }
        try {
            onMain {
                val changed =
                    listOf(
                        single.copy(releaseTypes = "single; remix"),
                        album.copy(artist = name, artistKey = single.artistKey, releaseTypes = "album"),
                        ep.copy(artist = name, artistKey = single.artistKey, releaseTypes = "ep; live"),
                    )
                val none = emptyList<Nothing>()
                library.store(
                    changed.map {
                        val songs = library.songsOfAlbum(it.folder).first()
                        ScannedAlbum(it, songs, none, none, none, none)
                    }
                )
            }
            val count = "1 album \u00b7 1 EP \u00b7 1 single"
            eventually("all belong to the artist") {
                app.artists.value!!.find { it.name == name }?.albums?.size == 3
            }
            compose.onNode(hasScrollToIndexAction()).performScrollToNode(album("Album 10"))
            waitForText(count)
            tapText(name)
            waitForText(string(R.string.eps))
            // Leaves the others on the screen as well.
            compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasText("Album 10"))
            val tops =
                listOf(
                    string(R.string.albums),
                    "Album 11",
                    string(R.string.eps),
                    "Album 12",
                    string(R.string.singles),
                    "Album 10",
                ).map {
                    compose.onAllNodesWithText(it).onFirst().fetchSemanticsNode().positionInRoot.y
                }
            assertEquals("each is below its heading", tops.sorted().distinct(), tops)
        } finally {
            // The next scan reads them again.
            onMain { library.deleteAlbums(listOf(single, album, ep).map { it.folder }) }
        }
    }

    @Test
    fun showsPopularSongsUnlessSwitchedOff() {
        val folder = app.albums.value!!.single { it.title == shortAlbum.title }.folder
        val title = string(R.string.popular_on_listenbrainz)
        val library = app.database.library()
        try {
            onMain {
                val before = library.songsOfAlbum(folder).first()
                val songs = before.map { it.copy(recordingId = "recording ${it.title}") }
                val album = app.albums.value!!.single { it.folder == folder }
                val artists = songs.map { SongArtist(it.path, album.artistKey, album.artist) }
                val none = emptyList<Nothing>()
                library.store(listOf(ScannedAlbum(album, songs, none, artists, none, none)))
                app.database
                    .popularity()
                    .store(
                        listOf(
                            Popularity("recording Bravo", 1_400_000, checkedAt = 0),
                            Popularity("recording Alpha", 1, checkedAt = 0),
                        )
                    )
            }
            compose.onNode(hasScrollToIndexAction()).performScrollToNode(album(shortAlbum.title))
            tapText(shortAlbum.artist)
            waitForText(title)
            waitForText("1.4M listens")
            waitForText("1 listen")
            tapText("Bravo")
            eventuallyEquals("the popular songs play in their order", listOf("Bravo", "Alpha")) {
                onMain {
                    List(player.mediaItemCount) {
                        player.getMediaItemAt(it).mediaMetadata.title.toString()
                    }
                }
            }

            runBlocking { app.settings.popularSongs.set(false) }
            eventually("no popular songs") { !isShown(title) }
        } finally {
            onMain { library.deleteAlbums(listOf(folder)) }
        }
    }
}
