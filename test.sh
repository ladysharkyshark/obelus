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

# Shows what a command says only if it fails.
quietly() {
    local output
    output=$("$@" 2>&1 9>&-) || {
        echo "$output" >&2
        exit 1
    }
}

quietly cargo test --quiet --locked --workspace
quietly ./licenses.sh --check
export ANDROID_SERIAL=emulator-5580
# Stop the emulator at the end, unless it was already running. The next run has to wait until it has
# saved its state, which it does after adb has lost it.
stop_emulator() {
    adb emu kill >/dev/null 2>&1 || true
    for _ in {1..120}; do
        pgrep -f -- '-avd obelus ' >/dev/null || return 0
        sleep 0.5
    done
    echo "The emulator is still running." >&2
}
adb get-state >/dev/null 2>&1 || trap stop_emulator EXIT
# Not quietly, because the emulator would keep the output open for as long as it runs.
./emulator.sh --headless --only-start 9>&-
results=app/build/outputs/androidTest-results
rm -rf "$results"
quietly gradle --quiet -Dorg.gradle.daemon.idletimeout=120000 :app:testDebugUnitTest \
    :app:assembleDebugAndroidTest -Pabi=x86_64 "$@"
# Gradle only links to its report of these, so say here what failed, without the lines about the
# libraries that called the test.
if ! gradle --quiet -Dorg.gradle.daemon.idletimeout=120000 \
    :app:connectedDebugAndroidTest -Pabi=x86_64 "$@" >"$results.log" 2>&1 9>&-; then
    failures=$(find "$results" -name 'TEST-*.xml' -exec awk '
        /<testcase/ { test = $0 }
        /<failure/ { print "\n" test; inside = 1 }
        inside && !/^[[:space:]]*at (android|androidx|java|jdk|junit|kotlin|kotlinx|org|com)\./
        /<\/failure>/ { inside = 0 }' {} +)
    # Without failures, something else went wrong.
    echo "${failures:-$(<"$results.log")}" >&2
    exit 1
fi
echo "All tests passed."
