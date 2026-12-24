package io.github.ladysharkyshark.obelus.listenbrainz

import android.util.Log
import androidx.datastore.core.CorruptionException
import androidx.datastore.core.DataStore
import androidx.datastore.core.DataStoreFactory
import androidx.datastore.core.Serializer
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import io.github.ladysharkyshark.obelus.library.LibraryDatabase
import io.github.ladysharkyshark.obelus.library.Listen
import io.github.ladysharkyshark.obelus.musicbrainz.isId
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.HttpURLConnection
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.serialization.SerializationException
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject

/** The account on ListenBrainz, and what it already has from this phone. */
@Serializable
data class ListenBrainzAccount(
    /** Whoever has it can change the account, so it must never be logged or backed up. */
    val token: String,
    val userName: String,
    /** The ID of the last play that was sent. */
    val lastPlay: Long = 0,
    /** The loved recordings, each with the key of the favorite that it was sent for. */
    val loved: Map<String, String> = emptyMap(),
    /** Whether ListenBrainz stopped accepting the token. */
    val isRefused: Boolean = false,
)

enum class ConnectResult {
    Connected,
    WrongToken,
    Unreachable,
}

/** Sends the listening history and the favorites to ListenBrainz, while [isAllowed]. */
@OptIn(ExperimentalCoroutinesApi::class)
class ListenSender(
    private val database: LibraryDatabase,
    private val listenBrainz: ListenBrainz,
    private val isAllowed: Flow<Boolean>,
    private val sendLoves: Flow<Boolean>,
    /** Whether to send what played to a sleeper. Null while that isn't known, so plays have to wait. */
    private val withAsleep: Flow<Boolean?>,
    stateFile: File,
) {
    private val state: DataStore<ListenBrainzAccount?> =
        DataStoreFactory.create(AccountSerializer, ReplaceFileCorruptionHandler { null }) {
            stateFile
        }

    /** Null while none is connected. */
    val account: Flow<ListenBrainzAccount?> = state.data

    /** Null while nothing can be sent. */
    private val token: Flow<String?> =
        combine(isAllowed, account) { isAllowed, account ->
                account?.token.takeIf { isAllowed && !account!!.isRefused }
            }
            .distinctUntilChanged()

    /** How many plays still have to be sent. */
    val waiting: Flow<Int> =
        combine(account.map { it?.lastPlay ?: 0 }.distinctUntilChanged(), withAsleep, ::Pair)
            .flatMapLatest { (lastPlay, withAsleep) ->
                database.listens().count(lastPlay, withAsleep ?: true)
            }

    /**
     * Emits whenever there may be something new to send, and once at first. Sending by itself doesn't
     * make it emit, because it would then start over all the time.
     */
    val news: Flow<*> =
        token.flatMapLatest { token ->
            if (token == null) return@flatMapLatest emptyFlow()
            val latestPlay =
                withAsleep.flatMapLatest {
                    if (it == null) flowOf(null) else database.listens().latest(it)
                }
            combine(latestPlay, sendLoves, database.listening().favoriteKeys(), ::Triple)
                .distinctUntilChanged()
        }

    /** Asks ListenBrainz whose [token] it is, and remembers it if it belongs to an account. */
    suspend fun connect(token: String): ConnectResult {
        // Anything else can't be sent, and the error would show it in the log.
        if (token.isEmpty() || !token.all { it in '!'..'~' }) return ConnectResult.WrongToken
        if (!isAllowed.first()) return ConnectResult.Unreachable
        val userName =
            try {
                listenBrainz.userName(token) ?: return ConnectResult.WrongToken
            } catch (e: IOException) {
                Log.w("ListenSender", "Can't connect: $e")
                return ConnectResult.Unreachable
            } catch (e: RefusedException) {
                Log.w("ListenSender", "Can't connect: $e")
                return ConnectResult.Unreachable
            } catch (_: SerializationException) {
                Log.w("ListenSender", "Can't connect: ListenBrainz sent something else")
                return ConnectResult.Unreachable
            }
        state.updateData { old ->
            // The same account with a new token still has everything.
            if (old?.userName == userName) old.copy(token = token, isRefused = false)
            else ListenBrainzAccount(token, userName)
        }
        return ConnectResult.Connected
    }

    suspend fun disconnect() {
        state.updateData { null }
    }

    /**
     * Sends everything that wasn't sent yet, and stops as soon as it is no longer allowed. Throws an
     * [IOException] if ListenBrainz can't be reached, and a [RefusedException] if it refuses. What it
     * has accepted isn't sent again.
     */
    suspend fun send() {
        token
            .mapLatest { token ->
                if (token == null) return@mapLatest
                try {
                    sendPlays(token)
                    sendFavorites(token)
                } catch (e: RefusedException) {
                    if (e.code != HttpURLConnection.HTTP_UNAUTHORIZED) throw e
                    remember(token) { it.copy(isRefused = true) }
                }
            }
            .first()
    }

    private suspend fun sendPlays(token: String) {
        while (true) {
            val withAsleep = withAsleep.first() ?: return
            val lastPlay = account.first()?.lastPlay ?: return
            val plays =
                database.listens().listens(lastPlay, withAsleep, ListenBrainz.MAX_LISTENS)
            if (plays.isEmpty()) return
            // ListenBrainz needs both of these.
            val listens =
                plays
                    .filter { it.play.title.isNotBlank() && it.play.artist.isNotBlank() }
                    .map { submission(it, listenBrainz.version) }
            if (listens.isNotEmpty()) {
                val accepted = submit(token, listens)
                // Then it is probably not about the listens.
                if (accepted == 0 && listens.size > 1) {
                    throw RefusedException(HttpURLConnection.HTTP_BAD_REQUEST)
                }
            }
            remember(token) { it.copy(lastPlay = plays.last().play.id) }
        }
    }

    /**
     * Returns how many were accepted. A single wrong one, such as from when the clock was wrong, makes
     * ListenBrainz refuse all of them, so this looks for it and leaves it out.
     */
    private suspend fun submit(token: String, listens: List<JsonObject>): Int =
        try {
            listenBrainz.submit(token, listens)
            listens.size
        } catch (e: RefusedException) {
            if (e.code != HttpURLConnection.HTTP_BAD_REQUEST) throw e
            if (listens.size == 1) {
                Log.w("ListenSender", "Leaving out a play: $e")
                0
            } else {
                listens.chunked((listens.size + 1) / 2).sumOf { submit(token, it) }
            }
        }

    private suspend fun sendFavorites(token: String) {
        val favorites =
            database.listens().favoriteRecordings().first().filter { isId(it.recordingId) }
        val recordings = favorites.mapTo(mutableSetOf()) { it.recordingId }
        val keys = database.listening().favoriteKeys().first().toSet()
        val loved = account.first()?.loved ?: return

        for ((recordingId, songKey) in favorites) {
            if (recordingId in loved) continue
            if (!sendLoves.first()) return
            setLoved(token, recordingId, true)
            remember(token) { it.copy(loved = it.loved + (recordingId to songKey)) }
        }
        for ((recordingId, songKey) in loved) {
            // A favorite whose file is gone is still one.
            if (recordingId in recordings || songKey in keys) continue
            if (!sendLoves.first()) return
            setLoved(token, recordingId, false)
            remember(token) { it.copy(loved = it.loved - recordingId) }
        }
    }

    private suspend fun setLoved(token: String, recordingId: String, isLoved: Boolean) =
        try {
            listenBrainz.setLoved(token, recordingId, isLoved)
        } catch (e: RefusedException) {
            if (e.code != HttpURLConnection.HTTP_BAD_REQUEST) throw e
            // The others can still be sent. This one counts as sent, or it would be tried forever.
            Log.w("ListenSender", "Leaving out a favorite: $e")
            Unit
        }

    /** Unless another account was connected in the meantime. */
    private suspend fun remember(
        token: String,
        change: (ListenBrainzAccount) -> ListenBrainzAccount,
    ) {
        state.updateData { if (it?.token == token) change(it) else it }
    }
}

