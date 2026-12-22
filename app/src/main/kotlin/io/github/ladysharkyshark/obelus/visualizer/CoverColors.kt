package io.github.ladysharkyshark.obelus.visualizer

import android.graphics.Bitmap
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.core.graphics.ColorUtils
import com.materialkolor.ktx.themeColors
import kotlin.math.abs

/** The colors that a visualizer draws with. */
data class CoverColors(
    val dark: Color,
    val main: Color,
    val warm: Color,
    val cool: Color,
    val light: Color,
)

/** [candidates] are in order of importance. A cover with fewer than three gets some made up. */
fun coverColors(candidates: List<Color>): CoverColors {
    val found =
        candidates.map { color ->
            val hsl = FloatArray(3).also { ColorUtils.colorToHSL(color.toArgb(), it) }
            Shade(hsl[0], hsl[1])
        }
    val main = found.first()
    val others = found.drop(1).take(2).toMutableList()
    if (others.size < 2) others += main.turned(-20f)
    if (others.size < 2) others += main.turned(40f)
    val (cool, warm) = others.sortedBy { it.distanceTo(BLUE) }
    return CoverColors(
        dark = main.at(0.13f, saturation = main.saturation / 2),
        main = main.at(0.55f),
        warm = warm.at(0.6f),
        cool = cool.at(0.6f),
        light = main.at(0.92f, saturation = main.saturation * 0.8f),
    )
}

suspend fun colorsOf(cover: Bitmap, fallback: Color): CoverColors =
    coverColors(cover.asImageBitmap().themeColors(3, fallback))

private const val BLUE = 240f

private class Shade(val hue: Float, saturation: Float) {
    /** Strong enough to glow, except for black and white covers, which stay that way. */
    val saturation = if (saturation < 0.08f) saturation else saturation.coerceIn(0.55f, 0.9f)

    fun turned(degrees: Float) = Shade((hue + degrees + 360) % 360, saturation)

    fun distanceTo(other: Float) = abs((hue - other + 540) % 360 - 180)

    fun at(lightness: Float, saturation: Float = this.saturation) =
        Color.hsl(hue, saturation, lightness)
}
