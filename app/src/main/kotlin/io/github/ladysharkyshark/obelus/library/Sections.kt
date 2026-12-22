package io.github.ladysharkyshark.obelus.library

import android.icu.text.AlphabeticIndex
import android.icu.text.Collator
import android.icu.text.RuleBasedCollator
import android.icu.util.ULocale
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

/**
 * Compares names the way people look them up, by the rules of the phone's language: "Élan" is next
 * to "elan", and "2" comes before "10". Can't be shared between threads.
 */
fun nameOrder(): Comparator<String> {
    val collator = Collator.getInstance(Locale.getDefault())
    (collator as? RuleBasedCollator)?.numericCollation = true
    return Comparator(collator::compare)
}

fun sections(albums: List<Album>, order: LibraryOrder): List<Section> =
    when (order) {
        LibraryOrder.Artist -> byArtist(albums)
        LibraryOrder.Year ->
            albums
                .sortedWith(compareByDescending(Album::date).thenBy(nameOrder(), Album::title))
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
    val names = nameOrder()
    val alphabet =
        AlphabeticIndex<Unit>(Locale.getDefault())
            .addLabels(*otherAlphabets)
            // Above this number, it would leave out letters of every alphabet.
            .setMaxLabelCount(1000)
            .buildImmutableIndex()
    return albums
        .groupBy { it.artistKey }
        .map { (key, albums) ->
            val newest = albums.maxBy { it.date }
            // Not every album has the tag with the sort name.
            val sortName = albums.map { it.artistSort }.find { it != newest.artist } ?: newest.artist
            sortName to
                Section(
                    key = key,
                    title = newest.artist,
                    label = indexLabel(sortName, alphabet),
                    albums = albums.sortedWith(compareBy<Album> { it.date }.thenBy(names, Album::title)),
                    artistKey = key,
                )
        }
        .sortedWith { (a, sectionA), (b, sectionB) ->
            // Names that start with a symbol or digit share one label, so they stay together.
            compareValues(sectionB.label == "#", sectionA.label == "#").takeIf { it != 0 }
                ?: names.compare(a, b)
        }
        .map { it.second }
}

/** Those that have a reasonable number of letters. The phone's own alphabet comes on top. */
private val otherAlphabets =
    listOf("el", "ru", "uk", "ka", "hy", "he", "ar", "hi", "th", "ko", "ja")
        .map { ULocale(it) }
        .toTypedArray()

/** The letter to file a name under. All Chinese characters share one label. */
private fun indexLabel(name: String, alphabet: AlphabeticIndex.ImmutableIndex<Unit>): String {
    val first = name.trimStart().takeIf { it.isNotEmpty() }?.codePointAt(0) ?: return "#"
    if (!Character.isLetter(first)) return "#"
    val bucket = alphabet.getBucket(alphabet.getBucketIndex(name))
    return if (bucket.labelType == AlphabeticIndex.Bucket.LabelType.NORMAL) bucket.label
    else bucket.label.ifEmpty { "\u2026" }
}

data class Genre(val key: String, val name: String, val albums: List<Album>)

/** Merges the spellings of each genre. The most common genres come first. */
fun genres(rows: List<GenreAlbum>, albums: List<Album>): List<Genre> {
    val byFolder = albums.associateBy { it.folder }
    val names = nameOrder()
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
                        .sortedWith(compareBy(names, Album::artistSort).thenBy(Album::date)),
            )
        }
        .filter { it.albums.isNotEmpty() }
        .sortedWith(compareByDescending<Genre> { it.albums.size }.thenBy(names, Genre::name))
}
