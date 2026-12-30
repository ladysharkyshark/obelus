package io.github.ladysharkyshark.obelus.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerDefaults
import androidx.compose.foundation.pager.PagerScope
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledIconToggleButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.IconButtonShapes
import androidx.compose.material3.IconToggleButton
import androidx.compose.material3.IconToggleButtonColors
import androidx.compose.material3.IconToggleButtonShapes
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.SliderState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp
import androidx.compose.ui.util.lerp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.Player
import androidx.media3.ui.compose.material3.text.ErrorText
import androidx.media3.ui.compose.state.rememberCurrentMediaItemState
import androidx.media3.ui.compose.state.rememberNextButtonState
import androidx.media3.ui.compose.state.rememberPlayPauseButtonState
import androidx.media3.ui.compose.state.rememberPreviousButtonState
import androidx.media3.ui.compose.state.rememberProgressStateWithTickCount
import androidx.media3.ui.compose.state.rememberRepeatButtonState
import androidx.media3.ui.compose.state.rememberShuffleButtonState
import io.github.ladysharkyshark.obelus.CoverTap
import io.github.ladysharkyshark.obelus.QueuePosition
import io.github.ladysharkyshark.obelus.R
import io.github.ladysharkyshark.obelus.Visualizer
import io.github.ladysharkyshark.obelus.library.Song
import io.github.ladysharkyshark.obelus.obelus
import io.github.ladysharkyshark.obelus.visualizer.VisualizerCard
import io.github.ladysharkyshark.obelus.visualizer.label
import kotlin.math.abs
import kotlin.time.Duration.Companion.minutes
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch

private const val PLAYER_PAGE = 0
private const val QUEUE_PAGE = 1

/** The choices for the sleep timer. Null is off. */
private val SLEEP_TIMES = listOf(null) + listOf(5, 10, 15, 20, 30, 45, 60, 90).map { it.minutes }

/** What is in the place of the cover. */
private enum class PlayerView { Cover, Lyrics, Visualizer }

/** The current song, with the queue on a page of its own below or to the right. */
@Composable
fun PlayerScreen(player: Player?, open: (Screen) -> Unit, back: () -> Unit) {
    val app = LocalContext.current.obelus
    val scope = rememberCoroutineScope()
    val pager = rememberPagerState { 2 }
    val queuePosition by app.settings.queuePosition.collectAsStateWithLifecycle(null)
    val canSwipe by app.settings.queueSwipe.collectAsStateWithLifecycle(true)
    val swipeCloses by app.settings.playerSwipeDown.collectAsStateWithLifecycle(true)
    // The page would follow the finger as well.
    var isDraggingSong by remember { mutableStateOf(false) }
    val canSwipeNow = canSwipe && !isDraggingSong
    fun show(page: Int) {
        scope.launch { pager.animateScrollToPage(page) }
    }
    BackHandler(enabled = pager.currentPage == QUEUE_PAGE) { show(PLAYER_PAGE) }
    val path = rememberCurrentPath(player)
    val song by
        remember(path) { path?.let { app.database.library().song(it) } ?: flowOf(null) }
            .collectAsStateWithLifecycle(null)
    val artwork = rememberCurrentMediaItemState(player).mediaMetadata.artworkUri?.toString()

    CoverTheme(artwork) {
        Surface(color = MaterialTheme.colorScheme.surfaceContainer, modifier = Modifier.fillMaxSize()) {
            // A swipe that comes from the queue ends at the player, which only settles afterwards.
            val closing =
                if (!swipeCloses) Modifier
                else {
                    Modifier.swipeDownToClose {
                        pager.settledPage == PLAYER_PAGE && pager.currentPageOffsetFraction == 0f
                    }
                }
            Column(closing.statusBarsPadding().navigationBarsPadding()) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier.fillMaxWidth().height(40.dp),
                ) {
                    when (queuePosition) {
                        QueuePosition.Below ->
                            Column(
                                verticalArrangement = Arrangement.spacedBy(5.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                PageBars(pager)
                            }
                        QueuePosition.Right ->
                            Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                PageBars(pager)
                            }
                        // Not read yet.
                        null -> {}
                    }
                }
                val page: @Composable PagerScope.(Int) -> Unit = { page ->
                    if (page == QUEUE_PAGE) {
                        QueuePage(player, onDragging = { isDraggingSong = it }) {
                            // In the same places as on the player's page.
                            Row(Modifier.padding(end = 20.dp, bottom = 8.dp)) {
                                CurrentSongMenu(song, player, open, back)
                                IconButton(onClick = { show(PLAYER_PAGE) }) {
                                    Icon(
                                        painterResource(R.drawable.ic_keyboard_arrow_down),
                                        stringResource(R.string.back_to_player),
                                        // Points to where the player is.
                                        Modifier.rotate(
                                            if (queuePosition == QueuePosition.Below) 180f else 90f
                                        ),
                                    )
                                }
                            }
                        }
                    } else {
                        NowPlaying(song, artwork, player, open, back, showQueue = { show(QUEUE_PAGE) })
                    }
                }
                val modifier = Modifier.weight(1f)
                when (queuePosition) {
                    QueuePosition.Below ->
                        VerticalPager(
                            pager,
                            modifier,
                            userScrollEnabled = canSwipeNow,
                            pageNestedScrollConnection = quickSwipes(pager),
                            pageContent = page,
                        )
                    QueuePosition.Right ->
                        HorizontalPager(pager, modifier, userScrollEnabled = canSwipeNow, pageContent = page)
                    // Not read yet.
                    null -> {}
                }
            }
        }
    }
}

