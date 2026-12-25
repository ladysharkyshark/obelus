# Settings

Everything that can be changed in Obelus, in the order of the settings screen. The name in the first
column is for developers: it is what the value is stored under. The [second part](#for-developers)
explains how settings work in the code.

The level says from where on the page shows a setting: **Simple**, **Advanced** or **Expert**, chosen
at its top. Each level adds to the ones before it, and none of them changes how anything works. A
setting that is hidden keeps its value. The page also leaves out settings without an effect, such as
the preamp while volume leveling is off. The search at the top finds all of them, on every level, also
by their descriptions and options. "–" marks what is changed elsewhere in the app.

## Library

| Name | Level | Default | What it does |
| --- | --- | --- | --- |
| `library_folder` | Simple | not set | **Music folder.** The folder that holds the artist folders. Asked for on the first start. |
| `separate_artists` | Advanced | `true` | **List albums by several artists.** Under each artist, or under their joint name, "A & B". Albums are only separated if their tags have several artists or MusicBrainz IDs, never because of an "&" or a comma in a name. An album stays under the joint name if one of its artists has no name of their own anywhere in the library. |
| `artist_sort_names` | Advanced | `false` | **Sort artists.** By the name you see, or by the sort name in the tags ("Beatles, The", "Harlow, Jack"), if there is one. This decides their place and letter on the start page, and the order of artists in genres and search results. |
| `genre_families` | Advanced | `true` | **Group related genres.** Whether the genres page sorts genres into families, such as shoegaze into rock, or lists them one by one. [genres.md](genres.md) explains the families. |
| `library_order` | – | `Artist` | What the start page groups albums by: album artist, year, or when they were added. Changed on the start page itself. |

## Playlists

| Name | Level | Default | What it does |
| --- | --- | --- | --- |
| `playlist_repeats` | Advanced | `false` | **Allow the same song twice.** Whether adding songs to a playlist that already has them adds them again. Otherwise they are left out, and a message says so. |
| `playlist_order` | – | `Own` | What your playlists are sorted by: your own order, which you make by dragging them, recently changed first, or by name. Changed on the page with the playlists. |

## Playback

| Name | Level | Default | What it does |
| --- | --- | --- | --- |
| `search_tap` | Simple | `PlaySong` | **When you tap a song in search.** Play only that song, play its album from there, or add it to the queue. |
| `shuffle_upcoming_only` | Advanced | `false` | **Shuffle.** The whole queue, or only the songs after the current one. The shuffle buttons of albums, artists and genres always shuffle everything. Switching shuffle off restores the order. |
| `outside_buttons` | Advanced | `Shuffle,Favorite,Repeat` | **First, second and third outside button.** The extra buttons of the notification, the lock screen, watches and cars. Each can be shuffle, favorite, repeat, stop or nothing. Stop ends playback and takes the notification away, but keeps the queue. Phones usually show only the first two. |

## Volume Leveling (ReplayGain)

| Name | Level | Default | What it does |
| --- | --- | --- | --- |
| `gain_mode` | Simple | `AUTOMATIC` | **Even out volume.** Off, by track, by album, or automatic: by album while one plays in a row, else by track. |
| `gain_preamp` | Advanced | `0.0` | **Preamp.** Makes everything louder or quieter, from -12 to +12 dB. |
| `gain_preserve_peaks` | Expert | `false` | **Songs that get too loud.** Soften only the peaks, or turn the whole song down. |
| `gain_measure` | Expert | `WHERE_NEEDED` | **Measure loudness.** Of Opus files and songs without gain tags, of everything, or of nothing new. |

## Appearance

| Name | Level | Default | What it does |
| --- | --- | --- | --- |
| `queue_position` | Advanced | `Below` | **Queue.** Whether the page with the queue is below the player or to its right. |
| `queue_swipe` | Advanced | `true` | **Swipe between player and queue.** The buttons at the bottom of both pages, and Android's back button, work either way. |
| `player_swipe_down` | Advanced | `true` | **Swipe down to close the player.** Leads back to the page the player was opened from, from anywhere on the player except lyrics, which scroll instead. On the queue, swiping down never closes the player. Android's back button works either way. |
| `cover_tap` | Simple | `Nothing` | **When you tap the album art.** In the player: nothing, show the lyrics if the song has any, or show the visualizer. The small cover beside the title then leads back. |
| `pure_black` | Simple | `false` | **Pure black background.** Applies while the phone is in dark mode. |
| `springy_motion` | Advanced | `true` | **Springy motion.** Things bounce a little, buttons change shape, and the album art steps back while paused. |
| `lyrics_colored` | Advanced | `false` | **Lyrics background.** None, so that lyrics are on the page itself, or a card in the color of the album art. |
| `lyrics_keep_screen_on` | Simple | `false` | **Keep the screen on for lyrics.** For as long as the player shows them, also while paused. Has no effect while the sleep timer is on. |
| `show_lyrics` | – | `false` | Whether the player shows lyrics or the album art. Changed with the lyrics button of the player. |

## Visualizer

A picture in the place of the album art that moves to the music. If both lyrics and the visualizer
are switched on, songs with lyrics show those, and other songs show the visualizer.

| Name | Level | Default | What it does |
| --- | --- | --- | --- |
| `visualizer` | Simple | `LivingCover` | **What moves to the music.** Living cover, ribbons, scope (the sound wave), ink or halftone. Holding the visualizer button of the player changes it too. |
| `visualizer_frame_rate` | Simple | `60` | **Frame rate.** 30, 60 or 120 pictures per second. More look smoother and use more battery. Displays can't show more than they are set to in Android's settings. |
| `visualizer_delay` | Expert | `0` | **Delay.** From -500 to 500 ms. Android knows how long the sound takes to reach most headphones. If it is wrong about yours, this corrects it: raise it if the picture is ahead of the sound. |
| `visualizer_keep_screen_on` | Advanced | `false` | **Keep the screen on for the visualizer.** For as long as the player shows it, also while paused. Has no effect while the sleep timer is on. |
| `show_visualizer` | – | `false` | Whether the player shows the visualizer or the album art. Changed with the visualizer button of the player. |

## Listening History

These only decide how the history is read. What was heard is always recorded in full, so changing
them applies to the past as well, and can be undone.

| Name | Level | Default | What it does |
| --- | --- | --- | --- |
| `play_rule` | Advanced | `HalfOrThirtySeconds` | **What counts as a play.** Any start, 30 seconds or half of a shorter song, half the song or 4 minutes (like Last.fm), half the song, or nearly all of it. Listening time counts every second regardless. |
| `count_asleep` | Advanced | `false` | **Count songs you slept through.** When the [sleep timer](sleep-timer.md) stops the music, these are the songs that began after you last used the phone. Applies to plays, listening time and forgotten favorites. |
| `forgotten_months` | Advanced | `3` | **A favorite is forgotten after.** The number of months without a play before a favorite is listed under "Forgotten". |

**Import from Musicolet** is there too. [musicolet.md](musicolet.md) explains it.

## Interruptions

| Name | Level | Default | What it does |
| --- | --- | --- | --- |
| `play_alongside` | Simple | `false` | **Play alongside other apps.** Videos and other audio don't pause the music, and notification sounds don't lower it. Calls still pause it. The next two settings only matter while this is off. |
| `other_app_minutes` | Advanced | `0` | **Resume when the other app stops.** For how many minutes after another app, such as a video, paused the music. It resumes once nothing else has played for 5 seconds. 0 means never. |
| `short_sounds` | Advanced | `Lower` | **Notification sounds and directions.** Lower the music while they play, pause it, or leave it as it is. |
| `resume_after_calls` | Advanced | `true` | **Resume after calls.** Also after voice messages, alarms and other sounds that announce to be short. |
| `pause_when_unplugged` | Advanced | `true` | **Pause when headphones disconnect.** With a cable or Bluetooth. Otherwise the music goes on from the speaker. |
| `unplugged_minutes` | Advanced | `0` | **Resume when they connect again.** For how many minutes after such a pause. 0 means never. |
| `pause_when_silent` | Advanced | `false` | **Pause at zero volume.** Pauses when the volume is turned all the way down. |
| `silence_minutes` | Expert | `5` | **Resume when turned up again.** For how many minutes after such a pause turning the volume up resumes the music. 0 means never. Music that was paused in any other way stays paused, and so it does during a call or while another app plays something. |

Two related things are in Android's own settings. Whether the media controls offer to continue the
last song after Obelus was closed is under Sound > Media. And a play button, such as one on
headphones, also works then: it continues the queue, or plays up to 500 random songs if there is none.

## Internet

| Name | Level | Default | What it does |
| --- | --- | --- | --- |
| `internet` | Simple | `true` | **Use the internet.** While this is off, Obelus never goes online, whatever the settings below say. |
| `musicbrainz_genres` | Advanced | `true` | **Look up missing genres.** Asks musicbrainz.org about albums with songs that have no genre in their tags. [genres.md](genres.md) explains what is sent, and what happens with the answers. |
| `streaming_links` | Advanced | `true` | **Find links for sharing.** When you share a song or album, asks musicbrainz.org where it can be streamed. [sharing.md](sharing.md) explains what is sent. While this is off, you can still share its page on MusicBrainz, or a search. |
| `deezer_links` | Advanced | `true` | **Ask Deezer for missing links.** Asks deezer.com when MusicBrainz has no link to it. Has no effect while either of the switches for the internet and for links is off. |
| `apple_links` | Advanced | `true` | **Ask Apple for missing links.** The same for Apple Music, at apple.com. |
| `last_shared_service` | – | not set | Which streaming service a link was last shared to. It comes first the next time. |
| `popular_songs` | Advanced | `true` | **Show popular songs of artists.** On the page of an artist, up to five of your songs by them that people on listenbrainz.org listen to the most. While the internet is off, it shows what was already looked up. [popular-songs.md](popular-songs.md) explains what is sent. |
| `listenbrainz_listens` | Simple | `false` | **Send what you play to ListenBrainz.** Adds the listening history, also from before this was switched on, to your account on listenbrainz.org, where everybody can see it. Needs the account's user token, which isn't a setting, and isn't in backups. [listenbrainz.md](listenbrainz.md) explains what is sent. |
| `listenbrainz_loves` | Advanced | `true` | **Love your favorites on ListenBrainz.** Favorites with a MusicBrainz ID become loved songs there, and ordinary ones again when you remove them. Only has an effect while `listenbrainz_listens` is on. |
| `discord_presence` | Simple | `false` | **Show what you play on Discord.** In your status there, for as long as the music plays, with the cover from coverartarchive.org. [discord.md](discord.md) explains what it needs, and what is sent. |
| `discord_app` | Advanced | not set | **Discord app.** Which app on this phone shows it. Without a choice, it is Discord's own, or else Revenge. The menu lists every app that offers what Obelus needs, so an app that isn't there can't show the status. Stored as the package name. |

## Backup and Reset

| Name | Level | Default | What it does |
| --- | --- | --- | --- |
| `auto_backup` | Simple | `Never` | **Automatic backups.** Off, every day, every week or every month. [backup.md](backup.md#automatic-backups) explains them. |
| `auto_backup_folder` | Simple | not set | **Folder for automatic backups.** Chosen with Android's folder picker. Nothing is backed up automatically without one. |
| `auto_backup_keep` | Advanced | `5` | **Automatic backups to keep.** Older ones are deleted after a new one was saved. 0 means that all are kept. Backups you made yourself are never deleted. |
| `auto_backup_charging` | Advanced | `false` | **Only back up while charging.** Automatic backups wait until the phone charges. |

## The page itself

| Name | Level | Default | What it does |
| --- | --- | --- | --- |
| `settings_level` | – | `Simple` | How much of the settings page is visible. Changed at its top. |

**Reset settings** lists every setting that isn't at its default, with what it would go back to, and
resets the ones that stay ticked. **Back up** saves the settings together with the listening history,
the favorites, your playlists and the families you chose for genres, and **Restore a backup** brings them back. It shows how the settings in
the file differ, and changes only the ones that stay ticked. The two folders and everything with a "–" are left out of all this. [backup.md](backup.md)
describes the file.

## For developers

All settings are properties of the class [`Settings`](../app/src/main/kotlin/io/github/ladysharkyshark/obelus/Settings.kt).
There is one instance, `context.obelus.settings`.

- **Reading.** A `Setting<T>` is a `Flow<T>` that gives the current value and then every change. In
  the interface, collect it with `setting.collectAsStateWithLifecycle(setting.default)`. Use `null`
  as the initial value instead where showing the default for a frame would be visible.
- **Writing.** `setting.set(value)` from `app.scope`, so that leaving the screen doesn't cancel it.
- **Storage.** Values are in a Jetpack DataStore named "settings". Enums are stored by the name of
  the entry, `outside_buttons` as three such names with commas between them, `gain_preamp` as a float
  in dB. The rest are what they look like. A value that can't be understood counts as not set.
- **Compatibility.** Names of settings and enum entries are on people's phones. Renaming one loses
  the choice of everybody who made it.

To add a setting:

1. Add a property to `Settings` with `switch`, `number`, `choice` or `setting`, and the level that first
   shows it: Simple for what most people care about, Advanced for matters of taste, Expert for what needs
   an explanation. If it is changed elsewhere, like `show_lyrics`, its level is null.
2. If it has a level, add a row to `ui/SettingsGroups.kt` with `switchRow` or `choiceRow`, with its texts
   in `strings.xml`. Give it a `Condition` if it only has an effect while another setting is on.
   `SettingsRowsTest` fails until there is a row.
3. Describe it in a table above. `SettingsDocumentTest` fails until its name, level and default are there.

The levels, the search, resetting and backups need nothing else. A backup may have been edited, so
`number` takes the range of values that make sense. Anything outside of it counts as not set.

Where they take effect:

| Settings | Read in |
| --- | --- |
| `library_folder` | `ui/ObelusUi.kt`, which starts the scanner |
| `separate_artists` | `ObelusApp.artists`, which every screen gets its artists from |
| `artist_sort_names` | `ObelusApp.artists`, as `Artist.filedUnder` |
| `library_order` | `ui/LibraryScreen.kt` |
| `genre_families` | `ui/GenreScreens.kt` |
| `playlist_repeats` | `ui/PlaylistDialogs.kt` |
| `playlist_order` | `ui/PlaylistsScreen.kt` |
| `search_tap` | `ui/SearchScreen.kt` |
| `shuffle_upcoming_only` | `playback/PlaybackService.kt`, for `QueuePlayer` |
| `outside_buttons` | `playback/OutsideButtons.kt` |
| `gain_*` | `gain/GainController.kt` and `gain/LoudnessMeter.kt` |
| `queue_position`, `queue_swipe`, `player_swipe_down`, `cover_tap`, `show_lyrics`, `show_visualizer` | `ui/PlayerScreen.kt` |
| `visualizer`, `visualizer_*` | `visualizer/VisualizerCard.kt` |
| `lyrics_*` | `ui/LyricsCard.kt` |
| `pure_black` | `ui/Theme.kt` |
| `settings_level` | `ui/SettingsScreen.kt` |
| `springy_motion` | `ui/Theme.kt` and `ui/PlayerScreen.kt` |
| `play_rule`, `count_asleep`, `forgotten_months` | the queries of `ListeningDao`, through the screens that show them |
| `play_alongside`, `other_app_minutes`, `short_sounds`, `resume_after_calls`, `pause_when_unplugged`, `unplugged_minutes`, `pause_when_silent`, `silence_minutes` | `playback/Interruptions.kt` |
| `auto_backup`, `auto_backup_*` | `backup/AutoBackup.kt`, and `ObelusApp.onCreate`, which schedules `BackupWorker` |
| `internet`, `musicbrainz_genres` | `musicbrainz/GenreFinder.kt`, through `Settings.findGenresOnline`. Every feature that goes online needs a switch of its own, combined with `internet` in the same way. |
| `streaming_links`, `deezer_links`, `apple_links` | `sharing/LinkFinder.kt`, with `internet` as `Settings.findLinksOnline`, `askDeezer` and `askApple` |
| `last_shared_service` | `ui/ShareSheet.kt` |
| `popular_songs` | `ui/ArtistScreen.kt`, and with `internet` as `Settings.findPopularityOnline` in `listenbrainz/PopularityFinder.kt` |
| `listenbrainz_listens`, `listenbrainz_loves` | `listenbrainz/ListenSender.kt`, the first with `internet` as `Settings.sendListens` |
| `discord_presence` | `discord/DiscordPresence.kt`, with `internet` as `Settings.showOnDiscord` |
| `discord_app` | `playback/PlaybackService.kt`, for `DiscordConnection` |
