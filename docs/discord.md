# Status on Discord

While music plays, your status on Discord can show the song, its artist and album, how far it is, and
the cover: "Listening to" the artist in lists of people, and the rest on your profile. It goes away when
the music pauses.

It is off by default, because it tells others what you listen to. It needs:

- **Show what you play on Discord** and **Use the internet**, both in the settings of Obelus
- the Discord app on the same phone, signed in, or [Revenge](https://github.com/revenge-mod/revenge-manager).
  For other changed copies of it, or a Revenge whose package name isn't `app.revenge`, choose the app under
  **Discord app** in the settings, on the level Advanced.
- activity sharing in Discord's own settings. Without it, Discord accepts everything and shows nothing.

## What is sent

- The Discord app gets the title, artist, album and length of the song, when it started, and the address
  of the cover. It passes them on to Discord's servers. Obelus has no access to your Discord account.
- [The Cover Art Archive](https://coverartarchive.org/) gets the MusicBrainz ID of the release, and of
  the release group if the release has no cover. It also sees your IP address, and the name and version of the app.
  It is asked once for each album until Obelus ends.

Discord only shows pictures that are on the internet, so covers from your files can't be used. Albums
without MusicBrainz IDs in their tags, or without a cover in the archive, are shown without one.

## In the code

- `discord/DiscordPresence.kt` follows the player and decides what to show.
- `discord/DiscordAppRow.kt` finds the apps for the setting.
- `discord/CoverArtArchive.kt` checks whether there is a cover, because Discord would show a broken
  picture otherwise. It doesn't download any.
- `discord/DiscordConnection.kt` talks to the Discord app. While something is shown, it stays connected
  to it. `DISCORD_APPS` are the ones it tries by itself. It never uses others that offer the same
  service without being told, because any app could, to see what you play. If none of them
  answers, it tries again after 15 seconds, and then less and less often. The reasons are in
  the [log](development.md#the-log).

Discord's own way to do this is its
[Social SDK](https://docs.discord.com/developers/discord-social-sdk/core-concepts/mobile), which isn't
open source. On Android, the SDK passes everything to a service in the Discord app, and Obelus uses that
service directly. The files in `app/src/main/aidl` describe it. The messages are those of Discord's
[RPC](https://docs.discord.com/developers/topics/rpc) for computers. Discord doesn't document the service,
so an update of the Discord app could break this.

### The application ID

Discord wants to know which app a status is from. `DISCORD_APPLICATION_ID` in `DiscordPresence.kt` is the
ID of Obelus. It is public, and there is no secret to go with it in this repository. To make one:

1. Create an application on <https://discord.com/developers/applications>. People see its name.
2. Copy its **Application ID** from **General Information**.

If Discord closes the connection with the code 4000, it doesn't accept the ID.

### Tests

`DiscordPresenceTest` uses `FakeDiscord`, and a server on the phone itself instead of the archive. They
can't tell whether the real Discord app still works like that.
