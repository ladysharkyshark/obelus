package io.github.ladysharkyshark.obelus.playback

import androidx.annotation.OptIn
import androidx.core.net.toUri
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import android.net.Uri
import io.github.ladysharkyshark.obelus.library.Song
import java.io.File

/** Uses what the scanner knows, because it repairs text and fills gaps that Media3 would not. */
@OptIn(UnstableApi::class)
fun Song.toMediaItem(): MediaItem =
    MediaItem.Builder()
        .setMediaId(path)
        .setUri(Uri.fromFile(File(path)))
        .setMediaMetadata(
            MediaMetadata.Builder()
                .setTitle(title)
                .setArtist(artist)
                .setAlbumTitle(album)
                .setAlbumArtist(albumArtist)
                .setArtworkUri(artwork?.toUri())
                .setDurationMs(durationMs)
                .setDiscNumber(disc)
                .setTrackNumber(track)
                .setIsPlayable(true)
                .setIsBrowsable(false)
                .build()
        )
        .build()

/** Replaces the queue and starts playing at [index]. */
fun Player.play(songs: List<Song>, index: Int = 0) {
    if (songs.isEmpty()) return
    setMediaItems(songs.map { it.toMediaItem() }, index, C.TIME_UNSET)
    prepare()
    play()
}

/** Replaces the queue and plays it in random order. */
fun Player.shuffle(songs: List<Song>) {
    if (songs.isEmpty()) return
    play(songs, songs.indices.random())
    shuffleModeEnabled = true
}

fun Player.playNext(songs: List<Song>) {
    addMediaItems(currentMediaItemIndex + 1, songs.map { it.toMediaItem() })
    if (playbackState == Player.STATE_IDLE) prepare()
}

fun Player.addToQueue(songs: List<Song>) {
    addMediaItems(songs.map { it.toMediaItem() })
    if (playbackState == Player.STATE_IDLE) prepare()
}
