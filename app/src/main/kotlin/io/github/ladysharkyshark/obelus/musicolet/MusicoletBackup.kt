package io.github.ladysharkyshark.obelus.musicolet

import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteException
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.security.GeneralSecurityException
import java.time.DateTimeException
import java.time.Instant
import java.time.YearMonth
import java.time.ZoneId
import java.util.zip.ZipInputStream
import javax.crypto.Cipher
import javax.crypto.spec.SecretKeySpec
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** What a backup of the app Musicolet says about a song. */
data class MusicoletSong(
    /** Identifies the song in the backup: the address of its file, as in [documentId]. */
    val uri: String,
    val title: String,
    val artist: String,
    val album: String,
    val albumArtist: String = "",
    val durationMs: Long = 0,
    val plays: Int = 0,
    /** Zero if it never was. */
    val lastPlayedAt: Long = 0,
    /** In the month of [lastPlayedAt], which can be long ago. */
    val playsInLastMonth: Int = 0,
    /** In the year of [lastPlayedAt]. */
    val playsInLastYear: Int = 0,
)

/** How often a song was played in a month. [month] is 0 if only the year is known, or neither. */
data class PeriodPlays(val year: Int, val month: Int, val plays: Int)

/** The parts of a Musicolet backup that Obelus has a use for. Songs are named by their `uri`. */
class MusicoletBackup(
    val createdAt: Long,
    /** By `uri`. Includes every song that the other parts name. */
    val songs: Map<String, MusicoletSong>,
    /** Plays in finished months. A song that wasn't played isn't in it. */
    val months: Map<YearMonth, Map<String, Int>>,
    /** Plays in finished years. */
    val years: Map<Int, Map<String, Int>>,
    val favorites: List<String>,
    val playlists: Map<String, List<String>>,
) {
    /** Splits the plays of [song] into months and years as far as they are known, without overlap. */
    fun periodsOf(song: MusicoletSong, zone: ZoneId): List<PeriodPlays> {
        val periods = mutableListOf<PeriodPlays>()
        // Never more than there are in total, even if [zone] isn't the one that Musicolet counted in.
        fun add(year: Int, month: Int, plays: Int) {
            val left = song.plays - periods.sumOf { it.plays }
            if (minOf(plays, left) > 0) periods += PeriodPlays(year, month, minOf(plays, left))
        }

        // The month and year that haven't ended yet are only counted with the song itself.
        val last =
            if (song.lastPlayedAt == 0L) null
            else YearMonth.from(Instant.ofEpochMilli(song.lastPlayedAt).atZone(zone))
        for ((month, counts) in months) add(month.year, month.monthValue, counts[song.uri] ?: 0)
        if (last != null && last !in months) add(last.year, last.monthValue, song.playsInLastMonth)

        fun addYear(year: Int, plays: Int) =
            add(year, 0, plays - periods.filter { it.year == year }.sumOf { it.plays })
        for ((year, counts) in years) addYear(year, counts[song.uri] ?: 0)
        if (last != null && last.year !in years) addYear(last.year, song.playsInLastYear)

        add(0, 0, song.plays)
        return periods.sortedWith(compareBy({ it.year }, { it.month }))
    }
}

/** The file isn't a Musicolet backup, or one in a format that we don't know. */
class NotMusicoletException(cause: Throwable? = null) : IOException(cause)

/**
 * Reads the ZIP file that Musicolet saves. docs/musicolet.md describes it. Databases are unpacked to
 * [temporary] for a moment, because Android only opens files.
 */
fun readMusicoletBackup(input: InputStream, temporary: File): MusicoletBackup =
    try {
        read(input, temporary)
    } catch (e: GeneralSecurityException) {
        throw NotMusicoletException(e)
    } catch (e: SQLiteException) {
        throw NotMusicoletException(e)
    } catch (e: IllegalArgumentException) { // Also what goes wrong with JSON.
        throw NotMusicoletException(e)
    } catch (e: DateTimeException) {
        throw NotMusicoletException(e)
    }

@Serializable private class Manifest(val time: Long)

/** Favorites or a playlist. Each list has one entry per song. */
@Serializable
private class SongList(
    @SerialName("S_P") val uris: List<String>,
    @SerialName("S_T") val titles: List<String>,
    @SerialName("S_AL") val albums: List<String>,
    @SerialName("S_AR") val artists: List<String>,
    @SerialName("S_D") val durations: List<Long>,
)

private const val MANIFEST = "0.musicolet.backup"
private const val SONGS = "DB_SONGS_LOG"
private const val FAVORITES = "0.favs"
private const val PLAYLIST = ".mpl"
private val monthName = Regex("""PCs_M_(\d+)\.(\d+)""")
private val yearName = Regex("""PCs_Y_(\d+)""")

