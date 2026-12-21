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

## Layout

- `crates/obelus-core`: the Rust core. Functions marked `#[uniffi::export]` are callable from Kotlin.
- `crates/uniffi-bindgen`: generates the Kotlin side of those functions during the build.
- `app`: the Android app. `app/build.gradle.kts` runs Cargo, so Gradle builds everything.
