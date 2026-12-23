package io.github.ladysharkyshark.obelus.playback

import android.net.Uri
import androidx.annotation.OptIn
import androidx.core.net.toUri
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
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
    // While there is no queue, so that it applies to all songs whatever the setting says.
    clearMediaItems()
    shuffleModeEnabled = true
    play(songs, songs.indices.random())
}

fun Player.playNext(songs: List<Song>) {
    addMediaItems(currentMediaItemIndex + 1, songs.map { it.toMediaItem() })
    if (playbackState == Player.STATE_IDLE) prepare()
}

fun Player.addToQueue(songs: List<Song>) {
    addMediaItems(songs.map { it.toMediaItem() })
    if (playbackState == Player.STATE_IDLE) prepare()
}

/**
 * Changes the songs from [index] on, which are [before], to [after]. Touches only what differs, so
 * that the current song keeps playing if it isn't among them.
 */
fun Player.replaceSongs(index: Int, before: List<MediaItem>, after: List<MediaItem>) {
    if (before == after) return
    val shorter = minOf(before.size, after.size)
    var start = 0
    while (start < shorter && before[start] == after[start]) start++
    var same = 0
    while (same < shorter - start && before[before.lastIndex - same] == after[after.lastIndex - same]) {
        same++
    }
    replaceMediaItems(index + start, index + before.size - same, after.subList(start, after.size - same))
}
