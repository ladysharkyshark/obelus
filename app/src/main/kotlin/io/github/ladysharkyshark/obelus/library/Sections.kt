package io.github.ladysharkyshark.obelus.library

import android.icu.text.AlphabeticIndex
import android.icu.text.Collator
import io.github.ladysharkyshark.obelus.LibraryOrder
import java.time.Instant
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Albums below one heading of the start page. */
data class Section(
    val key: String,
    val title: String,
    /** What the bar at the edge shows for it. */
    val label: String,
    val albums: List<Album>,
    /** The album artist, if that is what the heading names. */
    val artistKey: String? = null,
)

fun sections(albums: List<Album>, order: LibraryOrder): List<Section> =
    when (order) {
        LibraryOrder.Artist -> byArtist(albums)
        LibraryOrder.Year ->
            albums
                .sortedWith(compareByDescending(Album::date).thenBy(Album::title))
                .groupBy { it.year }
                .map { (year, albums) -> Section(year, year, year.takeLast(2).asYear(), albums) }
        LibraryOrder.Added -> {
            val zone = ZoneId.systemDefault()
            val title = DateTimeFormatter.ofPattern("LLLL yyyy")
            val label = DateTimeFormatter.ofPattern("LLL")
            albums
                .sortedByDescending { it.addedAt }
                .groupBy { YearMonth.from(Instant.ofEpochMilli(it.addedAt).atZone(zone)) }
                .map { (month, albums) ->
                    Section("$month", month.format(title), month.format(label), albums)
                }
        }
    }

private fun String.asYear() = if (isEmpty()) "?" else "\u2019$this"

private fun byArtist(albums: List<Album>): List<Section> {
    val collator = Collator.getInstance(Locale.getDefault())
    val alphabet = AlphabeticIndex<Unit>(Locale.getDefault()).buildImmutableIndex()
    return albums
        .groupBy { it.artistKey }
        .map { (key, albums) ->
            val newest = albums.maxBy { it.date }
            val sortName = newest.artistSort
            sortName to
                Section(
                    key = key,
                    title = newest.artist,
                    label = indexLabel(sortName, alphabet),
                    albums = albums.sortedWith(compareBy(Album::date, Album::title)),
                    artistKey = key,
                )
        }
        .sortedWith { (a, sectionA), (b, sectionB) ->
            // Names that start with a symbol or digit share one label, so they stay together.
            compareValues(sectionB.label == "#", sectionA.label == "#").takeIf { it != 0 }
                ?: collator.compare(a, b)
        }
        .map { it.second }
}

/** The letter to file a name under. Scripts outside of the phone's language use their own. */
private fun indexLabel(name: String, alphabet: AlphabeticIndex.ImmutableIndex<Unit>): String {
    val first = name.trimStart().takeIf { it.isNotEmpty() }?.codePointAt(0) ?: return "#"
    if (!Character.isLetter(first)) return "#"
    val bucket = alphabet.getBucket(alphabet.getBucketIndex(name))
    return if (bucket.labelType == AlphabeticIndex.Bucket.LabelType.NORMAL) bucket.label
    else String(Character.toChars(first))
}

data class Genre(val key: String, val name: String, val albums: List<Album>)

/** Merges the spellings of each genre. The most common genres come first. */
fun genres(rows: List<GenreAlbum>, albums: List<Album>): List<Genre> {
    val byFolder = albums.associateBy { it.folder }
    return rows
        .groupBy { it.key }
        .map { (key, rows) ->
            val spellings = rows.groupBy { it.name }.mapValues { (_, uses) -> uses.sumOf { it.songs } }
            Genre(
                key = key,
                name = spellings.maxBy { it.value }.key,
                albums =
                    rows
                        .mapNotNull { byFolder[it.albumFolder] }
                        .distinct()
                        .sortedWith(compareBy(Album::artistSort, Album::date)),
            )
        }
        .filter { it.albums.isNotEmpty() }
        .sortedWith(compareByDescending<Genre> { it.albums.size }.thenBy { it.name })
}
