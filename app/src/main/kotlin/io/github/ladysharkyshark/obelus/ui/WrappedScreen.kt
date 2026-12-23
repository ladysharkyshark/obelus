package io.github.ladysharkyshark.obelus.ui

import android.text.format.DateFormat
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.Player
import io.github.ladysharkyshark.obelus.R
import io.github.ladysharkyshark.obelus.library.DayTotal
import io.github.ladysharkyshark.obelus.library.ListeningTime
import io.github.ladysharkyshark.obelus.library.Span
import io.github.ladysharkyshark.obelus.library.Wrapped
import io.github.ladysharkyshark.obelus.library.WrappedPeriod
import io.github.ladysharkyshark.obelus.library.wrapped
import io.github.ladysharkyshark.obelus.library.wrappedPeriods
import io.github.ladysharkyshark.obelus.obelus
import io.github.ladysharkyshark.obelus.playback.play
import io.github.ladysharkyshark.obelus.playback.shuffle
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.absoluteValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext

/** A look back at a month or year, one card at a time. */
@Composable
fun WrappedScreen(
    period: WrappedPeriod,
    player: Player?,
    open: (Screen) -> Unit,
    back: () -> Unit,
) {
    val app = LocalContext.current.obelus
    val today = remember { LocalDate.now() }
    // Loaded once, so that nothing moves around while someone looks at it and music plays.
    val loaded by
        produceState<Wrapped?>(null, period) {
            value =
                withContext(Dispatchers.Default) {
                    app.database.wrapped(
                        period,
                        today,
                        app.albums.filterNotNull().first(),
                        app.artists.filterNotNull().first(),
                        app.settings.playRule.first(),
                        app.settings.countAsleep.first(),
                    )
                }
        }

    Column {
        BackHeader(back, wrappedTitle(period, today))
        val wrapped = loaded ?: return@Column
        if (wrapped.listenedMs == 0L) {
            EmptyPage(stringResource(R.string.wrapped_empty))
            return@Column
        }
        val cards =
            remember(wrapped) {
                buildList<@Composable () -> Unit> {
                    add { TimeCard(period, wrapped) }
                    if (wrapped.artists.isNotEmpty()) {
                        add {
                            WinnerCard(R.string.wrapped_artist, wrapped.artists) {
                                open(Screen.Artist(it))
                            }
                        }
                    }
                    if (wrapped.albums.isNotEmpty()) {
                        add {
                            WinnerCard(R.string.wrapped_album, wrapped.albums) {
                                open(Screen.Album(it))
                            }
                        }
                    }
                    add { SongsCard(wrapped, player) }
                    if (wrapped.genres.isNotEmpty()) {
                        add {
                            WinnerCard(R.string.wrapped_genre, wrapped.genres) {
                                open(Screen.Genre(it))
                            }
                        }
                    }
                    if (wrapped.newArtists.isNotEmpty()) add { NewArtistsCard(wrapped, open) }
                    if (wrapped.days.isNotEmpty()) add { HoursCard(wrapped) }
                }
            }
        val pager = rememberPagerState { cards.size }
        val saver = rememberPictureSaver()
        Box(Modifier.weight(1f)) {
            HorizontalPager(
                pager,
                contentPadding = PaddingValues(horizontal = pagePadding),
                pageSpacing = 8.dp,
            ) {
                cards[it]()
            }
            PictureHost(saver, Modifier.align(Alignment.BottomCenter))
        }
        Box(Modifier.fillMaxWidth().padding(horizontal = 4.dp)) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.align(Alignment.Center),
            ) {
                repeat(cards.size) {
                    val colors = MaterialTheme.colorScheme
                    Box(
                        Modifier.size(8.dp)
                            .background(
                                if (it == pager.currentPage) colors.primary
                                else colors.outlineVariant,
                                CircleShape,
                            )
                    )
                }
            }
            val title = wrappedTitle(period, today)
            SaveButton(
                onSaveCard = { saver.save(listOf(Picture(title, cards[pager.currentPage]))) },
                onSaveAll = { saver.save(cards.map { Picture(title, it) }) },
                modifier = Modifier.align(Alignment.CenterEnd),
            )
        }
    }
}

@Composable
private fun SaveButton(
    onSaveCard: () -> Unit,
    onSaveAll: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var isOpen by remember { mutableStateOf(false) }
    Box(modifier) {
        IconButton(onClick = { isOpen = true }) {
            Icon(painterResource(R.drawable.ic_image), stringResource(R.string.save_picture))
        }
        DropdownMenu(isOpen, onDismissRequest = { isOpen = false }) {
            DropdownMenuItem(
                text = { Text(stringResource(R.string.save_card)) },
                onClick = {
                    isOpen = false
                    onSaveCard()
                },
            )
            DropdownMenuItem(
                text = { Text(stringResource(R.string.save_all_cards)) },
                onClick = {
                    isOpen = false
                    onSaveAll()
                },
            )
        }
    }
}

