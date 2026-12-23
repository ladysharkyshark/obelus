package com.discord.socialsdk.rpc;

/** What Discord calls. */
interface IDiscordRpcCallback {
    void onFrame(@nullable String frame);
    void onClose(int code, @nullable String reason);
}
