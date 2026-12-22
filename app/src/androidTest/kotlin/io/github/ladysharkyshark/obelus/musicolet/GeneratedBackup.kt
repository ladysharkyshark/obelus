package io.github.ladysharkyshark.obelus.musicolet

import android.database.sqlite.SQLiteDatabase
import android.provider.DocumentsContract
import androidx.test.platform.app.InstrumentationRegistry
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import javax.crypto.Cipher
import javax.crypto.spec.SecretKeySpec
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.add

/** The address that Musicolet knows a file in the phone's storage by. */
fun musicoletUri(path: String): String {
    val folder =
        DocumentsContract.buildTreeDocumentUri(
            "com.android.externalstorage.documents",
            "primary:Music",
        )
    return DocumentsContract.buildDocumentUriUsingTree(folder, "primary:$path").toString()
}

/**
 * A backup as Musicolet writes it, made of invented songs. Never use a real one here: this
 * repository is public, and a backup is personal. [counts] has names like "M_2026.0" and "Y_2025".
 */
fun generateBackup(
    createdAt: Long,
    songs: List<MusicoletSong>,
    counts: Map<String, Map<String, Int>> = emptyMap(),
    favorites: List<MusicoletSong> = emptyList(),
    playlists: Map<String, List<MusicoletSong>> = emptyMap(),
): ByteArray {
    val bytes = ByteArrayOutputStream()
    ZipOutputStream(bytes).use { zip ->
        fun add(name: String, content: ByteArray) {
            zip.putNextEntry(ZipEntry(name))
            zip.write(encrypt(content))
        }
        add("0.musicolet.backup", """{"v":553,"time":$createdAt}""".toByteArray())
        add("0.favs", songList(favorites))
        for ((name, list) in playlists) add("$name.mpl", songList(list))
        // Something that we don't read.
        add("0.qstk", "{}".toByteArray())
        for ((name, plays) in counts) {
            add("PCs_$name", if (plays.isEmpty()) ByteArray(0) else countsDatabase(plays))
        }
        add("DB_SONGS_LOG", songsDatabase(songs))
    }
    return bytes.toByteArray()
}

private fun encrypt(content: ByteArray): ByteArray =
    Cipher.getInstance("Blowfish/ECB/PKCS5Padding").run {
        init(Cipher.ENCRYPT_MODE, SecretKeySpec("JSTMUSIC_2".toByteArray(), "Blowfish"))
        doFinal(content)
    }

private fun songList(songs: List<MusicoletSong>): ByteArray =
    buildJsonObject {
            putJsonArray("S_P") { songs.forEach { add(it.uri) } }
            putJsonArray("S_T") { songs.forEach { add(it.title) } }
            putJsonArray("S_AL") { songs.forEach { add(it.album) } }
            putJsonArray("S_AR") { songs.forEach { add(it.artist) } }
            putJsonArray("S_D") { songs.forEach { add(it.durationMs) } }
        }
        .toString()
        .toByteArray()

private fun songsDatabase(songs: List<MusicoletSong>) = database { database ->
    database.execSQL(
        """
        CREATE TABLE TABLE_SONGS (COL_PATH TEXT primary key, COL_TITLE TEXT COLLATE NOCASE,
            COL_ARTIST TEXT COLLATE NOCASE, COL_ALBUM TEXT COLLATE NOCASE, COL_DURATION INTEGER,
            COL_NUM_PLAYED INTEGER DEFAULT 0, COL_LAST_PLAYED INTEGER DEFAULT 0,
            album_artist TEXT COLLATE NOCASE, COL_NUM_PLAYED_W INTEGER DEFAULT 0,
            COL_NUM_PLAYED_M INTEGER DEFAULT 0, COL_NUM_PLAYED_Y INTEGER DEFAULT 0)
        """
    )
    for (song in songs) {
        database.execSQL(
            "INSERT INTO TABLE_SONGS VALUES (?, ?, ?, ?, ?, ?, ?, ?, 0, ?, ?)",
            arrayOf<Any>(
                song.uri,
                song.title,
                song.artist,
                song.album,
                song.durationMs,
                song.plays,
                song.lastPlayedAt,
                song.albumArtist,
                song.playsInLastMonth,
                song.playsInLastYear,
            ),
        )
    }
}

private fun countsDatabase(plays: Map<String, Int>) = database { database ->
    database.execSQL(
        "CREATE TABLE TABLE_SONGS (COL_PATH TEXT primary key, COL_NUM_PLAYED INTEGER DEFAULT 0)"
    )
    for ((uri, count) in plays) {
        database.execSQL("INSERT INTO TABLE_SONGS VALUES (?, ?)", arrayOf<Any>(uri, count))
    }
}

private fun database(fill: (SQLiteDatabase) -> Unit): ByteArray {
    val context = InstrumentationRegistry.getInstrumentation().targetContext
    val file = File.createTempFile("musicolet", null, context.cacheDir)
    // Musicolet's databases are in this mode too. It moves everything into the file when closing.
    val parameters =
        SQLiteDatabase.OpenParams.Builder()
            .addOpenFlags(SQLiteDatabase.CREATE_IF_NECESSARY)
            .setJournalMode(SQLiteDatabase.JOURNAL_MODE_WAL)
            .build()
    try {
        SQLiteDatabase.openDatabase(file, parameters).use(fill)
        return file.readBytes()
    } finally {
        SQLiteDatabase.deleteDatabase(file)
    }
}
