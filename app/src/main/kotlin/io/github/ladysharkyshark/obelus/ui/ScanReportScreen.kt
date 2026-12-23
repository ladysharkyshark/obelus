package io.github.ladysharkyshark.obelus.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateSetOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.ladysharkyshark.obelus.R
import io.github.ladysharkyshark.obelus.library.ScanFinding
import io.github.ladysharkyshark.obelus.obelus

/** Everything odd that the scanner noticed, with the most serious things first. */
@Composable
fun ScanReportScreen(back: () -> Unit) {
    val app = LocalContext.current.obelus
    val folder by app.settings.libraryFolder.collectAsStateWithLifecycle(null)
    val findings by remember { app.database.library().findings() }.collectAsStateWithLifecycle(null)

    Column {
        BackHeader(back, stringResource(R.string.scan_report_title))
        val headings = remember(findings) { findings?.groupBy { it.heading } } ?: return@Column
        // Closed at first, because the harmless kinds can have thousands of entries.
        val openHeadings = remember { mutableStateSetOf<String>() }
        LazyColumn(contentPadding = PaddingValues(bottom = pagePadding)) {
            for ((heading, entries) in headings) {
                val isOpen = heading in openHeadings
                item(key = heading) {
                    ListItem(
                        headlineContent = { Text(heading) },
                        trailingContent = { Text("${entries.size}") },
                        leadingContent = {
                            Icon(
                                painterResource(
                                    if (isOpen) R.drawable.ic_keyboard_arrow_down
                                    else R.drawable.ic_keyboard_arrow_right
                                ),
                                contentDescription = null,
                            )
                        },
                        modifier =
                            Modifier.clickable {
                                if (isOpen) openHeadings -= heading else openHeadings += heading
                            },
                    )
                    HorizontalDivider()
                }
                if (isOpen) {
                    // The same thing on several songs of a folder is one entry.
                    val groups = entries.groupBy { it.detail to it.path.substringBeforeLast('/') }
                    items(groups.values.toList(), key = { it.first().id }) {
                        FindingRow(it, folder)
                    }
                }
            }
        }
    }
}

@Composable
private fun FindingRow(findings: List<ScanFinding>, folder: String?) {
    val (path, detail) = findings.first().run { path.removePrefix("$folder/") to detail }
    Column(Modifier.padding(horizontal = 24.dp, vertical = 8.dp)) {
        if (detail.isNotEmpty()) Text(detail, style = MaterialTheme.typography.bodyMedium)
        Text(
            if (findings.size == 1) path
            else "${path.substringBeforeLast('/')} (${songCount(findings.size)})",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
