package io.github.ladysharkyshark.obelus.ui

import android.content.Context
import android.util.LruCache
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.request.allowHardware
import coil3.size.Precision
import coil3.toBitmap
import com.materialkolor.PaletteStyle
import com.materialkolor.ktx.themeColorOrNull
import com.materialkolor.rememberDynamicColorScheme
import io.github.ladysharkyshark.obelus.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Material 3 using the colors Android derives from the wallpaper. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ObelusTheme(content: @Composable () -> Unit) {
    val context = LocalContext.current
    val colors =
        if (isSystemInDarkTheme()) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
    MaterialExpressiveTheme(colorScheme = colors, typography = typography, content = content)
}

/** The colors found so far, so that a cover seen before has its color from the first frame on. */
private val seedColors = LruCache<String, Color>(500)

/** Takes its colors from a cover. Covers without a clear color keep the normal theme. */
@Composable
fun CoverTheme(artwork: String?, content: @Composable () -> Unit) {
    val context = LocalContext.current
    val seed by
        produceState(artwork?.let(seedColors::get), artwork) {
            value = artwork?.let { seedColors[it] ?: context.findSeedColor(it) }
            if (artwork != null) value?.let { seedColors.put(artwork, it) }
        }

    val target = seed
    if (target == null) {
        content()
    } else {
        val animated by animateColorAsState(target)
        MaterialTheme(
            colorScheme =
                rememberDynamicColorScheme(
                    seedColor = animated,
                    isDark = isSystemInDarkTheme(),
                    style = PaletteStyle.Vibrant,
                ),
            content = content,
        )
    }
}

private suspend fun Context.findSeedColor(artwork: String): Color? {
    val request =
        ImageRequest.Builder(this)
            .data(artwork)
            // Counting the colors of a large cached copy would take far longer than decoding this.
            .size(128)
            .precision(Precision.EXACT)
            .allowHardware(false)
            .build()
    val image = SingletonImageLoader.get(this).execute(request).image ?: return null
    return withContext(Dispatchers.Default) { image.toBitmap().asImageBitmap().themeColorOrNull() }
}

@OptIn(ExperimentalTextApi::class)
private val googleSansFlex =
    FontFamily(
        listOf(FontWeight.Normal, FontWeight.Medium, FontWeight.SemiBold, FontWeight.Bold).map {
            Font(
                R.font.google_sans_flex,
                weight = it,
                variationSettings = FontVariation.Settings(FontVariation.weight(it.weight)),
            )
        }
    )

private val typography =
    Typography().run {
        fun TextStyle.flex(weight: FontWeight? = null) =
            copy(fontFamily = googleSansFlex, fontWeight = weight ?: fontWeight)
        Typography(
            displayLarge = displayLarge.flex(),
            displayMedium = displayMedium.flex(),
            displaySmall = displaySmall.flex(),
            headlineLarge = headlineLarge.flex(FontWeight.SemiBold),
            headlineMedium = headlineMedium.flex(FontWeight.SemiBold),
            headlineSmall = headlineSmall.flex(FontWeight.SemiBold),
            titleLarge = titleLarge.flex(FontWeight.SemiBold),
            titleMedium = titleMedium.flex(FontWeight.SemiBold),
            titleSmall = titleSmall.flex(FontWeight.SemiBold),
            bodyLarge = bodyLarge.flex(),
            bodyMedium = bodyMedium.flex(),
            bodySmall = bodySmall.flex(),
            labelLarge = labelLarge.flex(),
            labelMedium = labelMedium.flex(),
            labelSmall = labelSmall.flex(),
        )
    }