/** Every month and year there is something to say about. */
@Composable
fun AllWrappedScreen(open: (Screen) -> Unit, back: () -> Unit) {
    val today = remember { LocalDate.now() }
    val periods = rememberWrappedPeriods()
    Column {
        BackHeader(back, stringResource(R.string.wrapped))
        LazyColumn(
            contentPadding = PaddingValues(horizontal = pagePadding),
            modifier = Modifier.fillMaxSize(),
        ) {
            items(periods.orEmpty(), key = { "$it" }) { period ->
                // Months belong to the year above them.
                val place =
                    if (period.isYear) Modifier.padding(top = 16.dp)
                    else Modifier.padding(start = 24.dp)
                Box(place) { WrappedRow(period, today) { open(Screen.Wrapped(period)) } }
            }
        }
    }
}

/** Newest first, or null until they are loaded. */
@Composable
fun rememberWrappedPeriods(): List<WrappedPeriod>? {
    val app = LocalContext.current.obelus
    val database = app.database
    val asleep by
        app.settings.countAsleep.collectAsStateWithLifecycle(app.settings.countAsleep.default)
    val periods by
        remember(asleep) {
                val all = Span.ALL
                combine(
                        database.listening().timePerDay(all.since, all.until, asleep),
                        database.imports().months(all.importedSince, all.importedUntil),
                    ) { days, imported ->
                        wrappedPeriods(days, imported).map { (period) -> period }
                    }
                    .flowOn(Dispatchers.Default)
            }
            .collectAsStateWithLifecycle(null)
    return periods
}

@Composable
fun WrappedRow(period: WrappedPeriod, today: LocalDate, onClick: () -> Unit) {
    val daysLeft = period.daysLeft(today)
    LinkRow(
        title = wrappedTitle(period, today),
        detail =
            if (daysLeft == 0) null
            else pluralStringResource(R.plurals.wrapped_days_left, daysLeft, daysLeft),
        onClick = onClick,
    )
}

@Composable
private fun wrappedTitle(period: WrappedPeriod, today: LocalDate): String =
    if (period.daysLeft(today) == 0) name(period)
    else stringResource(R.string.wrapped_so_far, name(period))

/** "December 2026" or "2026" */
fun name(period: WrappedPeriod): String =
    if (period.isYear) "${period.year}"
    else period.start.format(DateTimeFormatter.ofPattern("LLLL yyyy"))

/** A card that fills the page, in the colors of [artwork]. In a picture, it is as high as needed. */
@Composable
private fun WrappedCard(
    title: Int,
    artwork: String?,
    content: @Composable ColumnScope.() -> Unit,
) {
    val scroll =
        if (LocalPicture.current == null) Modifier.verticalScroll(rememberScrollState())
        else Modifier
    CoverTheme(artwork) {
        Surface(
            color = MaterialTheme.colorScheme.primaryContainer,
            shape = MaterialTheme.shapes.extraLarge,
            modifier = Modifier.fillMaxSize(),
        ) {
            Column(
                verticalArrangement = Arrangement.spacedBy(16.dp),
                modifier = scroll.padding(24.dp),
            ) {
                Text(stringResource(title), style = MaterialTheme.typography.titleLarge)
                content()
            }
        }
    }
}

