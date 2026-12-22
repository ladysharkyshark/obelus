package io.github.ladysharkyshark.obelus.library

/** An album artist. A joint credit such as "A & B" can also be one. */
data class Artist(
    val key: String,
    val name: String,
    val sortName: String,
    /** Oldest first. */
    val albums: List<Album>,
)

/**
 * Puts together the artists of all [albums]. Joint albums are listed [separately] under each of
 * their [members], as far as all of those have a name: in the tags of the album, of another one, or
 * in [songArtists]. Otherwise, they are listed under the joint name.
 */
fun artists(
    albums: List<Album>,
    members: List<AlbumArtist>,
    songArtists: List<ArtistName>,
    separately: Boolean,
): List<Artist> {
    val membersOf = if (separately) members.groupBy { it.albumFolder } else emptyMap()
    val names = HashMap<String, String>()
    for (artist in songArtists) names[artist.key] = artist.name
    for (member in members) if (member.name != null) names[member.key] = member.name
    for (album in albums) if (album.folder !in membersOf) names[album.artistKey] = album.artist

    class Credit(val key: String, val name: String, val sortName: String, val album: Album)
    return albums
        .flatMap { album ->
            val credits =
                membersOf[album.folder].orEmpty().map { member ->
                    val name = member.name ?: names[member.key]
                    name?.let { Credit(member.key, it, member.sortName ?: it, album) }
                }
            if (credits.isEmpty() || null in credits) {
                listOf(Credit(album.artistKey, album.artist, album.artistSort, album))
            } else {
                credits.filterNotNull()
            }
        }
        .groupBy { it.key }
        .map { (key, credits) ->
            val name = credits.maxBy { it.album.date }.name
            Artist(
                key = key,
                name = name,
                // Not every album has the tag with the sort name.
                sortName = credits.map { it.sortName }.find { it != name } ?: name,
                albums = credits.map { it.album }.distinct().sortedBy { it.date },
            )
        }
}

/** Those who were listened to the longest. */
fun topArtists(artists: List<Artist>, times: List<AlbumTotal>, limit: Int): List<ListeningTime> {
    val byFolder = times.associate { it.folder to it.listenedMs }
    return artists
        .map { artist ->
            ListeningTime(
                key = artist.key,
                name = artist.name,
                artwork = artist.albums.firstNotNullOfOrNull { it.artwork },
                listenedMs = artist.albums.sumOf { byFolder[it.folder] ?: 0 },
            )
        }
        .filter { it.listenedMs > 0 }
        .sortedByDescending { it.listenedMs }
        .take(limit)
}
