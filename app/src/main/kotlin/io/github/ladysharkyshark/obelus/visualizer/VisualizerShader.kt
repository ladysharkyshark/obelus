package io.github.ladysharkyshark.obelus.visualizer

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.RuntimeShader
import android.graphics.Shader.TileMode
import android.util.Half
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.core.graphics.createBitmap
import androidx.core.graphics.scale
import io.github.ladysharkyshark.obelus.Visualizer
import io.github.ladysharkyshark.obelus.core.Beat
import io.github.ladysharkyshark.obelus.core.Frame
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.ShortBuffer

/** What a visualizer takes from the album. */
class CoverLook(val cover: Bitmap, val colors: CoverColors)

/** A visualizer that runs on the GPU. The names below are explained in assets/visualizers. */
class VisualizerShader(context: Context, visualizer: Visualizer) {
    val shader = RuntimeShader(context.shaderSource("common") + context.shaderSource(visualizer.file))

    private var look: CoverLook? = null

    fun setLook(look: CoverLook) {
        if (look === this.look) return
        this.look = look
        val cover = look.cover
        val colors = look.colors
        // Halving a picture again and again blurs it without skipping any pixels.
        val sizes = generateSequence(cover) { it.scale(it.width / 2, it.height / 2) }
        setImage("coverImage", "coverSize", cover)
        setImage("smallCoverImage", "smallCoverSize", sizes.first { it.width <= 128 })
        setImage("blurredCoverImage", "blurredCoverSize", sizes.first { it.width <= 8 })
        setColor("darkColor", colors.dark)
        setColor("mainColor", colors.main)
        setColor("warmColor", colors.warm)
        setColor("coolColor", colors.cool)
        setColor("lightColor", colors.light)
    }

    fun setFrame(frame: Frame) {
        shader.setFloatUniform("clock", frame.clock)
        shader.setFloatUniform("energyClock", frame.energyClock)
        shader.setFloatUniform("bass", frame.bass)
        shader.setFloatUniform("mids", frame.mids)
        shader.setFloatUniform("highs", frame.highs)
        shader.setFloatUniform("loudness", frame.loudness)
        val beats = frame.beats.flatMap { listOf(it.age, it.strength) }
        shader.setFloatUniform("beats", beats.toFloatArray())
        // Half floats can hold negative numbers, but colors are positive by nature.
        setData("waveData", frame.wave) { it / 2 + 0.5f }
        setData("ringsData", frame.rings) { it }
    }

    fun setSize(size: Size) {
        shader.setFloatUniform("size", size.width, size.height)
        shader.setFloatUniform("dotsPerPixel", 2 / size.width)
    }

    private fun setColor(name: String, color: Color) = shader.setColorUniform(name, color.toArgb())

    private fun setImage(name: String, sizeName: String, image: Bitmap) {
        val input = BitmapShader(image, TileMode.MIRROR, TileMode.MIRROR)
        input.filterMode = BitmapShader.FILTER_MODE_LINEAR
        shader.setInputShader(name, input)
        shader.setFloatUniform(sizeName, image.width.toFloat())
    }

    /**
     * Shaders can only look numbers up in a picture. This makes one that is a single pixel high,
     * and new every time, because the GPU may still be reading the last one.
     */
    private inline fun setData(name: String, floats: ByteArray, transform: (Float) -> Float) {
        val numbers = ByteBuffer.wrap(floats).order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer()
        val pixels = ShortArray(numbers.remaining() * 4)
        for (i in 0 until numbers.remaining()) {
            pixels[i * 4] = Half.toHalf(transform(numbers[i]))
            pixels[i * 4 + 3] = OPAQUE
        }
        val picture = createBitmap(numbers.remaining(), 1, Bitmap.Config.RGBA_F16)
        picture.copyPixelsFromBuffer(ShortBuffer.wrap(pixels))
        val input = BitmapShader(picture, TileMode.CLAMP, TileMode.CLAMP)
        input.filterMode = BitmapShader.FILTER_MODE_LINEAR
        shader.setInputBuffer(name, input)
    }

    private companion object {
        val OPAQUE = Half.toHalf(1f)
    }
}

/** For before the music starts. */
val stillFrame =
    Frame(
        sample = 0u,
        bass = 0f,
        mids = 0f,
        highs = 0f,
        loudness = 0f,
        clock = 0f,
        energyClock = 0f,
        beats = List(4) { Beat(age = 9f, strength = 0f) },
        wave = ByteArray(512 * Float.SIZE_BYTES),
        rings = ByteArray(64 * Float.SIZE_BYTES),
    )

private val Visualizer.file: String
    get() =
        when (this) {
            Visualizer.Scope -> "scope"
            Visualizer.LivingCover -> "living_cover"
            Visualizer.Ribbons -> "ribbons"
            Visualizer.Ink -> "ink"
            Visualizer.Halftone -> "halftone"
        }

private fun Context.shaderSource(name: String): String =
    assets.open("visualizers/$name.agsl").bufferedReader().use { it.readText() }