/**
 * Lets a quick swipe on the list in a page turn that page. By default pagers ignore the speed of
 * such a swipe, so it has to cover half the page.
 */
@Composable
private fun quickSwipes(pager: PagerState): NestedScrollConnection {
    val default = PagerDefaults.pageNestedScrollConnection(pager, Orientation.Vertical)
    return remember(pager, default) {
        object : NestedScrollConnection by default {
            override suspend fun onPostFling(consumed: Velocity, available: Velocity) =
                // Unless the page has moved, the speed is left over from scrolling the list.
                if (abs(pager.currentPageOffsetFraction) > 0.001f) Velocity.Zero
                else default.onPostFling(consumed, available)
        }
    }
}

/**
 * A bar for the open page and a dot for the other, to be laid out the way the pages are. They turn
 * into each other as the page moves.
 */
@Composable
private fun PageBars(pager: PagerState) {
    repeat(pager.pageCount) { page ->
        val distance = abs(pager.getOffsetDistanceInPages(page)).coerceAtMost(1f)
        val color = MaterialTheme.colorScheme.onSurface.copy(alpha = lerp(1f, 0.4f, distance))
        Spacer(
            Modifier.size(width = lerp(22.dp, 8.dp, distance), height = 8.dp)
                .background(color, CircleShape)
        )
    }
}

@Composable
private fun CurrentSongMenu(
    song: Song?,
    player: Player?,
    open: (Screen) -> Unit,
    closePlayer: () -> Unit,
) {
    var isOpen by remember { mutableStateOf(false) }
    var isAskingToClear by remember { mutableStateOf(false) }
    fun clearQueue() {
        player?.stop()
        player?.clearMediaItems()
        closePlayer()
    }
    Box {
        IconButton(onClick = { isOpen = true }, enabled = song != null) {
            Icon(painterResource(R.drawable.ic_pending), stringResource(R.string.more))
        }
        if (song != null) {
            val close = { isOpen = false }
            SongMenu(song, player, isOpen, close, open) {
                MenuItem(R.string.stop, close) {
                    player?.stop()
                    closePlayer()
                }
                MenuItem(R.string.clear_queue, close) {
                    if (player?.isPlaying == true) isAskingToClear = true else clearQueue()
                }
            }
        }
    }
    if (isAskingToClear) {
        AlertDialog(
            onDismissRequest = { isAskingToClear = false },
            title = { Text(stringResource(R.string.clear_queue_title)) },
            text = { Text(stringResource(R.string.clear_queue_reason)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        isAskingToClear = false
                        clearQueue()
                    }
                ) {
                    Text(stringResource(R.string.clear))
                }
            },
            dismissButton = {
                TextButton(onClick = { isAskingToClear = false }) {
                    Text(stringResource(R.string.cancel))
                }
            },
        )
    }
}

