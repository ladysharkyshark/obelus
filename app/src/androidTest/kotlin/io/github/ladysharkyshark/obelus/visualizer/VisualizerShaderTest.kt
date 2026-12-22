package io.github.ladysharkyshark.obelus.visualizer

import android.graphics.Bitmap
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.core.graphics.createBitmap
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.ladysharkyshark.obelus.Visualizer
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class VisualizerShaderTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    /** Android compiles shaders when they are created, and refuses values that they don't have. */
    @Test
    fun everyVisualizerCompiles() {
        val cover = createBitmap(256, 256, Bitmap.Config.ARGB_8888)
        for (visualizer in Visualizer.entries) {
            VisualizerShader(context, visualizer).apply {
                setLook(CoverLook(cover, coverColors(listOf(Color.Red))))
                setFrame(stillFrame)
                setSize(Size(100f, 100f))
            }
        }
    }

    @Test
    fun warmAndCoolColorsAreToldApart() {
        val colors = coverColors(listOf(Color.Magenta, Color.Blue, Color.Red))
        assertEquals(colors, coverColors(listOf(Color.Magenta, Color.Red, Color.Blue)))
        assert(colors.cool.blue > colors.cool.red)
        assert(colors.warm.red > colors.warm.blue)
    }

    @Test
    fun grayCoversStayGray() {
        val colors = coverColors(listOf(Color.Gray))
        for (color in listOf(colors.main, colors.warm, colors.cool)) {
            assertEquals(color.red, color.blue, 0.02f)
        }
    }
}
