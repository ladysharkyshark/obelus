package io.github.ladysharkyshark.obelus.ui

import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.performScrollToNode
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.ladysharkyshark.obelus.R
import io.github.ladysharkyshark.obelus.library.ScannedAlbum
import io.github.ladysharkyshark.obelus.library.SongArtist
import kotlinx.coroutines.flow.first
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
}