@Composable
private fun TimeCard(period: WrappedPeriod, wrapped: Wrapped) {
    WrappedCard(R.string.wrapped_time, artwork = null) {
        Text(longTime(wrapped.listenedMs), style = MaterialTheme.typography.displayMedium)
        if (wrapped.previousMs != null) {
            val difference = wrapped.listenedMs - wrapped.previousMs
            Text(
                stringResource(
                    if (difference >= 0) R.string.wrapped_more else R.string.wrapped_less,
                    longTime(difference.absoluteValue),
                    name(period.previous),
                ),
                style = MaterialTheme.typography.titleMedium,
            )
        }
        // Imported plays may only be known by a longer time than the bars stand for.
        if (wrapped.bars.any { it.second > 0 }) Chart(wrapped.bars)
        val counts =
            listOf(
                pluralStringResource(R.plurals.plays, wrapped.plays, wrapped.plays),
                songCount(wrapped.songs.size),
                albumCount(wrapped.albums.size),
                pluralStringResource(
                    R.plurals.artists,
                    wrapped.artists.size,
                    wrapped.artists.size,
                ),
            )
        for (count in counts) Text(count, style = MaterialTheme.typography.headlineSmall)
        if (wrapped.importedPlays > 0) {
            Text(
                pluralStringResource(
                    if (period.isYear) R.plurals.imported_in_stats else R.plurals.imported_in_month,
                    wrapped.importedPlays,
                    wrapped.importedPlays,
                ),
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}

/** The first one of [entries] in large, and four more. */
@Composable
private fun WinnerCard(title: Int, entries: List<ListeningTime>, open: (key: String) -> Unit) {
    val first = entries.first()
    WrappedCard(title, first.artwork) {
        Column(
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier =
                Modifier.fillMaxWidth()
                    .clip(MaterialTheme.shapes.large)
                    .clickable(enabled = first.key != null) { first.key?.let(open) },
        ) {
            if (first.artwork != null) {
                Cover(
                    first.artwork,
                    Modifier.widthIn(max = 280.dp).align(Alignment.CenterHorizontally),
                    corner = if (first.artist == null) 140.dp else 24.dp,
                )
            }
            Text(first.name, style = MaterialTheme.typography.displaySmall)
            if (first.artist != null) {
                Text(first.artist, style = MaterialTheme.typography.titleMedium)
            }
            Text(longTime(first.listenedMs), style = MaterialTheme.typography.titleMedium)
        }
        for (entry in entries.drop(1).take(4)) TopRow(entry, first.listenedMs, open)
    }
}

@Composable
private fun SongsCard(wrapped: Wrapped, player: Player?) {
    val songs = wrapped.songs.take(10)
    WrappedCard(R.string.wrapped_songs, songs.first().song?.artwork) {
        val playable = songs.mapNotNull { it.song }
        if (LocalPicture.current == null) {
            PlayButtons(
                onPlay = { player?.play(playable) },
                onShuffle = { player?.shuffle(playable) },
                enabled = player != null && playable.isNotEmpty(),
            )
        }
        for (heard in songs) {
            TopRow(
                name = heard.title,
                artist = heard.artist,
                artwork = heard.song?.artwork,
                corner = 8.dp,
                trailing = pluralStringResource(R.plurals.plays, heard.plays, heard.plays),
                // All can be zero, because short listening isn't a play.
                share = heard.plays.toFloat() / songs.first().plays.coerceAtLeast(1),
                onClick =
                    heard.song?.let { song ->
                        { player?.play(playable, playable.indexOf(song)) }
                    },
            )
        }
    }
}

@Composable
private fun NewArtistsCard(wrapped: Wrapped, open: (Screen) -> Unit) {
    val artists = wrapped.newArtists
    WrappedCard(R.string.wrapped_new, artists.first().artwork) {
        Text(
            pluralStringResource(R.plurals.artists, artists.size, artists.size),
            style = MaterialTheme.typography.displaySmall,
        )
        Text(
            stringResource(R.string.wrapped_new_note),
            style = MaterialTheme.typography.bodyMedium,
        )
        for (artist in artists.take(10)) {
            TopRow(artist, artists.first().listenedMs) { open(Screen.Artist(it)) }
        }
    }
}

@Composable
private fun HoursCard(wrapped: Wrapped) {
    val context = LocalContext.current
    // Not the first one, whose color most other cards already have.
    WrappedCard(R.string.wrapped_hours, wrapped.artists.getOrNull(1)?.artwork) {
        val hour = DateTimeFormatter.ofPattern(if (DateFormat.is24HourFormat(context)) "H" else "h a")
        Chart(
            wrapped.hours.mapIndexed { index, listened ->
                (if (index % 6 == 0) LocalTime.of(index, 0).format(hour) else "") to listened
            }
        )
        val streak = wrapped.longestStreak
        val facts =
            listOfNotNull(
                wrapped.busiestDay?.let {
                    stringResource(R.string.wrapped_busiest_day, name(it), longTime(it.listenedMs))
                },
                pluralStringResource(R.plurals.wrapped_days, wrapped.days.size, wrapped.days.size),
                pluralStringResource(R.plurals.wrapped_streak, streak, streak),
            )
        for (fact in facts) Text(fact, style = MaterialTheme.typography.titleLarge)
        if (wrapped.importedPlays > 0) {
            Text(
                stringResource(R.string.wrapped_hours_note),
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}

/** "Saturday, December 19" */
private fun name(day: DayTotal): String {
    val pattern = DateFormat.getBestDateTimePattern(Locale.getDefault(), "EEEEdMMMM")
    return LocalDate.parse(day.day).format(DateTimeFormatter.ofPattern(pattern))
}
