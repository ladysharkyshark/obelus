#!/usr/bin/env bash
# Builds the app, installs it on the phone connected through adb, and opens it.
set -euo pipefail
cd "$(dirname "${BASH_SOURCE[0]}")"

# Enter the flake's dev shell first, unless we are already in it.
if ! command -v cargo-ndk >/dev/null || [[ -z ${ANDROID_HOME:-} ]]; then
    exec nix develop --command ./run.sh "$@"
fi

# Fails with adb's own explanation when no phone, or more than one, is ready.
adb get-state >/dev/null

if [[ ! -e signing-key.jks ]]; then
    echo "signing-key.jks is missing. README.md explains what it is for." >&2
    exit 1
fi

gradle :app:installRelease "$@"
adb shell am start -W -n \
    io.github.ladysharkyshark.obelus/.MainActivity
