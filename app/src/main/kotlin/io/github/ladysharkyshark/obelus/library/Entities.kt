package io.github.ladysharkyshark.obelus.library

import androidx.room3.ColumnInfo
import androidx.room3.Entity
import androidx.room3.ForeignKey
import androidx.room3.PrimaryKey

/** What gets a section of its own, in the order of the sections. Everything else is an album. */
enum class AlbumKind {
    Album,
    Ep,
    Single,
}

/** One album folder. Rewritten whenever its files change, except for [addedAt]. */
@Entity
data class Album(
    @PrimaryKey val folder: String,
    /** From the scanner. A different value means that the album has to be read again. */
    val fingerprint: Long,
    val title: String,
    val artist: String,
    /** A MusicBrainz ID, or else a clean name. [ArtistKeys] tells which of them mean the same. */
    @ColumnInfo(index = true) val artistKey: String,
    val artistSort: String,
    /** The original release: "2014", "2014-02" or "2014-02-11". */
    val date: String,
    val artwork: String?,
    /** Zero if no song in the folder could be read. */
    val songCount: Int,
    val durationMs: Long,
    val addedAt: Long,
    val releaseId: String?,
    val releaseGroupId: String?,
    /** From the tags, in lowercase: "single", or "album; live". Empty if they don't tell. */
    @ColumnInfo(defaultValue = "") val releaseTypes: String = "",
) {
    val year get() = date.take(4)

    val kind: AlbumKind
        get() {
            val types = releaseTypes.split("; ")
            return when {
                "single" in types -> AlbumKind.Single
                "ep" in types -> AlbumKind.Ep
                else -> AlbumKind.Album
            }
        }
}

/** A row per song file, as the scanner found it. */
@Entity(
    foreignKeys =
        [
            ForeignKey(
                entity = Album::class,
                parentColumns = ["folder"],
                childColumns = ["albumFolder"],
                onDelete = ForeignKey.CASCADE,
            )
        ]
)
data class Song(
    /** Also the `mediaId` of the song in the player. */
    @PrimaryKey val path: String,
    /** Shared by all discs of an album. */
    @ColumnInfo(index = true) val albumFolder: String,
    val size: Long,
    /** In milliseconds since 1970. */
    val modified: Long,
    val format: String,
    /**
     * What favorites and history refer to: the MusicBrainz release track ID, which survives moving
     * or converting the file, or else the path.
     */
    @ColumnInfo(index = true) val key: String,
    val title: String,
    val artist: String,
    val album: String,
    val albumArtist: String,
    val disc: Int,
    /** Zero if it is unknown. */
    val track: Int,
    val durationMs: Long,
    val artwork: String?,
    val hasLyrics: Boolean,
    /** The `.lrc` file beside the song. */
    val lyricsFile: String?,
    val recordingId: String?,
    // Loudness tags exactly as found. The R128 ones are in 1/256 dB and often wrong.
    val trackGain: Float?,
    val trackPeak: Float?,
    val albumGain: Float?,
    val albumPeak: Float?,
    val r128TrackGain: Int?,
    val r128AlbumGain: Int?,
)

/**
 * One of the artists of a joint album. Albums of a single artist have none of these, because the
 * [Album] says it all.
 */
@Entity(
    primaryKeys = ["albumFolder", "position"],
    foreignKeys =
        [
            ForeignKey(
                entity = Album::class,
                parentColumns = ["folder"],
                childColumns = ["albumFolder"],
                onDelete = ForeignKey.CASCADE,
            )
        ],
)
data class AlbumArtist(
    val albumFolder: String,
    val position: Int,
    val key: String,
    /** Null if the tags only name all of them together. */
    val name: String?,
    val sortName: String?,
)

/** Everyone who performs on a song, one by one. */
@Entity(
    primaryKeys = ["songPath", "key"],
    foreignKeys =
        [
            ForeignKey(
                entity = Song::class,
                parentColumns = ["path"],
                childColumns = ["songPath"],
                onDelete = ForeignKey.CASCADE,
            )
        ],
)
data class SongArtist(
    val songPath: String,
    @ColumnInfo(index = true) val key: String,
    val name: String,
)

@Entity(
    primaryKeys = ["songPath", "key"],
    foreignKeys =
        [
            ForeignKey(
                entity = Song::class,
                parentColumns = ["path"],
                childColumns = ["songPath"],
                onDelete = ForeignKey.CASCADE,
            )
        ],
)
data class SongGenre(
    val songPath: String,
    @ColumnInfo(index = true) val key: String,
    val name: String,
)

/** Something odd that the scanner noticed. */
@Entity(
    foreignKeys =
        [
            ForeignKey(
                entity = Album::class,
                parentColumns = ["folder"],
                childColumns = ["albumFolder"],
                onDelete = ForeignKey.CASCADE,
            )
        ]
)
data class ScanFinding(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    /** Null for files that belong to no album. */
    @ColumnInfo(index = true) val albumFolder: String?,
    val path: String,
    /** The place of [heading] in the report. */
    val rank: Int,
    val heading: String,
    /** Empty if the heading says it all. */
    val detail: String,
)

/** Has no foreign key, so that a song that disappears and comes back is still a favorite. */
@Entity
data class Favorite(
    @PrimaryKey val songKey: String,
    /** Only an order, 1, 2, 3 and so on, if it is from another app that didn't know the date. */
    val addedAt: Long,
)

/**
 * Listening to a song once, from start to end or not. Cannot be recreated, so it is never deleted
 * and names the song by itself in case the file goes away.
 */
@Entity
data class Play(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(index = true) val songKey: String,
    @ColumnInfo(index = true) val startedAt: Long,
    /** How long the song was really heard, without pauses and skipped parts. */
    val listenedMs: Long,
    val durationMs: Long,
    val title: String,
    val artist: String,
    val album: String,
    val albumArtist: String,
    /** Whether the sleep timer found out that nobody was awake to hear it. */
    @ColumnInfo(defaultValue = "0") val asleep: Boolean = false,
)

/** The queue as it was when the player last ran. */
@Entity(primaryKeys = ["original", "position"])
data class QueueItem(
    /** False for the queue as it plays, true for its order before shuffling. */
    val original: Boolean,
    val position: Int,
    val songPath: String,
)

@Entity
data class QueueState(
    @PrimaryKey val id: Int = 0,
    val index: Int,
    val positionMs: Long,
    val repeatMode: Int,
)
