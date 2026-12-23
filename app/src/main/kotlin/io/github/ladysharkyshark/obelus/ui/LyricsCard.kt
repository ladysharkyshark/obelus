package io.github.ladysharkyshark.obelus.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.keepScreenOn
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.media3.common.Player
import androidx.media3.ui.compose.state.rememberProgressStateWithTickInterval
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.ladysharkyshark.obelus.R
import io.github.ladysharkyshark.obelus.core.Line
import io.github.ladysharkyshark.obelus.core.Lyrics
import io.github.ladysharkyshark.obelus.core.readLyrics
import io.github.ladysharkyshark.obelus.library.Song
import io.github.ladysharkyshark.obelus.obelus
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/** Lyrics in the place of the cover, on the page itself or on a card in the color of the cover. */
@Composable
fun LyricsCard(song: Song, player: Player?) {
    val lyrics by
        produceState<Result<Lyrics?>?>(null, song.path) {
            value = null
            value =
                Result.success(
                    withContext(Dispatchers.IO) { readLyrics(song.path, song.lyricsFile) }
                )
        }
    val app = LocalContext.current.obelus
    val settings = app.settings
    val sleepTimer by app.sleepTimer.collectAsStateWithLifecycle()
    val keepScreenOn by settings.lyricsKeepScreenOn.collectAsStateWithLifecycle(false)
    val isColored by settings.lyricsColored.collectAsStateWithLifecycle(false)
    val colors = MaterialTheme.colorScheme
    Surface(
        color = if (isColored) colors.secondaryContainer else Color.Transparent,
        contentColor = if (isColored) colors.onSecondaryContainer else colors.onSurface,
        shape = RoundedCornerShape(28.dp),
        modifier =
            Modifier.fillMaxSize()
                // Scrolling past the last line shouldn't lead to the queue below.
                .nestedScroll(KeepsScrolling)
                .then(if (keepScreenOn && sleepTimer == null) Modifier.keepScreenOn() else Modifier)
                // A card has an edge that explains why the text ends there.
                .then(if (isColored) Modifier else Modifier.fadingEdges()),
    ) {
        val result = lyrics ?: return@Surface
        val found = result.getOrNull()
        when {
            found == null -> EmptyPage(stringResource(R.string.no_lyrics))
            found.synced -> SyncedLyrics(found.lines, player)
            else -> PlainLyrics(found.lines)
        }
    }
}

/** Leaves nothing of a scroll for what is around it. */
private object KeepsScrolling : NestedScrollConnection {
    override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource) =
        available
}

private fun Modifier.fadingEdges() =
    // The layer keeps the gradient from also erasing the page behind the text.
    graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
        .drawWithContent {
            drawContent()
            drawRect(
                Brush.verticalGradient(
                    0f to Color.Transparent,
                    0.12f to Color.Black,
                    0.88f to Color.Black,
                    1f to Color.Transparent,
                ),
                blendMode = BlendMode.DstIn,
            )
        }

@Composable
private fun PlainLyrics(lines: List<Line>) {
    LazyColumn(contentPadding = PaddingValues(24.dp)) {
        itemsIndexed(lines) { _, line ->
            Text(
                line.text,
                style = MaterialTheme.typography.bodyLarge,
                modifier = Modifier.padding(vertical = 2.dp),
            )
        }
    }
}

/** Keeps the line that is being sung in the middle. Tapping a line jumps to it. */
@Composable
private fun SyncedLyrics(lines: List<Line>, player: Player?) {
    val progress = rememberProgressStateWithTickInterval(player, tickIntervalMs = 100)
    val current by
        remember(lines, progress) {
            derivedStateOf {
                lines.indexOfLast { (it.start?.toMillis() ?: 0) <= progress.currentPositionMs }
            }
        }
    val listState = rememberLazyListState()
    val isDragged by listState.interactionSource.collectIsDraggedAsState()

    BoxWithConstraints {
        val half = maxHeight / 2
        // Scrolling by hand leaves some time to read ahead.
        var isReading by remember { mutableStateOf(false) }
        LaunchedEffect(isDragged) {
            if (isDragged) {
                isReading = true
            } else if (isReading) {
                delay(3.seconds)
                isReading = false
            }
        }
        LaunchedEffect(current, isReading) {
            if (!isReading) listState.animateScrollToItem(current.coerceAtLeast(0))
        }
        LazyColumn(
            state = listState,
            // Half a screen above and below lets the first and last line reach the middle.
            contentPadding = PaddingValues(vertical = half - 24.dp),
        ) {
            itemsIndexed(lines) { index, line ->
                val isCurrent = index == current
                val color by
                    animateColorAsState(
                        LocalContentColor.current.copy(alpha = if (isCurrent) 1f else 0.6f)
                    )
                Text(
                    line.text,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Normal,
                    color = color,
                    modifier =
                        Modifier.fillMaxWidth()
                            .clip(MaterialTheme.shapes.medium)
                            .clickable { line.start?.let { player?.seekTo(it.toMillis()) } }
                            .padding(horizontal = 24.dp, vertical = 10.dp),
                )
            }
        }
    }
}
