package io.github.ladysharkyshark.obelus.playback

import android.os.SystemClock
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import io.github.ladysharkyshark.obelus.library.LibraryDatabase
import io.github.ladysharkyshark.obelus.library.Play
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Records what is listened to, and for how long. A play is stored as soon as it starts and updated
 * while it goes on, so little is lost if Android ends the process.
 */
class ListeningRecorder(
    private val database: LibraryDatabase,
    /** Has to outlive the playback service, which stops right after the last song. */
    private val scope: CoroutineScope,
) : Player.Listener {
    /** The song that is playing or paused, once it has been heard at all. */
    private var recording: Recording? = null
    private var currentPath: String? = null
    private var isPlaying = false

    override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
        recording?.pause()
        recording = null
        currentPath = mediaItem?.mediaId
        if (isPlaying) startOrResume()
    }

    override fun onIsPlayingChanged(isPlaying: Boolean) {
        this.isPlaying = isPlaying
        if (isPlaying) startOrResume() else recording?.pause()
    }

    private fun startOrResume() {
        val path = currentPath ?: return
        val recording = recording ?: Recording(path).also { recording = it }
        recording.resume()
    }

    private inner class Recording(private val path: String) {
        private val startedAt = System.currentTimeMillis()
        private var listenedMs = 0L
        private var updates: Job? = null
        private val id = scope.async { insert() }

        fun resume() {
            updates?.cancel()
            updates =
                scope.launch {
                    while (true) {
                        val before = SystemClock.elapsedRealtime()
                        try {
                            delay(10.seconds)
                        } finally {
                            listenedMs += SystemClock.elapsedRealtime() - before
                            save()
                        }
                    }
                }
        }

        fun pause() {
            updates?.cancel()
            updates = null
        }

        private fun save() {
            val listenedMs = listenedMs
            scope.launch { id.await()?.let { database.listening().updatePlay(it, listenedMs) } }
        }

        /** Null if the song is not in the library, so there is nothing to name it by. */
        private suspend fun insert(): Long? {
            val song = database.library().findSong(path) ?: return null
            return database
                .listening()
                .startPlay(
                    Play(
                        songKey = song.key,
                        startedAt = startedAt,
                        listenedMs = 0,
                        durationMs = song.durationMs,
                        title = song.title,
                        artist = song.artist,
                        album = song.album,
                        albumArtist = song.albumArtist,
                    )
                )
        }
    }
}
