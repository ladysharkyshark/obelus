package io.github.ladysharkyshark.obelus.ui

import android.app.Activity
import android.app.Instrumentation.ActivityMonitor
import android.app.Instrumentation.ActivityResult
import android.content.ContentUris
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.MediaStore
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.ladysharkyshark.obelus.R
import io.github.ladysharkyshark.obelus.library.ImportedPlays
import io.github.ladysharkyshark.obelus.library.ImportedSong
import io.github.ladysharkyshark.obelus.library.ImportedSongWithPlays
import io.github.ladysharkyshark.obelus.library.WrappedPeriod
import java.time.LocalDate
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** Saves pictures to the real gallery, and removes them again. */
@RunWith(AndroidJUnit4::class)
class PictureTest : AppTest() {
    private val today = LocalDate.now()
    private val images = MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
    private lateinit var before: Set<Uri>

    @Before
    fun fillHistory() = runBlocking {
        before = picturesInGallery().toSet()
        val folder = app.albums.value!!.single { it.title == shortAlbum.title }.folder
        val song = app.database.library().songsOfAlbum(folder).first().first()
        val heard =
            ImportedSong(
                songKey = song.key,
                title = song.title,
                artist = song.artist,
                album = song.album,
                albumArtist = song.albumArtist,
                durationMs = 60_000,
                lastPlayedAt = 0,
            )
        val plays = listOf(ImportedPlays(0, today.year, today.monthValue, plays = 90))
        app.database.imports().replace(listOf(ImportedSongWithPlays(heard, plays)))
    }

    @After
    fun clear() = runBlocking {
        for (picture in newPictures()) app.contentResolver.delete(picture, null, null)
        app.database.imports().clear()
    }

    /** Without those that are still being written, which only show up when asked for. */
    private fun picturesInGallery(): List<Uri> {
        val columns = arrayOf(MediaStore.Images.Media._ID)
        val inFolder = "${MediaStore.Images.Media.RELATIVE_PATH} = ?"
        return app.contentResolver
            .query(images, columns, inFolder, arrayOf("Pictures/Obelus/"), null)!!
            .use { rows ->
                buildList {
                    while (rows.moveToNext()) {
                        add(ContentUris.withAppendedId(images, rows.getLong(0)))
                    }
                }
            }
    }

    private fun newPictures() = picturesInGallery() - before

    private fun read(picture: Uri): Bitmap =
        app.contentResolver.openInputStream(picture)!!.use { BitmapFactory.decodeStream(it) }

    /** How many colors a few hundred points of it have. Only one if nothing was drawn. */
    private fun colors(picture: Bitmap) =
        (0 until 400)
            .map { picture.getPixel((it % 20) * picture.width / 20, it * picture.height / 400) }
            .distinct()
            .size

    private fun saved(count: Int) =
        app.resources.getQuantityString(R.plurals.pictures_saved, count, count)

    @Test
    fun statsAreSavedAsOnePictureThatCanBeShared() {
        tapText(string(R.string.stats))
        waitForText(string(R.string.top_albums))
        tap(R.string.save_picture)
        waitForText(saved(1))
        val uri = newPictures().single()
        val picture = read(uri)
        assertEquals("width", 1080, picture.width)
        assertTrue("only ${picture.height} high", picture.height > 1000)
        assertTrue("it looks empty", colors(picture) > 3)

        // Takes the place of Android's page to share things.
        var shared: Intent? = null
        val monitor =
            object : ActivityMonitor() {
                override fun onStartActivity(intent: Intent): ActivityResult? {
                    if (intent.action != Intent.ACTION_CHOOSER) return null
                    shared = intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
                    return ActivityResult(Activity.RESULT_OK, null)
                }
            }
        instrumentation.addMonitor(monitor)
        try {
            tapText(string(R.string.share))
            eventually("something is shared") { shared != null }
        } finally {
            instrumentation.removeMonitor(monitor)
        }
        assertEquals(uri, shared!!.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java))
    }

    @Test
    fun wrappedIsSavedAsOneCardOrAllCards() {
        tapText(string(R.string.stats))
        waitForText(string(R.string.wrapped))
        val month = name(WrappedPeriod(today.year, today.monthValue))
        val soFar = string(R.string.wrapped_so_far, month)
        // On its last day, a month is already complete.
        val link = if (isShown(soFar)) soFar else month
        compose.onNode(hasText(link)).performScrollTo().performClick()
        waitForText(string(R.string.wrapped_time))

        tap(R.string.save_picture)
        tapText(string(R.string.save_card))
        waitForText(saved(1))
        val card = newPictures().single()

        tap(R.string.save_picture)
        tapText(string(R.string.save_all_cards))
        // At least the time, the artist, the album and the songs.
        eventually("all cards are saved") {
            val count = newPictures().size - 1
            count >= 4 && isShown(saved(count))
        }
        val all = (newPictures() - card).map(::read)
        for (picture in all) {
            assertEquals("width", 1080, picture.width)
            assertTrue("one looks empty", colors(picture) > 3)
        }
        for ((one, next) in all.zipWithNext()) assertFalse("the same card twice", one.sameAs(next))
    }
}
