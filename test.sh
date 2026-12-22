#!/usr/bin/env bash
# Runs every test: the Rust ones, the Kotlin ones that need no Android, and those that use the app in
# the emulator. Only shows what fails. docs/testing.md explains the tests.
# Arguments go to Gradle.
set -euo pipefail
cd "$(dirname "${BASH_SOURCE[0]}")"

# Enter the flake's emulator shell first, unless we are already in it.
if [[ -z ${OBELUS_SYSTEM_IMAGE:-} ]]; then
    exec nix develop .#emulator --command ./test.sh "$@"
fi

# One run at a time, also from other worktrees, because they share the emulator. What keeps running
# in the background gets no hold of the lock (9>&-).
data=${XDG_DATA_HOME:-$HOME/.local/share}/obelus-emulator
mkdir -p "$data"
exec 9>"$data/build.lock"
flock 9

cargo test --quiet --locked --workspace 9>&-
./emulator.sh --headless --only-start 9>&-
export ANDROID_SERIAL=emulator-5580
gradle --quiet -Dorg.gradle.daemon.idletimeout=120000 :app:testDebugUnitTest :app:connectedDebugAndroidTest -Pabi=x86_64 "$@" 9>&-
echo "All tests passed."
