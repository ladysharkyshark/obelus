package io.github.ladysharkyshark.obelus.library

import java.text.Normalizer
import java.util.Locale

/** An album artist. A joint credit such as "A & B" can also be one. */
data class Artist(
    val key: String,
    val name: String,
    /** From the tags, such as "Beatles, The", or else the name. */
    val sortName: String,
    /** Oldest first. */
    val albums: List<Album>,
    /** Decides the place in every list: one of the names above. */
    val filedUnder: String = name,
)

/** Every album once, in the order of the artists. */
fun List<Artist>.albumsInOrder(): List<Album> =
    sortedWith(compareBy(nameOrder()) { it.filedUnder }).flatMap { it.albums }.distinct()

/**
 * Tells which keys mean the same artist. Files without a MusicBrainz ID only have a key made of the
 * name, and belong to the artist with an ID who has that name. If several artists do, there is no
 * telling whom they belong to, so they stay by themselves. Album artists go before other performers.
 */
class ArtistKeys(albums: List<Album>, members: List<AlbumArtist>, songArtists: List<ArtistName>) {
    private val same: Map<String, String>

    init {
        val albumArtists =
            albums.map { ArtistName(it.artistKey, it.artist) } +
                members.mapNotNull { member -> member.name?.let { ArtistName(member.key, it) } }
        val ofAlbums = idsByName(albumArtists)
        val ofSongs = idsByName(songArtists)
        same =
            (albumArtists + songArtists)
                .filter { it.key.startsWith(NAME) }
                .distinctBy { it.key }
                .mapNotNull { artist ->
                    val name = spelling(artist.name)
                    val id = (ofAlbums[name] ?: ofSongs[name])?.singleOrNull()
                    id?.let { artist.key to it }
                }
                .toMap()
    }

    private val others = same.entries.groupBy({ it.value }, { it.key })

    /** The key that the artist is listed under. */
    fun main(key: String) = same[key] ?: key

    /** Every key of the artist. */
    fun all(key: String): List<String> = main(key).let { listOf(it) + others[it].orEmpty() }

    private fun idsByName(artists: List<ArtistName>): Map<String, Set<String>> =
        artists
            .filterNot { it.key.startsWith(NAME) }
            .groupBy({ spelling(it.name) }, { it.key })
            .mapValues { it.value.toSet() }

    private companion object {
        /** What keys without an ID start with, see `names.rs`. */
        const val NAME = "name:"

        fun spelling(name: String) =
            Normalizer.normalize(name, Normalizer.Form.NFC).lowercase(Locale.ROOT)
    }
}

/**
 * Puts together the artists of all [albums]. Joint albums are listed [separately] under each of
 * their [members], as far as all of those have a name: in the tags of the album, of another one, or
 * in [songArtists]. Otherwise, they are listed under the joint name.
 * Songs and albums without MusicBrainz IDs are matched by [ArtistKeys].
 * With [sortNames], artists are filed under the sort name from the tags.
 */
fun artists(
    albums: List<Album>,
    members: List<AlbumArtist>,
    songArtists: List<ArtistName>,
    separately: Boolean,
    sortNames: Boolean = false,
): List<Artist> {
    val keys = ArtistKeys(albums, members, songArtists)
    val membersOf =
        if (separately) members.groupBy { it.albumFolder }.toMutableMap() else mutableMapOf()
    // Albums without IDs only have the joint name. Another album can tell who that is.
    val membersOfJoint =
        albums.mapNotNull { album -> membersOf[album.folder]?.let { album.artistKey to it } }.toMap()
    for (album in albums) {
        membersOfJoint[keys.main(album.artistKey)]?.let { membersOf.putIfAbsent(album.folder, it) }
    }
    val names = HashMap<String, String>()
    for (artist in songArtists) names.putIfAbsent(artist.key, artist.name)
    for (member in members) if (member.name != null) names[member.key] = member.name
    for (album in albums) if (album.folder !in membersOf) names[album.artistKey] = album.artist

    class Credit(val key: String, val name: String, val sortName: String, val album: Album)
    return albums
        .flatMap { album ->
            val credits =
                membersOf[album.folder].orEmpty().map { member ->
                    val name = member.name ?: names[member.key]
                    name?.let { Credit(keys.main(member.key), it, member.sortName ?: it, album) }
                }
            if (credits.isEmpty() || null in credits) {
                listOf(Credit(keys.main(album.artistKey), album.artist, album.artistSort, album))
            } else {
                credits.filterNotNull()
            }
        }
        .groupBy { it.key }
        .map { (key, credits) ->
            val name = credits.maxBy { it.album.date }.name
            // Not every album has the tag with the sort name.
            val sortName = credits.map { it.sortName }.find { it != name } ?: name
            Artist(
                key = key,
                name = name,
                sortName = sortName,
                albums = credits.map { it.album }.distinct().sortedBy { it.date },
                filedUnder = if (sortNames) sortName else name,
            )
        }
}
