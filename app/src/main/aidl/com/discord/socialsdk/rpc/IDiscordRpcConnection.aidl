package com.discord.socialsdk.rpc;

/** Frames are JSON, as in https://docs.discord.com/developers/topics/rpc. */
interface IDiscordRpcConnection {
    void sendFrame(String frame);
    void disconnect();
}
