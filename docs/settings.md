# Settings

Everything that can be changed in Obelus, in the order of the settings screen. The name in the first
column is for developers: it is what the value is stored under. The [second part](#for-developers)
explains how settings work in the code.

## Library

| Name | Default | What it does |
| --- | --- | --- |
| `library_folder` | not set | **Music folder.** The folder that holds the artist folders. Asked for on the first start. |
| `separate_artists` | `true` | **List albums by several artists.** Under each artist, or under their joint name, "A & B". Albums are only separated if their tags have several artists or MusicBrainz IDs, never because of an "&" or a comma in a name. An album stays under the joint name if one of its artists has no name of their own anywhere in the library. |
| `genre_families` | `true` | **Group related genres.** Whether the genres page sorts genres into families, such as shoegaze into rock, or lists them one by one. [genres.md](genres.md) explains the families. |
| `library_order` | `Artist` | What the start page groups albums by: album artist, year, or when they were added. Changed on the start page itself. |

## Playlists

| Name | Default | What it does |
| --- | --- | --- |
| `playlist_repeats` | `false` | **Allow the same song twice.** Whether adding songs to a playlist that already has them adds them again. Otherwise they are left out, and a message says so. |
| `playlist_order` | `Recent` | What your playlists are sorted by: recently changed first, or by name. Changed on the page with the playlists. |

## Playback

| Name | Default | What it does |
| --- | --- | --- |
| `search_tap` | `PlaySong` | **When you tap a song in search.** Play only that song, play its album from there, or add it to the queue. |
| `shuffle_upcoming_only` | `false` | **Shuffle.** The whole queue, or only the songs after the current one. The shuffle buttons of albums, artists and genres always shuffle everything. Switching shuffle off restores the order. |
| `outside_buttons` | `Shuffle,Favorite,Repeat` | **First, second and third outside button.** The extra buttons of the notification, the lock screen, watches and cars. Each can be shuffle, favorite, repeat or nothing. Phones usually show only the first two. |

## Volume leveling (ReplayGain)

| Name | Default | What it does |
| --- | --- | --- |
| `gain_mode` | `AUTOMATIC` | **Even out volume.** Off, by track, by album, or automatic: by album while one plays in a row, else by track. |
| `gain_preamp` | `0.0` | **Preamp.** Makes everything louder or quieter, from -12 to +12 dB. |
| `gain_preserve_peaks` | `false` | **Songs that get too loud.** Soften only the peaks, or turn the whole song down. |
| `gain_measure` | `WHERE_NEEDED` | **Measure loudness.** Of Opus files and songs without gain tags, of everything, or of nothing new. |

## Appearance

| Name | Default | What it does |
| --- | --- | --- |
| `queue_position` | `Below` | **Queue.** Whether the page with the queue is below the player or to its right. |
| `queue_swipe` | `true` | **Swipe between player and queue.** The buttons at the bottom of both pages, and Android's back button, work either way. |
| `cover_tap` | `Nothing` | **When you tap the album art.** In the player: nothing, show the lyrics if the song has any, or show the visualizer. The small cover beside the title then leads back. |
| `pure_black` | `false` | **Pure black background.** Applies while the phone is in dark mode. |
| `springy_motion` | `true` | **Springy motion.** Things bounce a little, buttons change shape, and the album art steps back while paused. |
| `lyrics_colored` | `false` | **Lyrics background.** None, so that lyrics are on the page itself, or a card in the color of the album art. |
| `lyrics_keep_screen_on` | `false` | **Keep the screen on for lyrics.** For as long as the player shows them, also while paused. |
| `show_lyrics` | `false` | Whether the player shows lyrics or the album art. Changed with the lyrics button of the player. |

## Visualizer

A picture in the place of the album art that moves to the music. If both lyrics and the visualizer
are switched on, songs with lyrics show those, and other songs show the visualizer.

| Name | Default | What it does |
| --- | --- | --- |
| `visualizer` | `LivingCover` | **What moves to the music.** Living cover, ribbons, scope (the sound wave), ink or halftone. |
| `visualizer_delay` | `0` | **Delay.** From -500 to 500 ms. Android knows how long the sound takes to reach most headphones. If it is wrong about yours, this corrects it: raise it if the picture is ahead of the sound. |
| `visualizer_keep_screen_on` | `false` | **Keep the screen on for the visualizer.** For as long as the player shows it, also while paused. |
| `show_visualizer` | `false` | Whether the player shows the visualizer or the album art. Changed with the visualizer button of the player. |

## Listening history

These only decide how the history is read. What was heard is always recorded in full, so changing
them applies to the past as well, and can be undone.

| Name | Default | What it does |
| --- | --- | --- |
| `play_rule` | `HalfOrThirtySeconds` | **What counts as a play.** Any start, 30 seconds or half of a shorter song, half the song or 4 minutes (like Last.fm), half the song, or nearly all of it. Listening time counts every second regardless. |
| `forgotten_months` | `3` | **A favorite is forgotten after.** The number of months without a play before a favorite is listed under "Forgotten". |

**Import from Musicolet** is there too. [musicolet.md](musicolet.md) explains it.

Below these, **Back up** and **Restore a backup** save the history, the favorites, your playlists and
the families you chose for genres to a file and bring them back. [backup.md](backup.md) explains what
is in it.

## Interruptions

| Name | Default | What it does |
| --- | --- | --- |
| `play_alongside` | `false` | **Play alongside other apps.** Videos and other audio don't pause the music, and notification sounds don't lower it. Calls still pause it. The next two settings only matter while this is off. |
| `other_app_minutes` | `0` | **Resume when the other app stops.** For how many minutes after another app, such as a video, paused the music. It resumes once nothing else has played for 5 seconds. 0 means never. |
| `short_sounds` | `Lower` | **Notification sounds and directions.** Lower the music while they play, pause it, or leave it as it is. |
| `resume_after_calls` | `true` | **Resume after calls.** Also after voice messages, alarms and other sounds that announce to be short. |
| `pause_when_unplugged` | `true` | **Pause when headphones disconnect.** With a cable or Bluetooth. Otherwise the music goes on from the speaker. |
| `unplugged_minutes` | `0` | **Resume when they connect again.** For how many minutes after such a pause. 0 means never. |
| `pause_when_silent` | `false` | **Pause at zero volume.** Pauses when the volume is turned all the way down. |
| `silence_minutes` | `5` | **Resume when turned up again.** For how many minutes after such a pause turning the volume up resumes the music. 0 means never. Music that was paused in any other way stays paused, and so it does during a call or while another app plays something. |

Two related things are in Android's own settings. Whether the media controls offer to continue the
last song after Obelus was closed is under Sound > Media. And a play button, such as one on
headphones, also works then: it continues the queue, or plays up to 500 random songs if there is none.

## Internet

| Name | Default | What it does |
| --- | --- | --- |
| `internet` | `true` | **Use the internet.** While this is off, Obelus never goes online, whatever the settings below say. |
| `musicbrainz_genres` | `true` | **Look up missing genres.** Asks musicbrainz.org about albums with songs that have no genre in their tags. [genres.md](genres.md) explains what is sent, and what happens with the answers. |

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

1. Add a property to `Settings` with `switch`, `number`, `choice` or `setting`.
2. Add it to `ui/SettingsScreen.kt` with `SettingsSwitch` or `SettingsChoice`, with its texts in
   `strings.xml`. Leave this out if it is changed elsewhere, like `show_lyrics`.
3. Describe it in a table above. `SettingsDocumentTest` fails until its name and default are there.

Where they take effect:

| Settings | Read in |
| --- | --- |
| `library_folder` | `ui/ObelusUi.kt`, which starts the scanner |
| `separate_artists` | `ObelusApp.artists`, which every screen gets its artists from |
| `library_order` | `ui/LibraryScreen.kt` |
| `genre_families` | `ui/GenreScreens.kt` |
| `playlist_repeats` | `ui/PlaylistDialogs.kt` |
| `playlist_order` | `ui/PlaylistsScreen.kt` |
| `search_tap` | `ui/SearchScreen.kt` |
| `shuffle_upcoming_only` | `playback/PlaybackService.kt`, for `QueuePlayer` |
| `outside_buttons` | `playback/OutsideButtons.kt` |
| `gain_*` | `gain/GainController.kt` and `gain/LoudnessMeter.kt` |
| `queue_position`, `queue_swipe`, `cover_tap`, `show_lyrics`, `show_visualizer` | `ui/PlayerScreen.kt` |
| `visualizer`, `visualizer_*` | `visualizer/VisualizerCard.kt` |
| `lyrics_*` | `ui/LyricsCard.kt` |
| `pure_black` | `ui/Theme.kt` |
| `springy_motion` | `ui/Theme.kt` and `ui/PlayerScreen.kt` |
| `play_rule`, `forgotten_months` | the queries of `ListeningDao`, through the screens that show them |
| `play_alongside`, `other_app_minutes`, `short_sounds`, `resume_after_calls`, `pause_when_unplugged`, `unplugged_minutes`, `pause_when_silent`, `silence_minutes` | `playback/Interruptions.kt` |
| `internet`, `musicbrainz_genres` | `musicbrainz/GenreFinder.kt`, through `Settings.findGenresOnline`. Every feature that goes online needs a switch of its own, combined with `internet` in the same way. |
