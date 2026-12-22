#!/usr/bin/env bash
# Builds the debug app, installs it on the phone connected through adb, and opens it. It is a
# separate app beside the real one. Arguments go to Gradle.
set -euo pipefail
cd "$(dirname "${BASH_SOURCE[0]}")"

# Enter the flake's dev shell first, unless we are already in it.
if ! command -v cargo-ndk >/dev/null || [[ -z ${ANDROID_HOME:-} ]]; then
    exec nix develop --command ./run.sh "$@"
fi

# The phone on USB, also while an emulator runs, unless ANDROID_SERIAL already names a device. Fails
# with adb's own explanation when no phone, or more than one, is ready.
ANDROID_SERIAL=${ANDROID_SERIAL:-$(adb -d get-serialno)}
export ANDROID_SERIAL
adb get-state >/dev/null

gradle :app:installDebug "$@"
adb shell am start -W -n \
    io.github.ladysharkyshark.obelus.debug/io.github.ladysharkyshark.obelus.MainActivity