@Composable
private fun NowPlaying(
    song: Song?,
    artwork: String?,
    player: Player?,
    open: (Screen) -> Unit,
    closePlayer: () -> Unit,
    showQueue: () -> Unit,
) {
    val app = LocalContext.current.obelus
    val wantsLyrics by app.settings.showLyrics.collectAsStateWithLifecycle(false)
    val wantsVisualizer by app.settings.showVisualizer.collectAsStateWithLifecycle(false)
    val view =
        when {
            wantsLyrics && song?.hasLyrics == true -> PlayerView.Lyrics
            wantsVisualizer -> PlayerView.Visualizer
            else -> PlayerView.Cover
        }
    fun showLyrics(show: Boolean) {
        app.scope.launch { app.settings.showLyrics.set(show) }
    }
    fun showVisualizer(show: Boolean) {
        app.scope.launch {
            app.settings.showVisualizer.set(show)
            app.settings.showLyrics.set(false)
        }
    }
    val coverTap by app.settings.coverTap.collectAsStateWithLifecycle(CoverTap.Nothing)
    val springyMotion by app.settings.springyMotion.collectAsStateWithLifecycle(true)
    val isPlaying = !rememberPlayPauseButtonState(player).showPlay
    // Steps back while paused.
    val coverScale by
        animateFloatAsState(
            if (isPlaying || !springyMotion) 1f else 0.9f,
            MaterialTheme.motionScheme.slowSpatialSpec(),
        )
    // The small cover beside the title leads back.
    val coverModifier =
        when (coverTap) {
            CoverTap.Nothing -> Modifier
            CoverTap.Lyrics ->
                Modifier.clickable(
                    enabled = song?.hasLyrics == true,
                    onClickLabel = stringResource(R.string.lyrics),
                ) {
                    showLyrics(view != PlayerView.Lyrics)
                }
            CoverTap.Visualizer ->
                Modifier.clickable(onClickLabel = stringResource(R.string.visualizer)) {
                    showVisualizer(view == PlayerView.Cover)
                }
        }

    Column(Modifier.fillMaxSize().padding(horizontal = 12.dp)) {
        Column(
            verticalArrangement = Arrangement.SpaceEvenly,
            modifier = Modifier.weight(1f),
        ) {
            Crossfade(view, Modifier.weight(1f, fill = false).aspectRatio(1f)) { shown ->
                when (shown) {
                    PlayerView.Lyrics -> if (song != null) LyricsCard(song, player)
                    PlayerView.Visualizer ->
                        VisualizerCard(
                            artwork,
                            isPlaying,
                            Modifier.clip(RoundedCornerShape(28.dp)).then(coverModifier),
                        )
                    PlayerView.Cover ->
                        Cover(
                            artwork,
                            Modifier.fillMaxSize()
                                .scale(coverScale)
                                .clip(RoundedCornerShape(28.dp))
                                .then(coverModifier),
                            corner = 28.dp,
                        )
                }
            }
            Column(Modifier.padding(horizontal = 8.dp)) {
                TitleRow(song, player, open) {
                    if (view != PlayerView.Cover) {
                        Cover(
                            artwork,
                            Modifier.size(52.dp).clip(RoundedCornerShape(12.dp)).then(coverModifier),
                        )
                    }
                }
                ErrorText(player, color = MaterialTheme.colorScheme.error)
            }
            SeekBar(player, Modifier.padding(horizontal = 8.dp))
            MainButtons(player, springyMotion)
        }
        // At the very bottom, like the buttons of the queue's page.
        Row(
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp).padding(bottom = 8.dp),
        ) {
            val colors =
                IconButtonDefaults.iconToggleButtonColors(
                    checkedContainerColor = MaterialTheme.colorScheme.primary,
                    checkedContentColor = MaterialTheme.colorScheme.onPrimary,
                )
            Row {
                IconToggleButton(
                    checked = view == PlayerView.Lyrics,
                    onCheckedChange = ::showLyrics,
                    enabled = song?.hasLyrics == true,
                    colors = colors,
                ) {
                    Icon(painterResource(R.drawable.ic_lyrics), stringResource(R.string.lyrics))
                }
                VisualizerButton(view == PlayerView.Visualizer, ::showVisualizer)
                SleepTimerButton(colors)
            }
            Row {
                CurrentSongMenu(song, player, open, closePlayer)
                IconButton(onClick = showQueue) {
                    Icon(painterResource(R.drawable.ic_queue_music), stringResource(R.string.queue))
                }
            }
        }
    }
}

