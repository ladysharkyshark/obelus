package io.github.ladysharkyshark.obelus.discord

import android.content.Intent
import android.content.pm.PackageManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.discord.socialsdk.rpc.IDiscordRpcService
import io.github.ladysharkyshark.obelus.R
import io.github.ladysharkyshark.obelus.Settings
import io.github.ladysharkyshark.obelus.obelus
import io.github.ladysharkyshark.obelus.ui.Choice
import io.github.ladysharkyshark.obelus.ui.Condition
import io.github.ladysharkyshark.obelus.ui.SettingsRow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The row of the settings page with the apps on this phone that can show the status. */
fun discordAppRow(settings: Settings) =
    SettingsRow(
        R.string.discord_app,
        settings.discordApp.level!!,
        settings.discordApp,
        label = { it ?: getString(R.string.discord_app_automatic) },
        words = { listOf(getString(R.string.discord_app_automatic)) },
        condition =
            Condition(settings.showOnDiscord) {
                getString(
                    R.string.no_effect_while_either_off,
                    getString(R.string.use_internet),
                    getString(R.string.discord_presence),
                )
            },
    ) {
        DiscordAppChoice()
    }

@Composable
private fun DiscordAppChoice() {
    val app = LocalContext.current.obelus
    val setting = app.settings.discordApp
    val current by setting.collectAsStateWithLifecycle(setting.default)
    /** Their names by package name. */
    val found by
        produceState(emptyMap<String, String>()) {
            value = withContext(Dispatchers.IO) { findDiscordApps(app.packageManager) }
        }
    // The chosen one may be gone.
    val options = (listOf(null, current) + found.keys).distinct()
    Choice(
        stringResource(R.string.discord_app),
        current,
        options,
        label = { option ->
            when (option) {
                null -> getString(R.string.discord_app_automatic)
                in found -> getString(R.string.discord_app_found, found[option], option)
                else -> option
            }
        },
    ) {
        app.scope.launch { setting.set(it) }
    }
}

/** Every app with the service, whatever its name. AndroidManifest.xml asks to see them. */
private fun findDiscordApps(packages: PackageManager): Map<String, String> =
    packages
        .queryIntentServices(
            Intent(IDiscordRpcService.DESCRIPTOR),
            PackageManager.ResolveInfoFlags.of(0),
        )
        .map { it.serviceInfo }
        .filter { it.exported }
        .associate { it.packageName to it.applicationInfo.loadLabel(packages).toString() }
