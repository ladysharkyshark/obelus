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
    /** The albums of each artist, newest first. */
    val artists: List<List<Album>>,
    val albums: List<Album>,
    /** The paths of the songs. */
    val songs: List<String>,
)

/** Songs beyond this are left out, because nobody scrolls that far. */
private const val MAX_SONGS = 100

/** Prepares the names of a library once, so that searching it can follow every key press. */
class SearchIndex(albums: List<Album>, songs: List<SearchableSong>) {
    private class Entry<T>(val item: T, val name: String, val all: String)

    private val artists =
        albums
            .groupBy { it.artistKey }
            .map { (_, albums) ->
                val names = albums.flatMap { listOf(it.artist, it.artistSort) }.distinct()
                val name = searchable(*names.toTypedArray())
                Entry(albums.sortedByDescending { it.date }, name, name)
            }
    private val albums =
        albums.map {
            Entry(it, searchable(it.title), searchable(it.title, it.artist, it.artistSort))
        }
    private val songs =
        songs.map {
            Entry(it.path, searchable(it.title), searchable(it.title, it.album, it.people))
        }

    /** Finds what contains every word of [query], in any order and also inside of words. */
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
            .filter { entry -> words.all { it in entry.all } }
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
private fun searchable(vararg names: String) =
    names.joinToString(" ") { name ->
        val plain =
            Normalizer.normalize(name, Normalizer.Form.NFKD)
                .replace(accents, "")
                .lowercase(Locale.ROOT)
        plain.replace(leftOut, "").replace(spaces, " ").trim().ifEmpty { plain.trim() }
    }
