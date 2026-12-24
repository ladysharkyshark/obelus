package io.github.ladysharkyshark.obelus.ui

import android.content.Context
import android.content.Intent
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.ladysharkyshark.obelus.Log
import io.github.ladysharkyshark.obelus.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Android refuses to pass on more than about 500,000 characters. */
private const val MAX_SHARED = 200_000

/** What Obelus did in the background, and what went wrong. */
@Composable
fun LogScreen(back: () -> Unit) {
    val context = LocalContext.current
    val changes by Log.changes.collectAsStateWithLifecycle()
    val entries by
        produceState<List<String>?>(null, changes) {
            value = withContext(Dispatchers.IO) { Log.entries().asReversed() }
        }
    Column {
        BackHeader(back, stringResource(R.string.log)) {
            val isEmpty = entries.isNullOrEmpty()
            TextButton(onClick = Log::clear, enabled = !isEmpty) {
                Text(stringResource(R.string.log_clear))
            }
            TextButton(onClick = { context.share(entries.orEmpty()) }, enabled = !isEmpty) {
                Text(stringResource(R.string.share))
            }
        }
        val shown = entries ?: return@Column
        if (shown.isEmpty()) {
            EmptyPage(stringResource(R.string.log_empty))
            return@Column
        }
        SettingsNote(stringResource(R.string.log_note))
        SelectionContainer {
            LazyColumn(contentPadding = PaddingValues(bottom = pagePadding)) {
                items(shown) {
                    Text(
                        it,
                        style = MaterialTheme.typography.bodySmall,
                        fontFamily = FontFamily.Monospace,
                        modifier = Modifier.padding(horizontal = pagePadding, vertical = 4.dp),
                    )
                }
            }
        }
    }
}

/** The [entries] are newest first, but others expect a log in the order in which it was written. */
private fun Context.share(entries: List<String>) {
    var length = 0
    val latest =
        entries.takeWhile {
            length += it.length + 1
            length < MAX_SHARED
        }
    val intent =
        Intent(Intent.ACTION_SEND)
            .setType("text/plain")
            .putExtra(Intent.EXTRA_TEXT, latest.asReversed().joinToString("\n"))
    startActivity(Intent.createChooser(intent, null))
}