/** Lit while the timer is on. Opens a menu, because the time is chosen anew every night. */
@Composable
private fun SleepTimerButton(colors: IconToggleButtonColors) {
    val timer = LocalContext.current.obelus.sleepTimer
    val current by timer.collectAsStateWithLifecycle()
    var isOpen by remember { mutableStateOf(false) }
    Box {
        IconToggleButton(
            checked = current != null,
            onCheckedChange = { isOpen = true },
            colors = colors,
        ) {
            Icon(painterResource(R.drawable.ic_bedtime), stringResource(R.string.sleep_timer))
        }
        DropdownMenu(
            expanded = isOpen,
            onDismissRequest = { isOpen = false },
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        ) {
            Text(
                stringResource(R.string.sleep_timer_explanation),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.widthIn(max = 240.dp).padding(horizontal = 12.dp, vertical = 8.dp),
            )
            for (choice in SLEEP_TIMES) {
                val minutes = choice?.inWholeMinutes?.toInt()
                DropdownMenuItem(
                    text = {
                        Text(
                            if (minutes == null) stringResource(R.string.off)
                            else stringResource(R.string.minutes, minutes)
                        )
                    },
                    onClick = {
                        isOpen = false
                        timer.value = choice
                    },
                    trailingIcon = {
                        if (choice == current) Icon(painterResource(R.drawable.ic_check), null)
                    },
                    modifier = Modifier.semantics { selected = choice == current },
                )
            }
        }
    }
}

/**
 * Switches the visualizer on and off, and lets another one be chosen when it is held. Looks like an
 * [IconToggleButton], which can't be held.
 */
@Composable
private fun VisualizerButton(isOn: Boolean, show: (Boolean) -> Unit) {
    val app = LocalContext.current.obelus
    var isOpen by remember { mutableStateOf(false) }
    Box {
        Box(
            contentAlignment = Alignment.Center,
            modifier =
                Modifier.minimumInteractiveComponentSize()
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(if (isOn) MaterialTheme.colorScheme.primary else Color.Transparent)
                    .combinedClickable(
                        role = Role.Checkbox,
                        onLongClickLabel = stringResource(R.string.change_visualizer),
                        onLongClick = { isOpen = true },
                        onClick = { show(!isOn) },
                    )
                    .semantics { toggleableState = ToggleableState(isOn) },
        ) {
            Icon(
                painterResource(R.drawable.ic_graphic_eq),
                stringResource(R.string.visualizer),
                tint = if (isOn) MaterialTheme.colorScheme.onPrimary else LocalContentColor.current,
            )
        }
        DropdownMenu(
            expanded = isOpen,
            onDismissRequest = { isOpen = false },
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        ) {
            for (visualizer in Visualizer.entries) {
                MenuItem(visualizer.label, { isOpen = false }) {
                    app.scope.launch { app.settings.visualizer.set(visualizer) }
                    show(true)
                }
            }
        }
    }
}

