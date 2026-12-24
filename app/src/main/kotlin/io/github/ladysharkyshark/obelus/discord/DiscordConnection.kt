package io.github.ladysharkyshark.obelus.discord

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.IBinder
import android.os.RemoteException
import com.discord.socialsdk.rpc.IDiscordRpcCallback
import com.discord.socialsdk.rpc.IDiscordRpcConnection
import com.discord.socialsdk.rpc.IDiscordRpcService
import io.github.ladysharkyshark.obelus.Log
import java.io.IOException
import java.util.UUID
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject

private const val TAG = "DiscordConnection"

/** Discord's own app, and Revenge, which is a changed copy of it. */
val DISCORD_APPS = listOf("com.discord", "app.revenge")

/**
 * Talks to the Discord app on this phone, through the service that Discord's own Social SDK uses.
 * docs/discord.md explains it.
 */
class DiscordConnection(
    private val context: Context,
    private val applicationId: Long,
    /** The package names of the apps to try, in this order. */
    private val apps: Flow<List<String>>,
    private val firstPause: Duration = 15.seconds,
) {
    /**
     * Shows the latest of the [activities] for as long as this runs. Null shows nothing, and lets go
     * of Discord, so that it doesn't have to run.
     */
    suspend fun show(activities: Flow<JsonObject?>) = coroutineScope {
        val latest = activities.stateIn(this)
        combine(latest.map { it != null }, apps) { isShowing, apps -> apps.takeIf { isShowing } }
            .distinctUntilChanged()
            .collectLatest { if (it != null) keepConnected(it, latest.filterNotNull()) }
    }

    private suspend fun keepConnected(apps: List<String>, activities: Flow<JsonObject>) {
        var pause = firstPause
        while (true) {
            for (app in apps) {
                try {
                    connect(app, activities, onReady = { pause = firstPause })
                } catch (e: IOException) {
                    Log.w(TAG, "$app: $e")
                }
            }
            Log.w(TAG, "Trying again in $pause")
            delay(pause)
            pause = minOf(pause * 2, LONGEST_PAUSE)
        }
    }

    /** Only ends by failing with an [IOException], or by being canceled. */
    private suspend fun connect(
        app: String,
        activities: Flow<JsonObject>,
        onReady: () -> Unit,
    ) = coroutineScope {
        val service = CompletableDeferred<IDiscordRpcService>()
        val ready = CompletableDeferred<Unit>()
        val end = CompletableDeferred<String>()
        // Ends everything below as well.
        launch { throw IOException(end.await()) }

        val binding =
            object : ServiceConnection {
                override fun onServiceConnected(name: ComponentName, binder: IBinder) {
                    service.complete(IDiscordRpcService.Stub.asInterface(binder))
                }

                override fun onServiceDisconnected(name: ComponentName) {
                    end.complete("Discord ended")
                }

                override fun onBindingDied(name: ComponentName) {
                    end.complete("Discord was updated or removed")
                }

                override fun onNullBinding(name: ComponentName) {
                    end.complete("Discord doesn't let us connect")
                }
            }
        val callback =
            object : IDiscordRpcCallback.Stub() {
                override fun onFrame(frame: String?) {
                    try {
                        val answer = Json.parseToJsonElement(frame.orEmpty()).jsonObject
                        when (answer["evt"]?.jsonPrimitive?.contentOrNull) {
                            "READY" -> ready.complete(Unit)
                            "ERROR" -> Log.w(TAG, "Discord refused: ${answer["data"]}")
                        }
                    } catch (e: IllegalArgumentException) {
                        // It would go back to Discord otherwise, and nobody would see it here.
                        Log.w(TAG, "Discord sent something else: $e")
                    }
                }

                override fun onClose(code: Int, reason: String?) {
                    end.complete("Discord closed the connection: $code $reason")
                }
            }

        var connection: IDiscordRpcConnection? = null
        try {
            val intent = Intent(IDiscordRpcService.DESCRIPTOR).setPackage(app)
            val isFound =
                try {
                    context.bindService(intent, binding, Context.BIND_AUTO_CREATE)
                } catch (e: SecurityException) {
                    throw IOException(e)
                }
            if (!isFound) throw IOException("Not installed, or too old")
            withTimeoutOrNull(TIMEOUT) {
                val discord = service.await()
                call { connection = discord.connect(applicationId, RPC_VERSION, callback) }
                if (connection == null) throw IOException("Discord turned us away")
                ready.await()
            } ?: throw IOException("Discord doesn't answer")
            onReady()
            activities.collect { call { connection!!.sendFrame(setActivity(it)) } }
        } finally {
            withContext(NonCancellable) {
                try {
                    call {
                        connection?.sendFrame(setActivity(null))
                        connection?.disconnect()
                    }
                } catch (e: IOException) {
                    // It is gone already, and what it showed with it.
                }
                // Also needed if binding failed.
                context.unbindService(binding)
            }
        }
    }

    /** Calls to other apps wait for an answer, and may throw nearly anything. */
    private suspend fun call(block: () -> Unit) =
        withContext(Dispatchers.IO) {
            try {
                block()
            } catch (e: RemoteException) {
                throw IOException(e)
            } catch (e: RuntimeException) {
                throw IOException(e)
            }
        }

    private fun setActivity(activity: JsonObject?) =
        buildJsonObject {
                put("cmd", "SET_ACTIVITY")
                putJsonObject("args") {
                    // Meant for the process ID, which means nothing to other apps on Android.
                    put("pid", 0)
                    put("activity", activity ?: JsonNull)
                }
                put("nonce", UUID.randomUUID().toString())
            }
            .toString()

    private companion object {
        const val RPC_VERSION = "1"
        /** Discord may have to start first. */
        val TIMEOUT = 15.seconds
        val LONGEST_PAUSE = 15.minutes
    }
}
