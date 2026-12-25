package io.github.ladysharkyshark.obelus.sharing

import io.github.ladysharkyshark.obelus.Log
import io.github.ladysharkyshark.obelus.library.Album
import io.github.ladysharkyshark.obelus.library.Song
import io.github.ladysharkyshark.obelus.musicbrainz.Link
import io.github.ladysharkyshark.obelus.musicbrainz.Linked
import io.github.ladysharkyshark.obelus.musicbrainz.MusicBrainz
import io.github.ladysharkyshark.obelus.musicbrainz.ServerBusyException
import io.github.ladysharkyshark.obelus.musicbrainz.isId
import java.io.File
import java.io.IOException
import kotlin.time.Duration
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerializationException
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** People keep adding links, so answers are only used for this long. */
private val FRESH = 30.days

/** How often to ask a busy server. Someone is waiting for the answer. */
private const val TRIES = 4

/** How many codes to try at Deezer and Apple. Popular albums have dozens, one for each edition. */
private const val CODES = 3

typealias Links = Map<StreamingService, String>

/** The [codes] are the barcodes of an album, or the ISRCs of a song. */
@Serializable
private data class Answer(val links: Links = emptyMap(), val codes: List<String> = emptyList())

/**
 * Looks up where something can be streamed: on MusicBrainz, and then at Deezer and Apple if it has no
 * link to them. Answers are kept in [folder], which Android may empty at any time. Every server is only
 * asked while its flow says that it may be. After [firstWait] a busy MusicBrainz is asked again, and
 * then after twice as long each time.
 */
class LinkFinder(
    private val musicBrainz: MusicBrainz,
    private val catalogs: Catalogs,
    private val mayAskMusicBrainz: Flow<Boolean>,
    private val mayAskDeezer: Flow<Boolean>,
    private val mayAskApple: Flow<Boolean>,
    private val folder: File,
    private val firstWait: Duration = 1.seconds,
) {
    /**
     * Emits all links that are known so far, whenever there are more. Throws an [IOException] if
     * MusicBrainz can't be reached.
     */
    fun ofSong(song: Song, album: Album?): Flow<Links> = flow {
        val id = song.recordingId?.takeIf(::isId) ?: return@flow
        val answer = askAbout(id) { listOf(recordingWithLinks(id)) } ?: return@flow
        emit(answer.links)
        val deezer =
            answer.linkTo(StreamingService.Deezer, id, mayAskDeezer, catalogs::deezerSong)
        if (deezer != null) emit(answer.links + deezer)
        // Apple only knows the codes of albums.
        if (album == null || StreamingService.AppleMusic in answer.links) return@flow
        if (!mayAskApple.first()) return@flow
        val codes = askAbout(album)?.codes ?: return@flow
        val apple =
            answer.copy(codes = codes).linkTo(StreamingService.AppleMusic, id, mayAskApple) {
                catalogs.appleSong(it, album, song)
            }
        if (apple != null) emit(answer.links + deezer.orEmpty() + apple)
    }

    /** Like [ofSong]. */
    fun ofAlbum(album: Album): Flow<Links> = flow {
        val answer = askAbout(album) ?: return@flow
        emit(answer.links)
        val id = album.releaseGroupId ?: album.releaseId!!
        val deezer =
            answer.linkTo(StreamingService.Deezer, id, mayAskDeezer, catalogs::deezerAlbum)
        if (deezer != null) emit(answer.links + deezer)
        val apple =
            answer.linkTo(StreamingService.AppleMusic, id, mayAskApple) {
                catalogs.appleAlbum(it, album)
            }
        if (apple != null) emit(answer.links + deezer.orEmpty() + apple)
    }

    /**
     * Few releases have links of their own, but nearly every album has one with links. Those of the
     * release that this is go first.
     */
    private suspend fun askAbout(album: Album): Answer? {
        val releaseId = album.releaseId?.takeIf(::isId)
        val groupId = album.releaseGroupId?.takeIf(::isId)
        return when {
            groupId != null ->
                askAbout("$groupId ${releaseId.orEmpty()}") {
                    releasesWithLinks(groupId).sortedByDescending { it.id == releaseId }
                }
            releaseId != null -> askAbout(releaseId) { listOf(releaseWithLinks(releaseId)) }
            else -> null
        }
    }

    /** What MusicBrainz says. Null if asking isn't allowed, or no longer. */
    private suspend fun askAbout(
        name: String,
        request: suspend MusicBrainz.() -> List<Linked>,
    ): Answer? {
        read(name)?.let { return it }
        var wait = firstWait
        repeat(TRIES) { attempt ->
            if (!mayAskMusicBrainz.first()) return null
            try {
                return musicBrainz.request().toAnswer().also { write(name, it) }
            } catch (e: ServerBusyException) {
                if (attempt == TRIES - 1) throw e
                delay(wait)
                wait *= 2
            }
        }
        return null
    }

    /** Asks the [service] itself, unless there is a link to it already. Null if there is none. */
    private suspend fun Answer.linkTo(
        service: StreamingService,
        id: String,
        mayAsk: Flow<Boolean>,
        find: suspend (code: String) -> String?,
    ): Links? {
        if (service in links || codes.isEmpty() || !mayAsk.first()) return null
        val name = "$id $service"
        val known = read(name)
        if (known != null) return known.links.ifEmpty { null }
        try {
            val link = codes.take(CODES).firstNotNullOfOrNull { find(it) }
            val found = if (link == null) emptyMap() else mapOf(service to link)
            write(name, Answer(found))
            return found.ifEmpty { null }
        } catch (e: IOException) {
            // The links from MusicBrainz are still worth showing.
            Log.w("LinkFinder", "No answer from $service", e)
        } catch (e: SerializationException) {
            Log.w("LinkFinder", "$service gave a strange answer", e)
        }
        return null
    }

    private suspend fun read(name: String): Answer? =
        withContext(Dispatchers.IO) {
            val file = File(folder, name)
            val age = System.currentTimeMillis() - file.lastModified()
            if (age > FRESH.inWholeMilliseconds) null
            else runCatching { Json.decodeFromString<Answer>(file.readText()) }.getOrNull()
        }

    private suspend fun write(name: String, answer: Answer) =
        withContext(Dispatchers.IO) {
            folder.mkdirs()
            File(folder, name).writeText(Json.encodeToString(answer))
        }
}

private fun List<Linked>.toAnswer() =
    Answer(
        flatMap { it.links }.byService(),
        // People also write "[none]", which isn't a barcode.
        flatMap { listOfNotNull(it.barcode) + it.isrcs }
            .filter { code -> code.isNotEmpty() && code.all { it in '0'..'9' || it in 'A'..'Z' } }
            .distinct()
            .take(CODES),
    )

/** The first link to each service. */
internal fun List<Link>.byService(): Links = buildMap {
    for (link in this@byService) {
        val address = link.url?.resource ?: continue
        val service = StreamingService.of(address) ?: continue
        // Albums on Bandcamp can be streamed, but most are only marked as for sale.
        val isStream = link.type in STREAMING || service == StreamingService.Bandcamp
        if (isStream && !link.ended) putIfAbsent(service, address)
    }
}

private val STREAMING = setOf("free streaming", "streaming")
