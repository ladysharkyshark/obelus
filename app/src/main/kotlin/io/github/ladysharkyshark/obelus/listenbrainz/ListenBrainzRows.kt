package io.github.ladysharkyshark.obelus.listenbrainz

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.ladysharkyshark.obelus.R
import io.github.ladysharkyshark.obelus.Settings
import io.github.ladysharkyshark.obelus.obelus
import io.github.ladysharkyshark.obelus.ui.Condition
import io.github.ladysharkyshark.obelus.ui.SettingsButton
import io.github.ladysharkyshark.obelus.ui.SettingsRow
import io.github.ladysharkyshark.obelus.ui.switchRow
import kotlinx.coroutines.launch

/** The rows of the settings page about sending plays and favorites to ListenBrainz. */
fun listenBrainzRows(settings: Settings): Array<SettingsRow<*>> {
    val whileOn =
        Condition(settings.sendListens) {
            getString(
                R.string.no_effect_while_either_off,
                getString(R.string.use_internet),
                getString(R.string.listenbrainz_listens),
            )
        }
    return arrayOf(
        switchRow(
            R.string.listenbrainz_listens,
            R.string.listenbrainz_listens_summary,
            settings.listenBrainzListens,
            Condition(settings.internet) {
                getString(R.string.no_effect_while_off, getString(R.string.use_internet))
            },
        ),
        SettingsRow<Unit>(
            R.string.listenbrainz_account,
            settings.listenBrainzListens.level!!,
            words = { listOf(getString(R.string.listenbrainz_token)) },
            condition = whileOn,
        ) {
            AccountButton()
        },
        switchRow(
            R.string.listenbrainz_loves,
            R.string.listenbrainz_loves_summary,
            settings.listenBrainzLoves,
            whileOn,
        ),
    )
}

@Composable
private fun AccountButton() {
    val app = LocalContext.current.obelus
    val account by app.listenSender.account.collectAsStateWithLifecycle(null)
    val waiting by app.listenSender.waiting.collectAsStateWithLifecycle(0)
    var isOpen by rememberSaveable { mutableStateOf(false) }
    val name = account?.userName
    val isConnected = account?.isRefused == false
    SettingsButton(
        stringResource(R.string.listenbrainz_account),
        when {
            name == null -> stringResource(R.string.listenbrainz_account_none)
            !isConnected -> stringResource(R.string.listenbrainz_account_refused, name)
            waiting == 0 -> stringResource(R.string.listenbrainz_account_done, name)
            else ->
                pluralStringResource(R.plurals.listenbrainz_account_waiting, waiting, name, waiting)
        },
    ) {
        isOpen = true
    }
    if (!isOpen) return
    if (name != null && isConnected) DisconnectDialog(name) { isOpen = false }
    else ConnectDialog { isOpen = false }
}

@Composable
private fun ConnectDialog(close: () -> Unit) {
    val app = LocalContext.current.obelus
    val browser = LocalUriHandler.current
    val scope = rememberCoroutineScope()
    // Not saveable, because Android would then keep a copy of it.
    var token by remember { mutableStateOf("") }
    var isAsking by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<Int?>(null) }
    fun connect() {
        if (isAsking || token.isBlank()) return
        isAsking = true
        scope.launch {
            when (app.listenSender.connect(token.trim())) {
                ConnectResult.Connected -> close()
                ConnectResult.WrongToken -> problem = R.string.listenbrainz_wrong_token
                ConnectResult.Unreachable -> problem = R.string.listenbrainz_unreachable
            }
            isAsking = false
        }
    }
    AlertDialog(
        onDismissRequest = close,
        title = { Text(stringResource(R.string.listenbrainz_connect_title)) },
        text = {
            Column {
                Text(stringResource(R.string.listenbrainz_connect_text))
                TextButton(onClick = { browser.openUri("https://listenbrainz.org/settings/") }) {
                    Text(stringResource(R.string.listenbrainz_open_settings))
                }
                OutlinedTextField(
                    value = token,
                    onValueChange = {
                        token = it
                        problem = null
                    },
                    label = { Text(stringResource(R.string.listenbrainz_token)) },
                    supportingText = problem?.let { { Text(stringResource(it)) } },
                    isError = problem != null,
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions =
                        KeyboardOptions(
                            keyboardType = KeyboardType.Password,
                            imeAction = ImeAction.Done,
                        ),
                    keyboardActions = KeyboardActions(onDone = { connect() }),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            TextButton(onClick = ::connect, enabled = token.isNotBlank() && !isAsking) {
                Text(stringResource(R.string.listenbrainz_connect))
            }
        },
        dismissButton = {
            TextButton(onClick = close) { Text(stringResource(R.string.cancel)) }
        },
    )
}

@Composable
private fun DisconnectDialog(name: String, close: () -> Unit) {
    val app = LocalContext.current.obelus
    AlertDialog(
        onDismissRequest = close,
        title = { Text(stringResource(R.string.listenbrainz_disconnect_title, name)) },
        text = { Text(stringResource(R.string.listenbrainz_disconnect_text)) },
        confirmButton = {
            TextButton(
                onClick = {
                    close()
                    app.scope.launch { app.listenSender.disconnect() }
                }
            ) {
                Text(stringResource(R.string.listenbrainz_disconnect))
            }
        },
        dismissButton = {
            TextButton(onClick = close) { Text(stringResource(R.string.cancel)) }
        },
    )
}
