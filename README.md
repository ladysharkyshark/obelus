# Obelus

An Android music player with a Material 3 interface and a Rust core. Early days: it plays one song.

## Running it

You need Nix with flakes enabled, and a phone on Android 17 with USB debugging on.

```sh
./run.sh
```

This builds the debug app, installs it over adb and opens it. The first run downloads the toolchain.
`nix develop` gives you the same tools in a shell, where `gradle :app:assembleDebug` only builds the
APK and `cargo test` runs the Rust tests.

The playback tests run on the phone, with its screen on and nothing else playing. They play quiet
tones for a few seconds. (`gradle connectedAndroidTest` also works, but uninstalls the app and its
settings afterwards.)

```sh
gradle :app:installDebug :app:installDebugAndroidTest
adb shell am instrument -w \
    io.github.ladysharkyshark.obelus.debug.test/androidx.test.runner.AndroidJUnitRunner
```

## Checking a music library

This scans a library on your computer with the same code the app will use, and lists anything
suspicious: files it had to skip, damaged text, missing tags and so on. It only ever reads. Add
`--albums` to also list every album as the app would show it.

```sh
nix develop --command cargo run --release --quiet -p obelus-scan -- ~/Music
```

Songs have to be at `Artist/(year) Album/## - Track.ext`, or in `Disc #` folders inside the album.

## ReplayGain

Obelus evens out the volume of songs, by track, by album, or automatically: by album while songs of
one album play in a row, and by track otherwise. It uses the ReplayGain tags of FLAC, MP3 and Vorbis
files. Opus files, and albums where a song lacks a tag, are measured in the background instead (EBU
R128, -18 LUFS like ReplayGain 2.0). Opus tags aren't trusted, because common encoders write them
wrongly. Results are stored in the app's database, and music files are never changed.

- `crates/obelus-core/src/gain.rs` decides on the gain, and `gain/measure.rs` measures.
- The Kotlin package `gain` stores the results and applies them to the player, with a limiter for
  songs that get louder than full scale.

## Layout

- `crates/obelus-core`: the Rust core. Functions marked `#[uniffi::export]` are callable from Kotlin.
- `crates/obelus-scan`: the command line tool described above.
- `crates/uniffi-bindgen`: generates the Kotlin side of those functions during the build.
- `app`: the Android app. `app/build.gradle.kts` runs Cargo, so Gradle builds everything.
