package io.github.ladysharkyshark.obelus.ui

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.provider.MediaStore
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import io.github.ladysharkyshark.obelus.Log
import io.github.ladysharkyshark.obelus.R
import java.io.IOException
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** The same on every phone and with every font size. As wide as most apps show pictures. */
private const val PICTURE_WIDTH = 1080
private val pictureDensity = Density(PICTURE_WIDTH / 412f, fontScale = 1f)

/** Something to save as a picture. Shows [content] below [title]. */
class Picture(val title: String, val content: @Composable () -> Unit) {
    /** How many covers and colors are still missing. They load after everything else. */
    var loading by mutableIntStateOf(0)

    /** Done once it is drawn with all of them. */
    val drawn = CompletableDeferred<Unit>()
}

/** The picture that something is drawn for, or null on the screen. */
val LocalPicture = staticCompositionLocalOf<Picture?> { null }

/** Saves pictures to the gallery. Its [PictureHost] has to be on the page. */
class PictureSaver(
    private val context: Context,
    private val scope: CoroutineScope,
    val layer: GraphicsLayer,
) {
    val snackbar = SnackbarHostState()

    /** The one that is being saved. */
    var current by mutableStateOf<Picture?>(null)
        private set

    fun save(pictures: List<Picture>) {
        // A second tap.
        if (current != null) return
        snackbar.currentSnackbarData?.dismiss()
        scope.launch {
            val saved =
                try {
                    pictures.map { picture ->
                        current = picture
                        context.saveToGallery(draw(picture), picture.title)
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    // Android doesn't say what else can go wrong, and the music has to go on.
                    Log.w("Obelus", "Saving a picture failed", e)
                    null
                } finally {
                    current = null
                }
            if (saved == null) {
                snackbar.showSnackbar(context.getString(R.string.picture_failed))
                return@launch
            }
            val count = saved.size
            val result =
                snackbar.showSnackbar(
                    context.resources.getQuantityString(R.plurals.pictures_saved, count, count),
                    context.getString(R.string.share),
                    duration = SnackbarDuration.Long,
                )
            if (result == SnackbarResult.ActionPerformed) context.share(saved)
        }
    }

    private suspend fun draw(picture: Picture): Bitmap {
        // Rather a picture without a cover than none.
        withTimeoutOrNull(10.seconds) { picture.drawn.await() } ?: run { picture.loading = 0 }
        picture.drawn.await()
        return layer.toImageBitmap().asAndroidBitmap()
    }
}

@Composable
fun rememberPictureSaver(): PictureSaver {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val layer = rememberGraphicsLayer()
    return remember(context, scope, layer) { PictureSaver(context, scope, layer) }
}

/** Says what became of the pictures, and draws them where nobody sees it. */
@Composable
fun PictureHost(saver: PictureSaver, modifier: Modifier = Modifier) {
    SnackbarHost(saver.snackbar, modifier)
    val picture = saver.current ?: return
    CompositionLocalProvider(LocalPicture provides picture, LocalDensity provides pictureDensity) {
        Box(
            Modifier.clearAndSetSemantics {}
                .layout { measurable, _ ->
                    // As high as it needs to be, unlike the screen.
                    val content = measurable.measure(Constraints.fixedWidth(PICTURE_WIDTH))
                    // Beside the screen, or else it would take the taps.
                    layout(0, 0) { content.place(-content.width, 0) }
                }
                .drawWithContent {
                    // Only into the layer, not onto the screen. Runs again when the number changes.
                    if (picture.loading <= 0 && !picture.drawn.isCompleted) {
                        saver.layer.record { this@drawWithContent.drawContent() }
                        picture.drawn.complete(Unit)
                    }
                }
        ) {
            Surface(color = MaterialTheme.colorScheme.background) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.fillMaxWidth().padding(pagePadding),
                ) {
                    Text(
                        picture.title,
                        style = MaterialTheme.typography.headlineMedium,
                        modifier = Modifier.padding(vertical = 8.dp),
                    )
                    // Nothing may be left over from the picture before.
                    key(picture) { picture.content() }
                }
            }
        }
    }
}

/** An app needs no permission to add its own pictures. */
private suspend fun Context.saveToGallery(picture: Bitmap, title: String): Uri =
    withContext(Dispatchers.IO) {
        // Android numbers files with the same name, but gives up after about thirty.
        val time = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss"))
        val values =
            ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, "Obelus $title $time.png")
                put(MediaStore.MediaColumns.MIME_TYPE, "image/png")
                put(MediaStore.MediaColumns.RELATIVE_PATH, "Pictures/Obelus")
                // Hides it until it is complete.
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
        val images = MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        val uri = contentResolver.insert(images, values) ?: throw IOException("No new picture")
        try {
            val stream = contentResolver.openOutputStream(uri) ?: throw IOException("No file")
            stream.use {
                // The quality means nothing for PNG.
                if (!picture.compress(Bitmap.CompressFormat.PNG, 100, it)) {
                    throw IOException("The picture couldn't be written")
                }
            }
            values.clear()
            values.put(MediaStore.MediaColumns.IS_PENDING, 0)
            contentResolver.update(uri, values, null, null)
        } catch (e: Exception) {
            contentResolver.delete(uri, null, null)
            throw e
        }
        uri
    }

private fun Context.share(pictures: List<Uri>) {
    val intent =
        if (pictures.size == 1) {
            Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, pictures.single())
        } else {
            Intent(Intent.ACTION_SEND_MULTIPLE)
                .putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(pictures))
        }
    // Lets the other app read just these pictures.
    intent.setType("image/png").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    startActivity(Intent.createChooser(intent, null))
}
