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

# One run at a time in this worktree, because they would overwrite each other's results. Two in
# different worktrees: one for each emulator, which it locks. A third waits for either. What keeps
# running in the background gets no hold of the locks (8>&- 9>&-).
exec 8<.
flock 8
data=${XDG_DATA_HOME:-$HOME/.local/share}/obelus-emulator
mkdir -p "$data"
while true; do
    name=obelus port=5580 second=()
    exec 9>"$data/build.lock"
    flock --nonblock 9 && break
    name=obelus-2 port=5582 second=(--second)
    exec 9>"$data/second.lock"
    flock --nonblock 9 && break
    sleep 1
done

# Shows what a command says only if it fails.
quietly() {
    local output
    output=$("$@" 2>&1 8>&- 9>&-) || {
        echo "$output" >&2
        exit 1
    }
}

quietly cargo test --quiet --locked --workspace
quietly ./licenses.sh --check
export ANDROID_SERIAL=emulator-$port
# Stop the emulator at the end, unless it was already running. The next run has to wait until it has
# saved its state, which it does after adb has lost it. The second one saves none, so shut Android
# down there, or it would lose the files that were written last.
stop_emulator() {
    if [[ $name == obelus ]]; then
        adb emu kill >/dev/null 2>&1 || true
    else
        adb shell reboot -p >/dev/null 2>&1 || true
    fi
    for _ in {1..120}; do
        pgrep -f -- "-avd $name " >/dev/null || return 0
        sleep 0.5
    done
    echo "The emulator is still running." >&2
}
adb get-state >/dev/null 2>&1 || trap stop_emulator EXIT
# Not quietly, because the emulator would keep the output open for as long as it runs.
./emulator.sh --headless "${second[@]}" --only-start 8>&- 9>&-
results=app/build/outputs/androidTest-results
rm -rf "$results"
quietly gradle --quiet -Dorg.gradle.daemon.idletimeout=120000 :app:testDebugUnitTest \
    :app:assembleDebugAndroidTest -Pabi=x86_64 "$@"
# Gradle only links to its report of these, so say here what failed, without the lines about the
# libraries that called the test.
if ! gradle --quiet -Dorg.gradle.daemon.idletimeout=120000 \
    :app:connectedDebugAndroidTest -Pabi=x86_64 "$@" >"$results.log" 2>&1 8>&- 9>&-; then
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
