package io.github.ladysharkyshark.obelus.library

import java.text.Normalizer
import java.util.Locale

/** A song, reduced to what a search looks at. */
data class SearchableSong(
    val path: String,
    val title: String,
    val album: String,
    /** Everyone credited for the song or its album, including names for sorting. */
    val people: String,
)

data class SearchResults(
    val artists: List<Artist>,
    val albums: List<Album>,
    /** The paths of the songs. */
    val songs: List<String>,
)

/** Songs beyond this are left out, because nobody scrolls that far. */
private const val MAX_SONGS = 100

/** Prepares the names of a library once, so that searching it can follow every key press. */
class SearchIndex(
    artists: List<Artist>,
    albums: List<Album>,
    songs: List<SearchableSong>,
    /** The order of equally good matches. */
    names: Comparator<String>,
) {
    private class Entry<T>(val item: T, name: String, more: String, val year: String = "") {
        val name = searchable(name)
        val all = "${this.name} ${searchable(more)}"
    }

    private val artists =
        artists.sortedWith(compareBy(names) { it.filedUnder }).map { artist ->
            // All spellings, except that joint albums are not a spelling of either artist.
            val spellings =
                artist.albums
                    .filter { it.artistKey == artist.key }
                    .flatMap { listOf(it.artist, it.artistSort) }
            Entry(artist, (listOf(artist.name, artist.sortName) + spellings).distinct().joinToString(" "), "")
        }
    private val albums =
        albums.sortedWith(compareBy(names) { it.title }).map {
            Entry(it, it.title, "${it.artist} ${it.artistSort}", it.year)
        }
    private val songs =
        songs.sortedWith(compareBy(names) { it.title }).map { Entry(it.path, it.title, "${it.album} ${it.people}") }

    /**
     * Finds what contains every word of [query], in any order and also inside of words. Albums are
     * also found by their year, but only by all of it, or a single digit would find most of them.
     */
    fun search(query: String): SearchResults {
        val text = searchable(query)
        return SearchResults(
            artists = find(artists, text),
            albums = find(albums, text),
            songs = find(songs, text).take(MAX_SONGS),
        )
    }

    /** Names that start with the whole [query] come first, then ones that contain it. */
    private fun <T> find(entries: List<Entry<T>>, query: String): List<T> {
        val words = query.split(' ').filter { it.isNotEmpty() }
        if (words.isEmpty()) return emptyList()
        return entries
            .filter { entry -> words.all { it in entry.all || it == entry.year } }
            .sortedBy {
                when {
                    it.name.startsWith(query) -> 0
                    query in it.name -> 1
                    else -> 2
                }
            }
            .map { it.item }
    }
}

private val accents = Regex("""\p{M}+""")
private val leftOut = Regex("""['’‘.]""")
private val spaces = Regex("""[\p{Pd}\s]+""")

/**
 * Makes "Björk", "R.E.M." and "Hip‐Hop" match "bjork", "rem" and "hip hop". Names that consist only
 * of such punctuation keep it.
 */
internal fun searchable(text: String): String {
    val plain =
        Normalizer.normalize(text, Normalizer.Form.NFKD)
            .replace(accents, "")
            .lowercase(Locale.ROOT)
    return plain.replace(leftOut, "").replace(spaces, " ").trim().ifEmpty { plain.trim() }
}
