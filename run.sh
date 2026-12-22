#!/usr/bin/env bash
# Builds the app, installs it on the phone connected through adb, and opens it.
# With --debug, it's the debug build, a separate app beside the real one. Other arguments go to
# Gradle.
set -euo pipefail
cd "$(dirname "${BASH_SOURCE[0]}")"

# Enter the flake's dev shell first, unless we are already in it.
if ! command -v cargo-ndk >/dev/null || [[ -z ${ANDROID_HOME:-} ]]; then
    exec nix develop --command ./run.sh "$@"
fi

build=Release
app=io.github.ladysharkyshark.obelus
if [[ ${1:-} == --debug ]]; then
    build=Debug
    app+=.debug
    shift
fi

# The phone on USB, also while an emulator runs, unless ANDROID_SERIAL already names a device. Fails
# with adb's own explanation when no phone, or more than one, is ready.
ANDROID_SERIAL=${ANDROID_SERIAL:-$(adb -d get-serialno)}
export ANDROID_SERIAL
adb get-state >/dev/null

if [[ $build == Release && ! -e signing-key.jks ]]; then
    echo "signing-key.jks is missing. README.md explains what it is for." >&2
    exit 1
fi

gradle ":app:install$build" "$@"
adb shell am start -W -n "$app/io.github.ladysharkyshark.obelus.MainActivity"