/** A [listen] as ListenBrainz wants it. https://listenbrainz.readthedocs.io/en/latest/users/json.html */
fun submission(listen: Listen, version: String): JsonObject = buildJsonObject {
    val play = listen.play
    put("listened_at", play.startedAt / 1000)
    putJsonObject("track_metadata") {
        put("artist_name", play.artist)
        put("track_name", play.title)
        if (play.album.isNotBlank()) put("release_name", play.album)
        putJsonObject("additional_info") {
            put("media_player", "Obelus")
            put("submission_client", "Obelus")
            put("submission_client_version", version)
            if (play.durationMs > 0) put("duration_ms", play.durationMs)
            // One that isn't an ID would make the server refuse everything.
            for ((name, id) in
                listOf(
                    "recording_mbid" to listen.recordingId,
                    "release_mbid" to listen.releaseId,
                    "release_group_mbid" to listen.releaseGroupId,
                    "track_mbid" to play.songKey,
                )) if (id != null && isId(id)) put(name, id)
        }
    }
}

private object AccountSerializer : Serializer<ListenBrainzAccount?> {
    private val json = Json { ignoreUnknownKeys = true }

    override val defaultValue = null

    override suspend fun readFrom(input: InputStream): ListenBrainzAccount? =
        try {
            json.decodeFromString(input.readBytes().decodeToString())
        } catch (_: SerializationException) {
            // Without the cause, because its message quotes the file.
            throw CorruptionException("Not an account")
        }

    override suspend fun writeTo(t: ListenBrainzAccount?, output: OutputStream) =
        output.write(json.encodeToString(t).encodeToByteArray())
}