@Composable
private fun TitleRow(
    song: Song?,
    player: Player?,
    open: (Screen) -> Unit,
    cover: @Composable () -> Unit,
) {
    val app = LocalContext.current.obelus
    val artists by
        remember(song?.path) {
                song?.let { app.database.library().artistsOfSong(it.path) } ?: flowOf(emptyList())
            }
            .collectAsStateWithLifecycle(emptyList())
    val albums by app.albums.collectAsStateWithLifecycle()
    val year =
        remember(albums, song?.albumFolder) {
            albums?.find { it.folder == song?.albumFolder }?.year.orEmpty()
        }
    val metadata = rememberCurrentMediaItemState(player).mediaMetadata
    val album = metadata.albumTitle?.toString().orEmpty()
    Row(
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        cover()
        Column(Modifier.weight(1f)) {
            if (album.isNotEmpty()) {
                Row {
                    Text(
                        album,
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        modifier =
                            Modifier.weight(1f, fill = false)
                                .clip(MaterialTheme.shapes.small)
                                .clickable(enabled = song != null) {
                                    song?.let { open(Screen.Album(it.albumFolder)) }
                                }
                                .basicMarquee(),
                    )
                    // Apart from the album, so that it stays in view while a long name scrolls.
                    if (year.isNotEmpty()) {
                        val search = remember(year) { Screen.Search(year, System.nanoTime()) }
                        Text(
                            " \u00b7 $year",
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            modifier =
                                Modifier.clip(MaterialTheme.shapes.small)
                                    .clickable(
                                        onClickLabel = stringResource(R.string.albums_from, year)
                                    ) {
                                        open(search)
                                    },
                        )
                    }
                }
            }
            Text(
                metadata.title?.toString().orEmpty(),
                style = MaterialTheme.typography.headlineSmall,
                maxLines = 1,
                modifier = Modifier.basicMarquee(),
            )
            ArtistLink(artists, open) {
                Text(
                    metadata.artist?.toString().orEmpty(),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    modifier = Modifier.basicMarquee(),
                )
            }
        }
        if (song != null) FavoriteButton(song)
    }
}

@Composable
private fun FavoriteButton(song: Song) {
    val app = LocalContext.current.obelus
    val isFavorite by rememberIsFavorite(song.key)
    IconToggleButton(
        checked = isFavorite,
        onCheckedChange = { app.scope.launch { app.setFavorite(song, it) } },
    ) {
        Icon(
            painterResource(
                if (isFavorite) R.drawable.ic_favorite_filled else R.drawable.ic_favorite
            ),
            stringResource(if (isFavorite) R.string.remove_favorite else R.string.add_favorite),
            tint = MaterialTheme.colorScheme.primary,
        )
    }
}

