package io.github.ladysharkyshark.obelus.discord

import android.content.ComponentName
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.ServiceConnection
import com.discord.socialsdk.rpc.IDiscordRpcCallback
import com.discord.socialsdk.rpc.IDiscordRpcConnection
import com.discord.socialsdk.rpc.IDiscordRpcService
import java.util.concurrent.CopyOnWriteArrayList
import org.json.JSONObject

/** A context in which Discord's app is installed, and answers like the real one is known to. */
class FakeDiscord(context: Context) : ContextWrapper(context) {
    /** What was to be shown, in order. Null for nothing. */
    val shown = CopyOnWriteArrayList<JSONObject?>()
    @Volatile var connections = 0
    @Volatile var isBound = false

    /** The only one there is. */
    @Volatile var installed = "com.discord"

    /** The next connections are refused. */
    @Volatile var refuses = false
    @Volatile private var callback: IDiscordRpcCallback? = null

    fun closeConnection() = callback!!.onClose(1000, "Closed by the test")

    override fun bindService(service: Intent, connection: ServiceConnection, flags: Int): Boolean {
        if (service.`package` != installed) return false
        isBound = true
        mainExecutor.execute {
            connection.onServiceConnected(ComponentName(installed, "Service"), Service())
        }
        return true
    }

    override fun unbindService(connection: ServiceConnection) {
        isBound = false
    }

    private inner class Service : IDiscordRpcService.Stub() {
        override fun connect(
            applicationId: Long,
            version: String,
            callback: IDiscordRpcCallback,
        ): IDiscordRpcConnection? {
            connections++
            if (refuses) return null
            this@FakeDiscord.callback = callback
            callback.onFrame("""{"cmd":"DISPATCH","evt":"READY","data":{"v":1}}""")
            return Connection()
        }
    }

    private inner class Connection : IDiscordRpcConnection.Stub() {
        override fun sendFrame(frame: String) {
            val message = JSONObject(frame)
            check(message.getString("cmd") == "SET_ACTIVITY")
            shown += message.getJSONObject("args").optJSONObject("activity")
        }

        override fun disconnect() {}
    }
}
