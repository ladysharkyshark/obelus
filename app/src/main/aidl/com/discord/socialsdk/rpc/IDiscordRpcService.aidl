package com.discord.socialsdk.rpc;

import com.discord.socialsdk.rpc.IDiscordRpcCallback;
import com.discord.socialsdk.rpc.IDiscordRpcConnection;

/**
 * What Discord's app offers to others on the phone. Discord doesn't document it. The names, and the
 * order of the methods in these three files, have to stay as they are, or Discord doesn't understand.
 */
interface IDiscordRpcService {
    /** Returns null if Discord refuses. */
    @nullable IDiscordRpcConnection connect(long applicationId, String version, IDiscordRpcCallback callback);
}
