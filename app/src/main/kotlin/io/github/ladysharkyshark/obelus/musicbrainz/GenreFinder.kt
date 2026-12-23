package io.github.ladysharkyshark.obelus.musicbrainz

import io.github.ladysharkyshark.obelus.core.knownGenre
import io.github.ladysharkyshark.obelus.library.FoundGenre
import io.github.ladysharkyshark.obelus.library.GenreDao
import io.github.ladysharkyshark.obelus.library.GenreLookup
import java.io.IOException
import java.util.UUID
import kotlin.time.Duration
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first

/** More would only be opinions of single people. */
private const val GENRES_PER_ALBUM = 5

/** Albums without an answer get another chance after this, as people keep adding genres. */
private val PATIENCE = 90.days

/** How often to ask a busy server the same thing. The waits between add up to a minute. */
private const val TRIES = 6

/** Its genres say nothing about any album. */
private const val VARIOUS_ARTISTS = "89ad4ac3-39f7-470e-963a-56509c546377"

/**
 * Looks up the genres of albums that have none in their tags. [isAllowed] is asked every time. After
 * [firstWait] a busy server is asked again, and then after twice as long each time.
 */
class GenreFinder(
    private val dao: GenreDao,
    private val musicBrainz: MusicBrainz,
    private val isAllowed: Flow<Boolean>,
    private val firstWait: Duration = 2.seconds,
) {
    /** Throws an [IOException] if MusicBrainz can't be reached. What it said so far is kept. */
    suspend fun findMissing(now: Long = System.currentTimeMillis()) {
        val albums = dao.toLookUp(before = now - PATIENCE.inWholeMilliseconds)
        for (group in albums.chunked(MusicBrainz.MAX_IDS)) {
            val ids = group.map { it.albumId }
            val ofAlbums = genresOfAlbums(ids, ask { releaseGroups(ids) } ?: return)

            // Few people tag albums. Many more tag artists.
            val artists =
                group
                    .filter { it.albumId !in ofAlbums && it.artistKey != VARIOUS_ARTISTS }
                    .map { it.artistKey }
                    .filter { isId(it) }
                    .distinct()
            val ofArtists =
                if (artists.isEmpty()) emptyMap()
                else (ask { artists(artists) } ?: return).associate { it.id to it.genres() }

            dao.store(
                group.map { GenreLookup(it.albumId, now) },
                group.flatMap { album ->
                    val genres = ofAlbums[album.albumId] ?: ofArtists[album.artistKey].orEmpty()
                    genres.map { FoundGenre(album.albumId, it.key, it.name, it.votes) }
                },
            )
        }
    }

    /** Null if asking isn't allowed, or no longer. */
    private suspend fun ask(request: suspend MusicBrainz.() -> List<Tagged>): List<Tagged>? {
        var wait = firstWait
        repeat(TRIES - 1) {
            if (!isAllowed.first()) return null
            try {
                return musicBrainz.request()
            } catch (_: ServerBusyException) {
                delay(wait)
                wait *= 2
            }
        }
        return if (isAllowed.first()) musicBrainz.request() else null
    }
}

/** By the ID that was asked for. Leaves out albums without genres. */
private fun genresOfAlbums(ids: List<String>, found: List<Tagged>): Map<String, List<Votes>> =
    buildMap {
        for (album in found) {
            val genres = album.genres().ifEmpty { null } ?: continue
            for (id in album.releases.map { it.id } + album.id) if (id in ids) put(id, genres)
        }
    }

private class Votes(val key: String, val name: String, val votes: Int)

private fun Tagged.genres(): List<Votes> =
    tags
        // People can also vote against a tag.
        .filter { it.count > 0 }
        .mapNotNull { tag -> knownGenre(tag.name)?.let { Votes(it.key, it.name, tag.count) } }
        .sortedByDescending { it.votes }
        .distinctBy { it.key }
        .take(GENRES_PER_ALBUM)

/** Artists without a MusicBrainz ID have a key made of their name, and joint ones several IDs. */
internal fun isId(key: String) = key.length == 36 && runCatching { UUID.fromString(key) }.isSuccess
