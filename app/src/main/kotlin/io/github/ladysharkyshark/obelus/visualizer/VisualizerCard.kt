package io.github.ladysharkyshark.obelus.visualizer

import android.content.Context
import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.keepScreenOn
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.preferredFrameRate
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Constraints
import androidx.core.graphics.createBitmap
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.request.allowHardware
import coil3.size.Precision
import coil3.size.Scale
import coil3.toBitmap
import io.github.ladysharkyshark.obelus.R
import io.github.ladysharkyshark.obelus.Visualizer
import io.github.ladysharkyshark.obelus.obelus
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private const val COVER_SIZE = 1024

/** Moves to the music while [isPlaying], and rests otherwise. */
@Composable
fun VisualizerCard(
    artwork: String?,
    isPlaying: Boolean,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val frames = context.obelus.musicFrames
    val settings = context.obelus.settings
    // Waits for the setting, so that no other visualizer shows up first.
    val visualizer = settings.visualizer.collectAsStateWithLifecycle(null).value ?: return
    val description = stringResource(R.string.visualizer)
    val sleepTimer by context.obelus.sleepTimer.collectAsStateWithLifecycle()
    val keepScreenOn by settings.visualizerKeepScreenOn.collectAsStateWithLifecycle(false)
    val delay by settings.visualizerDelay.collectAsStateWithLifecycle(settings.visualizerDelay.default)
    val currentDelay by rememberUpdatedState(delay)
    val frameRate by
        settings.visualizerFrameRate.collectAsStateWithLifecycle(settings.visualizerFrameRate.default)

    LifecycleStartEffect(frames) {
        frames.startWatching()
        onStopOrDispose { frames.stopWatching() }
    }

    var frame by remember { mutableStateOf(stillFrame) }
    LaunchedEffect(isPlaying, frameRate) {
        // A little less than a frame takes, because frames don't come at perfectly even times.
        val shortestFrameNs = 1_000_000_000L / frameRate * 9 / 10
        var drawnAt = 0L
        while (isPlaying) {
            withFrameNanos { now ->
                if (now - drawnAt < shortestFrameNs) return@withFrameNanos
                drawnAt = now
                frames.current(currentDelay)?.let { frame = it }
            }
        }
    }

    val shader by
        produceState<VisualizerShader?>(null, visualizer) {
            value = withContext(Dispatchers.Default) { VisualizerShader(context, visualizer) }
        }
    val themeColor by rememberUpdatedState(MaterialTheme.colorScheme.primary)
    val look by
        produceState<CoverLook?>(null, artwork) {
            val cover = artwork?.let { context.loadCover(it) }
            if (cover != null) {
                value =
                    withContext(Dispatchers.Default) {
                        CoverLook(cover, colorsOf(cover, fallback = themeColor))
                    }
            } else {
                // The color of the theme fades from one song to the next.
                snapshotFlow { themeColor }
                    .collect { value = CoverLook(plainCover(it), coverColors(listOf(it))) }
            }
        }
    val brush = remember(shader) { shader?.let { ShaderBrush(it.shader) } }

    Canvas(
        modifier
            .fillMaxSize()
            .then(if (keepScreenOn && sleepTimer == null) Modifier.keepScreenOn() else Modifier)
            .semantics { contentDescription = description }
            .preferredFrameRate(frameRate.toFloat())
            .drawnAt(visualizer.resolution)
    ) {
        val currentLook = look ?: return@Canvas
        val currentShader = shader ?: return@Canvas
        currentShader.setLook(currentLook)
        currentShader.setFrame(frame)
        currentShader.setSize(size)
        brush?.let { drawRect(it) }
    }
}

/** Ink takes the most work per pixel, and is soft enough to look the same with half of them. */
private val Visualizer.resolution: Float
    get() = if (this == Visualizer.Ink) 0.75f else 1f

/** Draws with fewer pixels, and stretches the result. */
private fun Modifier.drawnAt(resolution: Float): Modifier =
    if (resolution == 1f) this
    else
        layout { measurable, constraints ->
                val width = (constraints.maxWidth * resolution).roundToInt()
                val height = (constraints.maxHeight * resolution).roundToInt()
                val content = measurable.measure(Constraints.fixed(width, height))
                layout(constraints.maxWidth, constraints.maxHeight) { content.place(0, 0) }
            }
            .graphicsLayer {
                scaleX = 1 / resolution
                scaleY = 1 / resolution
                transformOrigin = TransformOrigin(0f, 0f)
                compositingStrategy = CompositingStrategy.Offscreen
            }

private suspend fun Context.loadCover(artwork: String): Bitmap? {
    val request =
        ImageRequest.Builder(this)
            .data(artwork)
            .size(COVER_SIZE)
            .scale(Scale.FILL)
            .precision(Precision.EXACT)
            .allowHardware(false) // Its colors have to be read.
            .build()
    val image = SingletonImageLoader.get(this).execute(request).image ?: return null
    return withContext(Dispatchers.Default) { image.toBitmap().square() }
}

private fun Bitmap.square(): Bitmap {
    val side = minOf(width, height)
    return Bitmap.createBitmap(this, (width - side) / 2, (height - side) / 2, side, side)
}

private fun plainCover(color: Color): Bitmap =
    createBitmap(8, 8).apply { eraseColor(color.toArgb()) }
