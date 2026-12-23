package io.github.ladysharkyshark.obelus.ui

import android.text.format.DateUtils
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.ladysharkyshark.obelus.R
import io.github.ladysharkyshark.obelus.library.ListeningTime
import io.github.ladysharkyshark.obelus.library.Period
import io.github.ladysharkyshark.obelus.library.WrappedPeriod
import io.github.ladysharkyshark.obelus.library.bars
import io.github.ladysharkyshark.obelus.library.topAlbums
import io.github.ladysharkyshark.obelus.library.topArtists
import io.github.ladysharkyshark.obelus.obelus
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flowOn

@Composable
fun StatsScreen(open: (Screen) -> Unit) {
    val app = LocalContext.current.obelus
    val dao = app.database.listening()
    var period by rememberSaveable { mutableStateOf(Period.Month) }
    val today = LocalDate.now()
    val span = remember(period, today) { period.span(today) }
    val asleep by
        app.settings.countAsleep.collectAsStateWithLifecycle(app.settings.countAsleep.default)
    val days by
        remember(span, asleep) { dao.timePerDay(span.since, span.until, asleep) }
            .collectAsStateWithLifecycle(null)
    val imported by
        remember(span) { app.database.imports().months(span.importedSince, span.importedUntil) }
            .collectAsStateWithLifecycle(null)
    val playRule by app.settings.playRule.collectAsStateWithLifecycle(app.settings.playRule.default)
    val plays by
        remember(span, playRule, asleep) {
                dao.playCount(span.since, playRule.ms, playRule.percent, asleep)
            }
            .collectAsStateWithLifecycle(0)
    val top by
        remember(span, playRule, asleep) {
                combine(
                        app.artists.filterNotNull(),
                        app.albums.filterNotNull(),
                        dao.heard(
                            span.since,
                            span.until,
                            span.importedSince,
                            span.importedUntil,
                            playRule.ms,
                            playRule.percent,
                            asleep,
                        ),
                    ) { artists, albums, heard ->
                        topArtists(artists, heard).take(5) to topAlbums(albums, heard).take(5)
                    }
                    .flowOn(Dispatchers.Default)
            }
            .collectAsStateWithLifecycle(emptyList<ListeningTime>() to emptyList())
    val (artists, albums) = top
    val topGenres by
        remember(span, asleep) {
                dao.topGenres(
                    span.since,
                    span.until,
                    span.importedSince,
                    span.importedUntil,
                    limit = 5,
                    asleep,
                )
            }
            .collectAsStateWithLifecycle(emptyList())
    val genres = topGenres

    val saver = rememberPictureSaver()
    val currentDays = days
    val currentImported = imported
    // Null until it is known.
    val total =
        if (currentDays == null || currentImported == null) null
        else currentDays.sumOf { it.listenedMs } + currentImported.sumOf { it.listenedMs }
    val importedPlays = currentImported.orEmpty().sumOf { it.plays }
    val allPlays = plays + importedPlays
    val chart = bars(period, currentDays.orEmpty(), currentImported.orEmpty(), today)
    val importedNote =
        if (period == Period.Month) R.plurals.imported_in_month else R.plurals.imported_in_stats
    // Also for the picture, which stays as it was when it was asked for: nothing in here may read
    // the state above, only what was taken from it.
    val cards: @Composable () -> Unit = {
        StatsCard {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    longTime(total ?: 0),
                    style = MaterialTheme.typography.headlineMedium,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    pluralStringResource(R.plurals.plays, allPlays, allPlays),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Chart(chart)
            if (importedPlays > 0) {
                Text(
                    pluralStringResource(importedNote, importedPlays, importedPlays),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        TopCard(R.string.top_artists, artists) { open(Screen.Artist(it)) }
        TopCard(R.string.top_albums, albums) { open(Screen.Album(it)) }
        TopCard(R.string.top_genres, genres) { open(Screen.Genre(it)) }
    }

    Box {
        Column {
            PageHeader(stringResource(R.string.stats))
            Column(
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier =
                    Modifier.verticalScroll(rememberScrollState())
                        .padding(horizontal = pagePadding)
                        // The button is never in the way of the last line.
                        .padding(bottom = 88.dp),
            ) {
                PeriodButtons(period) { period = it }
                if (total == null) return@Column
                if (total > 0) cards()
                else Text(stringResource(R.string.no_stats), Modifier.padding(vertical = 16.dp))
                WrappedLinks(today, open)
            }
        }
        // The button moves up while there is a message.
        Column(
            horizontalAlignment = Alignment.End,
            modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth(),
        ) {
            if (total != null && total > 0) {
                val title = pictureTitle(period, today)
                FloatingActionButton(
                    onClick = { saver.save(listOf(Picture(title, cards))) },
                    modifier = Modifier.padding(pagePadding),
                ) {
                    Icon(
                        painterResource(R.drawable.ic_image),
                        stringResource(R.string.save_picture),
                    )
                }
            }
            PictureHost(saver)
        }
    }
}

/** Unlike "Week" or "Month", it still says which one it was in a year. */
@Composable
private fun pictureTitle(period: Period, today: LocalDate): String =
    when (period) {
        Period.Week -> {
            val start = period.start(today)
            val zone = ZoneId.systemDefault()
            DateUtils.formatDateRange(
                LocalContext.current,
                start.atStartOfDay(zone).toInstant().toEpochMilli(),
                // The end isn't part of it.
                start.plusWeeks(1).atStartOfDay(zone).toInstant().toEpochMilli(),
                DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_YEAR,
            )
        }
        Period.Month -> name(WrappedPeriod(today.year, today.monthValue))
        Period.Year -> name(WrappedPeriod(today.year, 0))
        Period.All -> stringResource(R.string.picture_all_time)
    }

@Composable
private fun TopCard(title: Int, entries: List<ListeningTime>, open: (key: String) -> Unit) {
    if (entries.isEmpty()) return
    StatsCard {
        Text(stringResource(title), style = MaterialTheme.typography.titleMedium)
        for (entry in entries) TopRow(entry, entries.first().listenedMs, open)
    }
}

/** Leads to the latest month and year, whether they are over or not, and to all earlier ones. */
@Composable
private fun WrappedLinks(today: LocalDate, open: (Screen) -> Unit) {
    val periods = rememberWrappedPeriods() ?: return
    if (periods.isEmpty()) return
    // The one that goes on, and the last one that is over. Months first.
    val latest =
        listOf(false, true).flatMap { isYear ->
            val (over, current) =
                periods.filter { it.isYear == isYear }.partition { it.daysLeft(today) == 0 }
            current.take(1) + over.take(1)
        }
    StatsCard {
        Text(stringResource(R.string.wrapped), style = MaterialTheme.typography.titleMedium)
        for (period in latest) WrappedRow(period, today) { open(Screen.Wrapped(period)) }
        if (periods.size > latest.size) {
            LinkRow(stringResource(R.string.wrapped_all), null) { open(Screen.AllWrapped) }
        }
    }
}

@Composable
private fun PeriodButtons(selected: Period, onSelect: (Period) -> Unit) {
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
        for (period in Period.entries) {
            SegmentedButton(
                selected = period == selected,
                onClick = { onSelect(period) },
                shape = SegmentedButtonDefaults.itemShape(period.ordinal, Period.entries.size),
                icon = {},
            ) {
                Text(
                    stringResource(
                        when (period) {
                            Period.Week -> R.string.week
                            Period.Month -> R.string.month
                            Period.Year -> R.string.year
                            Period.All -> R.string.all_time
                        }
                    )
                )
            }
        }
    }
}

@Composable
fun StatsCard(content: @Composable () -> Unit) {
    Card(
        shape = MaterialTheme.shapes.extraLarge,
        colors = CardDefaults.cardColors(MaterialTheme.colorScheme.surfaceContainerHigh),
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.fillMaxWidth().padding(16.dp),
        ) {
            content()
        }
    }
}

/** One bar per day, month or year. The longest one stands out. */
@Composable
fun Chart(bars: List<Pair<String, Long>>) {
    val longest = bars.maxOf { it.second }.coerceAtLeast(1)
    // The numbers are in the total above. A screen reader would read out only the labels.
    Row(
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        modifier = Modifier.fillMaxWidth().clearAndSetSemantics {},
    ) {
        for ((label, listened) in bars) {
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                Box(Modifier.height(96.dp), contentAlignment = Alignment.BottomCenter) {
                    val colors = MaterialTheme.colorScheme
                    Box(
                        Modifier.fillMaxWidth(0.8f)
                            .fillMaxHeight((listened.toFloat() / longest).coerceAtLeast(0.02f))
                            .background(
                                when (listened) {
                                    0L -> colors.outlineVariant
                                    longest -> colors.primary
                                    else -> colors.primary.copy(alpha = 0.55f)
                                },
                                RoundedCornerShape(3.dp),
                            )
                    )
                }
                Text(
                    label,
                    style = MaterialTheme.typography.labelSmall,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Visible,
                )
            }
        }
    }
}

