package io.github.ladysharkyshark.obelus.ui

import android.content.Context
import android.util.LruCache
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.Typography
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.request.allowHardware
import coil3.size.Precision
import coil3.toBitmap
import com.materialkolor.PaletteStyle
import com.materialkolor.ktx.themeColorOrNull
import com.materialkolor.rememberDynamicColorScheme
import io.github.ladysharkyshark.obelus.R
import io.github.ladysharkyshark.obelus.obelus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Material 3 using the colors Android derives from the wallpaper. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ObelusTheme(content: @Composable () -> Unit) {
    val context = LocalContext.current
    val isDark = isSystemInDarkTheme()
    val settings = context.obelus.settings
    val pureBlack by settings.pureBlack.collectAsStateWithLifecycle(null)
    val springyMotion by settings.springyMotion.collectAsStateWithLifecycle(true)
    // Waits for the setting, which would otherwise show as a flash of gray.
    val isBlack = isDark && (pureBlack ?: return)
    val colors = if (isDark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
    CompositionLocalProvider(LocalPureBlack provides isBlack) {
        MaterialExpressiveTheme(
            colorScheme = if (isBlack) colors.onBlack() else colors,
            motionScheme =
                if (springyMotion) MotionScheme.expressive() else MotionScheme.standard(),
            typography = typography,
            content = content,
        )
    }
}

private val LocalPureBlack = staticCompositionLocalOf { false }

/** Turns pages, bars and the player black. Menus and covers keep a gray that stands out. */
private fun ColorScheme.onBlack() =
    copy(
        background = Color.Black,
        surface = Color.Black,
        surfaceDim = Color.Black,
        surfaceContainerLowest = Color.Black,
        surfaceContainerLow = Color.Black,
        surfaceContainer = Color.Black,
    )

/** The colors found so far, so that a cover seen before has its color from the first frame on. */
private val seedColors = LruCache<String, Color>(500)

/** Takes its colors from a cover. Covers without a clear color keep the normal theme. */
@Composable
fun CoverTheme(artwork: String?, content: @Composable () -> Unit) {
    val context = LocalContext.current
    val picture = LocalPicture.current
    remember(artwork) { picture?.run { loading++ } }
    val seed by
        produceState(artwork?.let(seedColors::get), artwork) {
            value = artwork?.let { seedColors[it] ?: context.findSeedColor(it) }
            if (artwork != null) value?.let { seedColors.put(artwork, it) }
            picture?.run { loading-- }
        }

    // Without a color this is only an unused scheme. The content has to be called from one place,
    // or else everything on the page would be forgotten when a color comes or goes.
    val animated by animateColorAsState(seed ?: MaterialTheme.colorScheme.primary)
    val fromCover =
        rememberDynamicColorScheme(
            // A picture can't wait for the animation.
            seedColor = if (picture == null) animated else seed ?: animated,
            isDark = isSystemInDarkTheme(),
            style = PaletteStyle.Vibrant,
        )
    MaterialTheme(
        colorScheme =
            when {
                seed == null -> MaterialTheme.colorScheme
                LocalPureBlack.current -> fromCover.onBlack()
                else -> fromCover
            },
        content = content,
    )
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
