package io.github.ladysharkyshark.obelus.ui

import android.graphics.Bitmap
import android.graphics.Color
import androidx.test.platform.app.InstrumentationRegistry
import io.github.ladysharkyshark.obelus.obelus
import java.io.File
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout

/** An album and its songs, which are named after their files because they have no tags. */
data class TestAlbum(
    val artist: String,
    val title: String,
    val songs: List<String>,
    val cover: Int? = null,
)

/** Comes first in the library, and fits on the screen as a queue. The first song has lyrics. */
val shortAlbum =
    TestAlbum(
        "Alphabets",
        "Short Album",
        listOf("Alpha", "Bravo", "Charlie", "Delta", "Echo", "Foxtrot", "Golf", "Hotel", "India"),
        cover = Color.rgb(30, 110, 200),
    )

/** Has to be scrolled as a queue. */
val longAlbum = TestAlbum("The Numbers", "Long Album", (1..40).map { "Number $it" })

/** Enough others to scroll the library. */
val testAlbums =
    listOf(shortAlbum, longAlbum) +
        (10..49).map { TestAlbum("Artist $it", "Album $it", listOf("Song $it")) }

/** Generated anew for each run of the tests, where only the app can see it. */
val testLibrary: File by lazy {
    val instrumentation = InstrumentationRegistry.getInstrumentation()
    val library = File(instrumentation.targetContext.filesDir, "test-library")
    library.deleteRecursively()
    val sound = instrumentation.context.assets.open("chord.opus").use { it.readBytes() }
    for (album in testAlbums) {
        val folder = File(library, "${album.artist}/(2001) ${album.title}")
        folder.mkdirs()
        album.songs.forEachIndexed { index, song ->
            File(folder, "%02d - %s.opus".format(index + 1, song)).writeBytes(sound)
        }
        if (album.cover != null) {
            val cover = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888)
            cover.eraseColor(album.cover)
            File(folder, "cover.png").outputStream().use {
                cover.compress(Bitmap.CompressFormat.PNG, 100, it)
            }
        }
        if (album == shortAlbum) {
            File(folder, "01 - ${album.songs[0]}.lrc").writeText("[00:00.00]First line\n[00:02.00]Second line\n")
        }
    }
    // An earlier run can leave albums behind. They would look like a finished scan before the first
    // one has begun, which then replaces what a test has stored in the meantime.
    val app = instrumentation.targetContext.obelus
    runBlocking {
        val dao = app.database.library()
        dao.deleteAlbums(dao.knownAlbums().map { it.folder })
        withTimeout(10.seconds) { app.albums.first { it?.isEmpty() == true } }
    }
    library
}