/** An artist, album or genre. Tapping it opens its page with its key, if it still has one. */
@Composable
fun TopRow(entry: ListeningTime, longest: Long, open: (key: String) -> Unit) {
    TopRow(
        name = entry.name,
        artist = entry.artist,
        artwork = entry.artwork,
        // Artists are round.
        corner = if (entry.artist == null) 20.dp else 8.dp,
        trailing = longTime(entry.listenedMs),
        share = entry.listenedMs.toFloat() / longest,
        onClick = entry.key?.let { { open(it) } },
    )
}

/** The length of its bar is the [share] of whatever is at the top of the list. */
@Composable
fun TopRow(
    name: String,
    artist: String?,
    artwork: String?,
    corner: Dp,
    trailing: String,
    share: Float,
    onClick: (() -> Unit)?,
) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
        modifier =
            // Larger corners would cut off the end of the bar.
            Modifier.clip(MaterialTheme.shapes.extraSmall)
                .clickable(enabled = onClick != null) { onClick?.invoke() },
    ) {
        if (artwork != null) Cover(artwork, Modifier.size(40.dp), corner)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    name,
                    style = MaterialTheme.typography.bodyLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    trailing,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (artist != null) {
                Text(
                    artist,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Box(
                Modifier.fillMaxWidth(share)
                    .height(6.dp)
                    .background(MaterialTheme.colorScheme.primary, CircleShape)
            )
        }
    }
}

/** A line of a card that opens another page. */
@Composable
fun LinkRow(title: String, detail: String?, onClick: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier =
            Modifier.fillMaxWidth()
                .clip(MaterialTheme.shapes.medium)
                .clickable(onClick = onClick)
                .heightIn(min = 48.dp),
    ) {
        SongText(title, detail, Modifier.weight(1f))
        Icon(
            painterResource(R.drawable.ic_keyboard_arrow_right),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