private val json = Json { ignoreUnknownKeys = true }

private fun read(input: InputStream, temporary: File): MusicoletBackup {
    var createdAt: Long? = null
    var songs: Map<String, MusicoletSong>? = null
    val months = mutableMapOf<YearMonth, Map<String, Int>>()
    val years = mutableMapOf<Int, Map<String, Int>>()
    var favorites: SongList? = null
    val playlists = mutableMapOf<String, SongList>()

    ZipInputStream(input).use { zip ->
        for (entry in generateSequence { zip.nextEntry }) {
            val name = entry.name
            val month = monthName.matchEntire(name)?.destructured
            val year = yearName.matchEntire(name)?.destructured
            when {
                name == MANIFEST ->
                    createdAt = json.decodeFromString<Manifest>(zip.decrypt().decodeToString()).time
                name == SONGS ->
                    songs = query(zip.decrypt(), temporary, SONGS_QUERY) { readSongs(it) }
                name == FAVORITES ->
                    favorites = json.decodeFromString(zip.decrypt().decodeToString())
                name.endsWith(PLAYLIST) ->
                    playlists[name.removeSuffix(PLAYLIST)] =
                        json.decodeFromString(zip.decrypt().decodeToString())
                month != null -> {
                    val (number, zeroBased) = month
                    months[YearMonth.of(number.toInt(), zeroBased.toInt() + 1)] =
                        readCounts(zip.decrypt(), temporary)
                }
                year != null -> years[year.component1().toInt()] = readCounts(zip.decrypt(), temporary)
            }
        }
    }

    val all = (songs ?: throw NotMusicoletException()).toMutableMap()
    for (list in listOfNotNull(favorites) + playlists.values) {
        list.uris.forEachIndexed { index, uri ->
            all.getOrPut(uri) {
                MusicoletSong(
                    uri = uri,
                    title = list.titles.getOrElse(index) { "" },
                    artist = list.artists.getOrElse(index) { "" },
                    album = list.albums.getOrElse(index) { "" },
                    durationMs = list.durations.getOrElse(index) { 0 },
                )
            }
        }
    }
    return MusicoletBackup(
        createdAt = createdAt ?: throw NotMusicoletException(),
        songs = all,
        months = months,
        years = years,
        favorites = favorites?.uris.orEmpty(),
        playlists = playlists.mapValues { it.value.uris },
    )
}

/** Not a secret: every copy of Musicolet has it. */
private val key = SecretKeySpec("JSTMUSIC_2".toByteArray(), "Blowfish")

private fun InputStream.decrypt(): ByteArray =
    Cipher.getInstance("Blowfish/ECB/PKCS5Padding")
        .apply { init(Cipher.DECRYPT_MODE, key) }
        .doFinal(readBytes())

private const val SONGS_QUERY =
    """
    SELECT COL_PATH, COL_TITLE, COL_ARTIST, COL_ALBUM, album_artist, COL_DURATION, COL_NUM_PLAYED,
        COL_LAST_PLAYED, COL_NUM_PLAYED_M, COL_NUM_PLAYED_Y
    FROM TABLE_SONGS
    """

private fun readSongs(rows: Cursor): Map<String, MusicoletSong> = buildMap {
    while (rows.moveToNext()) {
        val song =
            MusicoletSong(
                uri = rows.getString(0),
                title = rows.getString(1).orEmpty(),
                artist = rows.getString(2).orEmpty(),
                album = rows.getString(3).orEmpty(),
                albumArtist = rows.getString(4).orEmpty(),
                durationMs = rows.getLong(5),
                plays = rows.getInt(6),
                lastPlayedAt = rows.getLong(7),
                playsInLastMonth = rows.getInt(8),
                playsInLastYear = rows.getInt(9),
            )
        put(song.uri, song)
    }
}

/** A period without plays is an empty file instead of a database. */
private fun readCounts(database: ByteArray, temporary: File): Map<String, Int> =
    if (database.isEmpty()) emptyMap()
    else
        query(database, temporary, "SELECT COL_PATH, COL_NUM_PLAYED FROM TABLE_SONGS") { rows ->
            buildMap { while (rows.moveToNext()) put(rows.getString(0), rows.getInt(1)) }
        }

private fun <T> query(
    database: ByteArray,
    temporary: File,
    sql: String,
    read: (Cursor) -> T,
): T =
    try {
        temporary.writeBytes(database)
        // Writable, because the files are in a mode (WAL) that needs a second file beside them.
        SQLiteDatabase.openDatabase(temporary, SQLiteDatabase.OpenParams.Builder().build()).use {
            it.rawQuery(sql, null).use(read)
        }
    } finally {
        SQLiteDatabase.deleteDatabase(temporary)
    }
