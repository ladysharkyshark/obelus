package io.github.ladysharkyshark.obelus.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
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
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.ladysharkyshark.obelus.R
import io.github.ladysharkyshark.obelus.library.ListeningTime
import io.github.ladysharkyshark.obelus.library.Period
import io.github.ladysharkyshark.obelus.library.bars
import io.github.ladysharkyshark.obelus.library.topArtists
import io.github.ladysharkyshark.obelus.obelus
import java.time.LocalDate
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
    val since = remember(period, today) { period.startMillis(today) }
    val importedSince = remember(period, today) { period.importedSince(today) }
    val days by remember(since) { dao.timePerDay(since) }.collectAsStateWithLifecycle(null)
    val imported by
        remember(importedSince) { app.database.imports().months(importedSince) }
            .collectAsStateWithLifecycle(null)
    val playRule by app.settings.playRule.collectAsStateWithLifecycle(app.settings.playRule.default)
    val plays by
        remember(since, playRule) { dao.playCount(since, playRule.ms, playRule.percent) }
            .collectAsStateWithLifecycle(0)
    val artists by
        remember(since, importedSince) {
                combine(
                        app.artists.filterNotNull(),
                        dao.timePerAlbum(since, importedSince),
                    ) { artists, times ->
                        topArtists(artists, times, limit = 5)
                    }
                    .flowOn(Dispatchers.Default)
            }
            .collectAsStateWithLifecycle(emptyList())
    val genres by
        remember(since, importedSince) { dao.topGenres(since, importedSince, limit = 5) }
            .collectAsStateWithLifecycle(emptyList())

    Column {
        PageHeader(stringResource(R.string.stats))
        Column(
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier =
                Modifier.verticalScroll(rememberScrollState())
                    .padding(horizontal = pagePadding)
                    .padding(bottom = pagePadding),
        ) {
            PeriodButtons(period) { period = it }
            val currentDays = days ?: return@Column
            val currentImported = imported ?: return@Column
            val importedPlays = currentImported.sumOf { it.plays }
            val allPlays = plays + importedPlays
            val total =
                currentDays.sumOf { it.listenedMs } + currentImported.sumOf { it.listenedMs }
            if (total == 0L) {
                Text(stringResource(R.string.no_stats), Modifier.padding(vertical = 16.dp))
                return@Column
            }
            StatsCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        longTime(total),
                        style = MaterialTheme.typography.headlineMedium,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        pluralStringResource(R.plurals.plays, allPlays, allPlays),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Chart(bars(period, currentDays, currentImported, today))
                if (importedPlays > 0) {
                    Text(
                        pluralStringResource(
                            if (period == Period.Month) R.plurals.imported_in_month
                            else R.plurals.imported_in_stats,
                            importedPlays,
                            importedPlays,
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            if (artists.isNotEmpty()) {
                StatsCard {
                    Text(
                        stringResource(R.string.top_artists),
                        style = MaterialTheme.typography.titleMedium,
                    )
                    for (artist in artists) {
                        TopRow(artist, artists.first().listenedMs) {
                            open(Screen.Artist(artist.key))
                        }
                    }
                }
            }
            if (genres.isNotEmpty()) {
                StatsCard {
                    Text(
                        stringResource(R.string.top_genres),
                        style = MaterialTheme.typography.titleMedium,
                    )
                    for (genre in genres) {
                        TopRow(genre, genres.first().listenedMs) { open(Screen.Genre(genre.key)) }
                    }
                }
            }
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
private fun StatsCard(content: @Composable () -> Unit) {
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
private fun Chart(bars: List<Pair<String, Long>>) {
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

@Composable
private fun TopRow(entry: ListeningTime, longest: Long, onClick: () -> Unit) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.clip(MaterialTheme.shapes.medium).clickable(onClick = onClick),
    ) {
        if (entry.artwork != null) Cover(entry.artwork, Modifier.size(40.dp), corner = 20.dp)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row {
                Text(
                    entry.name,
                    style = MaterialTheme.typography.bodyLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    longTime(entry.listenedMs),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Box(
                Modifier.fillMaxWidth(entry.listenedMs.toFloat() / longest)
                    .height(6.dp)
                    .background(MaterialTheme.colorScheme.primary, CircleShape)
            )
        }
    }
}
