# Development

How to build Obelus, and how it works inside.

## Running it

You need Nix with flakes enabled, and a phone on Android 17 with USB debugging on.

```sh
nix develop
just deploy-debug
```

The first command opens a shell with all the tools, which it downloads the first time. The second
builds the debug app, installs it over adb and opens it. A plain `just` lists everything else you can do:
testing, reading the app's log, using an emulator, releasing and so on. The recipes are in the
[justfile](../justfile).

The debug app is separate from the real one, with a library and history of its own, and much slower.
The real one is built and signed on GitHub, as [releasing.md](releasing.md) explains.
`just install` puts such an APK on the phone. Android only installs an update that is signed with the
same key as the installed app, and uninstalling loses the listening history.

### In an emulator

On a Linux PC with KVM, you can use an emulator instead of a phone:

```sh
just emulator
```

This starts an Android 17 emulator, builds the app for it, installs it there and opens it. While the
emulator is running, it only updates the app. The first run downloads about 2 GB, into a development
shell of its own (`nix develop .#emulator`). `--headless` leaves out the window and the sound, and any
other arguments go to Gradle.

The emulator is `emulator-5580` to adb, and is kept in `~/.local/share/obelus-emulator`. Delete that
folder to start over. To add music, and to stop the emulator:

```sh
adb -s emulator-5580 push ~/Music/Artist /sdcard/Music/
just stop-emulator
```

Stopping it saves its state, so it starts within seconds the next time.

`just emulator --second` starts another one beside it, `emulator-5582`, with its own data. It uses
3 GB of memory instead of 4, boots in about 20 seconds each time, and only starts if 5 GB is
available. Stop it with `adb -s emulator-5582 shell reboot -p`: it saves no state, and `emu kill` can
lose the last changes. The script builds for one emulator at a time, because a build can take several
GB as well.

Use a phone to judge Bluetooth, battery use and how smooth animations are.

The release app there is a playground: `just test-update` replaces it and its data.

### Tests

`just test` runs all tests, using the emulator for those that need Android. GitHub runs the same for
every pull request. [testing.md](testing.md) explains the kinds of tests, and when to add one.

## Layout

- `crates/obelus-core`: the Rust core. Functions marked `#[uniffi::export]` are callable from Kotlin.
- `crates/obelus-scan`: the command line tool described below.
- `crates/uniffi-bindgen`: generates the Kotlin side of those functions during the build.
- `app`: the Android app. `app/build.gradle.kts` runs Cargo, so Gradle builds everything. Its code
  is split into `library` (scanning, the database, playlists, artwork), `playback` (the service, the
  queue, listening history), `backup`, `musicolet` (importing), `musicbrainz` (looking up genres),
  `listenbrainz` (looking up popular songs, sending plays), `discord` (the status there), `sharing` (links to
  streaming services), `gain`, `visualizer` and `ui`.
- `app/schemas`: the database as of each version. Every change to the tables needs a new version and
  a migration, because listening history can't be scanned again.

## Checking a music library

This scans a library on your computer with the same code the app uses, and lists anything
suspicious: files it had to skip, damaged text, missing tags and so on. It only ever reads. Add
`--albums` to also list every album as the app would show it.

```sh
just scan ~/Music
```

Artists are told apart by their MusicBrainz IDs. Files without an ID belong to the artist of that name,
whatever the case of the letters. Only if several artists with different IDs share the name are they
listed separately, because there is no telling whose they are.

## ReplayGain

Obelus evens out the volume of songs, by track, by album, or automatically: by album while songs of
one album play in a row, and by track otherwise. It uses the ReplayGain tags of FLAC, MP3 and Vorbis
files. Opus files, and albums where a song lacks a tag, are measured in the background instead (EBU
R128, -18 LUFS like ReplayGain 2.0). Opus tags aren't trusted, because common encoders write them
wrongly. Results are stored in the app's database, and music files are never changed.

- `crates/obelus-core/src/gain.rs` decides on the gain, and `gain/measure.rs` measures.
- The Kotlin package `gain` stores the results and applies them to the player, with a limiter for
  songs that get louder than full scale.

## Visualizers

A picture that moves to the music can take the place of the cover. The way there:

1. `visualizer/MusicTap.kt` is the last thing the music passes on its way out of the player. While a
   visualizer is on screen, it hands the samples to Rust.
2. `crates/obelus-core/src/visualizer.rs` turns them into 100 frames per second: how strong the bass,
   mids and highs are, where the beats were, and the sound wave.
3. The player works ahead of what is being heard, by up to a second and more with Bluetooth. So
   `visualizer/MusicFrames.kt` keeps the frames until the player gets to their part of the song. The
   player only knows its position now and then, and `visualizer/SmoothPosition.kt` fills in the rest.
4. `visualizer/VisualizerCard.kt` draws them with a shader from `app/src/main/assets/visualizers`.

The shaders are written in [AGSL](https://developer.android.com/develop/ui/views/graphics/agsl),
Android's version of GLSL. `common.agsl` explains what they can use. To add one, write the shader,
add an entry to the enum `Visualizer` in `Settings.kt`, and the compiler points out the rest.

## The log

The page **Log** in the settings shows what Obelus did in the background, and what went wrong, also after a
crash. It can be shared from there. `Log.kt` has the same functions as Android's own log and writes there as
well, so `just logs` shows the same. The page needs its own copy because all apps share Android's log, which
soon forgets the oldest entries. The copy is in `no_backup/log`, in two files of about 256 KB at most.

It can name songs, files and accounts, but nothing secret may be written to it, such as the ListenBrainz token.

## Licenses of others

The app lists the software in it, with the license texts, on the page **Licenses** in the settings.
Gradle finds the Kotlin libraries by itself, with texts from `licenses/gradle`, and refuses new ones
with a license that isn't in `app/build.gradle.kts` yet. After changing the Rust dependencies, run
`just licenses`. The tests fail if that was forgotten.

## More

- [decisions.md](decisions.md): what was decided, dropped, and is still open
- [traps.md](traps.md): what already went wrong once, in Android, the libraries and elsewhere
- [settings.md](settings.md): every setting, and how to add one
- [genres.md](genres.md): genre families, and the lookup on MusicBrainz
- [popular-songs.md](popular-songs.md): popular songs of artists, and the lookup on ListenBrainz
- [listenbrainz.md](listenbrainz.md): sending plays and favorites to an account on ListenBrainz
- [discord.md](discord.md): the status on Discord, and how the app talks to Discord
- [sharing.md](sharing.md): sharing links, and where they come from
- [backup.md](backup.md): the backup file, and how to add to it
- [musicolet.md](musicolet.md): Musicolet's backup format, and the import
- [wrapped.md](wrapped.md): how the statistics count
- [sleep-timer.md](sleep-timer.md): what the sleep timer takes for using the phone, and what it marks
- [testing.md](testing.md): the kinds of tests, and when to add one
- [releasing.md](releasing.md): how a new version gets to phones, and how it is signed
