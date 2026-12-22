package io.github.ladysharkyshark.obelus.library

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.util.BitmapLoader
import androidx.media3.common.util.UnstableApi
import coil3.ImageLoader
import coil3.SingletonImageLoader
import coil3.decode.DataSource
import coil3.decode.ImageSource
import coil3.fetch.Fetcher
import coil3.fetch.SourceFetchResult
import coil3.request.ImageRequest
import coil3.request.allowHardware
import coil3.request.SuccessResult
import coil3.request.ErrorResult
import coil3.toBitmap
import com.google.common.util.concurrent.ListenableFuture
import io.github.ladysharkyshark.obelus.core.embeddedPicture
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.guava.future
import okio.Buffer

private const val EMBEDDED = "embedded"

/**
 * The address of the picture inside a song. Every artwork is a URI, either this or a cover file, so
 * the interface and the lock screen load them the same way.
 */
fun embeddedArtwork(song: String, modified: Long): String =
    Uri.Builder()
        .scheme(EMBEDDED)
        .path(song)
        .appendQueryParameter("modified", modified.toString()) // Makes caches notice new pictures.
        .toString()

/** Teaches Coil, which loads and caches images, to read pictures inside songs. */
fun artworkLoader(context: Context): ImageLoader =
    ImageLoader.Builder(context)
        .components {
            add(
                Fetcher.Factory<coil3.Uri> { uri, options, _ ->
                    if (uri.scheme != EMBEDDED) return@Factory null
                    Fetcher {
                        val song = requireNotNull(Uri.parse(uri.toString()).path)
                        embeddedPicture(song)?.let { picture ->
                            SourceFetchResult(
                                source = ImageSource(Buffer().write(picture), options.fileSystem),
                                mimeType = null,
                                dataSource = DataSource.DISK,
                            )
                        }
                    }
                }
            )
        }
        .build()

/** Loads the artwork that Media3 hands to the lock screen, the notification and Bluetooth. */
@OptIn(UnstableApi::class)
class ArtworkBitmapLoader(private val context: Context, private val scope: CoroutineScope) :
    BitmapLoader {
    override fun supportsMimeType(mimeType: String) = mimeType.startsWith("image/")

    override fun decodeBitmap(data: ByteArray): ListenableFuture<Bitmap> = load(data)

    override fun loadBitmap(uri: Uri): ListenableFuture<Bitmap> = load(uri)

    private fun load(data: Any): ListenableFuture<Bitmap> =
        scope.future(Dispatchers.IO) {
            val request =
                ImageRequest.Builder(context)
                    .data(data)
                    .size(1024)
                    // The bitmap leaves this process, which hardware bitmaps cannot always do.
                    .allowHardware(false)
                    .build()
            when (val result = SingletonImageLoader.get(context).execute(request)) {
                is SuccessResult -> result.image.toBitmap()
                is ErrorResult -> throw result.throwable
            }
        }
}