/** Waves while music plays, and lies flat while it doesn't. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun SeekBar(player: Player?, modifier: Modifier = Modifier) {
    var width by remember { mutableIntStateOf(0) }
    val progress = rememberProgressStateWithTickCount(player, totalTickCount = width)
    val isPlaying = !rememberPlayPauseButtonState(player).showPlay
    var dragged by remember { mutableStateOf<Float?>(null) }
    val interactionSource = remember { MutableInteractionSource() }
    val slider = remember { SliderState(0f) }
    slider.value = dragged ?: progress.currentPositionProgress

    Column(modifier) {
        val label = stringResource(R.string.position)
        Slider(
            state = slider,
            onValueChange = { dragged = it },
            onValueChangeFinished = {
                dragged?.let(progress::updateCurrentPositionProgress)
                dragged = null
            },
            enabled = progress.changingProgressEnabled,
            interactionSource = interactionSource,
            thumb = {
                SliderDefaults.Thumb(interactionSource, thumbSize = DpSize(4.dp, 28.dp))
            },
            track = {
                LinearWavyProgressIndicator(
                    progress = { it.value },
                    amplitude = { if (isPlaying) 1f else 0f },
                    gapSize = 6.dp,
                    stopSize = 0.dp,
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            modifier =
                Modifier.onSizeChanged { width = it.width }.semantics { contentDescription = label },
        )
        val duration = progress.durationMs.coerceAtLeast(0)
        Row {
            val style = MaterialTheme.typography.bodyMedium
            Text(trackLength((slider.value * duration).toLong()), Modifier.weight(1f), style = style)
            Text(trackLength(duration), style = style)
        }
    }
}

@Composable
private fun MainButtons(player: Player?, springyMotion: Boolean) {
    val previous = rememberPreviousButtonState(player)
    val playPause = rememberPlayPauseButtonState(player)
    val next = rememberNextButtonState(player)
    val repeat = rememberRepeatButtonState(player)
    Row(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().height(80.dp),
    ) {
        ShuffleButton(player)
        // The corners react to being pressed, and the play button is round until music plays.
        val square = MaterialTheme.shapes.extraLarge
        val pressed = if (springyMotion) MaterialTheme.shapes.medium else square
        FilledTonalIconButton(
            onClick = previous::onClick,
            enabled = previous.isEnabled,
            shapes = IconButtonShapes(square, pressed),
            modifier = Modifier.weight(1f).height(72.dp),
        ) {
            Icon(
                painterResource(R.drawable.ic_skip_previous_filled),
                stringResource(R.string.previous),
            )
        }
        val playLabel = stringResource(if (playPause.showPlay) R.string.play else R.string.pause)
        val colors = MaterialTheme.colorScheme
        FilledIconToggleButton(
            checked = !playPause.showPlay,
            onCheckedChange = { playPause.onClick() },
            enabled = playPause.isEnabled,
            shapes = IconToggleButtonShapes(if (springyMotion) CircleShape else square, pressed, square),
            colors =
                IconButtonDefaults.filledIconToggleButtonColors(
                    containerColor = colors.primary,
                    contentColor = colors.onPrimary,
                    checkedContainerColor = colors.primary,
                    checkedContentColor = colors.onPrimary,
                ),
            modifier =
                Modifier.weight(1.5f).fillMaxHeight().clearAndSetSemantics {
                    // The label says what it does, so "on" and "off" would only confuse.
                    contentDescription = playLabel
                    role = Role.Button
                    onClick {
                        playPause.onClick()
                        true
                    }
                },
        ) {
            Icon(
                painterResource(
                    if (playPause.showPlay) R.drawable.ic_play_arrow_filled
                    else R.drawable.ic_pause_filled
                ),
                contentDescription = null,
                Modifier.size(36.dp),
            )
        }
        FilledTonalIconButton(
            onClick = next::onClick,
            enabled = next.isEnabled,
            shapes = IconButtonShapes(square, pressed),
            modifier = Modifier.weight(1f).height(72.dp),
        ) {
            Icon(painterResource(R.drawable.ic_skip_next_filled), stringResource(R.string.next))
        }
        IconToggleButton(
            checked = repeat.repeatModeState != Player.REPEAT_MODE_OFF,
            onCheckedChange = { repeat.onClick() },
            enabled = repeat.isEnabled,
            colors =
                IconButtonDefaults.iconToggleButtonColors(
                    checkedContainerColor = MaterialTheme.colorScheme.secondaryContainer,
                    checkedContentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                ),
        ) {
            Icon(
                painterResource(
                    if (repeat.repeatModeState == Player.REPEAT_MODE_ONE) R.drawable.ic_repeat_one
                    else R.drawable.ic_repeat
                ),
                stringResource(R.string.repeat),
            )
        }
    }
}

@Composable
fun ShuffleButton(player: Player?) {
    val state = rememberShuffleButtonState(player)
    IconToggleButton(
        checked = state.shuffleOn,
        onCheckedChange = { state.onClick() },
        enabled = state.isEnabled,
        colors =
            IconButtonDefaults.iconToggleButtonColors(
                checkedContainerColor = MaterialTheme.colorScheme.secondaryContainer,
                checkedContentColor = MaterialTheme.colorScheme.onSecondaryContainer,
            ),
    ) {
        Icon(painterResource(R.drawable.ic_shuffle), stringResource(R.string.shuffle))
    }
}
