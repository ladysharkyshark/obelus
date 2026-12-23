# For the scripts that test in the emulator, which source this file from the main folder.

# One script at a time in this worktree, because they would overwrite each other's results. Two in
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
# adb and Gradle only use this device, even when a phone is connected too.
export ANDROID_SERIAL=emulator-$port

# Shows what a command says only if it fails.
quietly() {
    local output
    output=$("$@" 2>&1 8>&- 9>&-) || {
        echo "$output" >&2
        exit 1
    }
}

# The next script has to wait until the emulator has saved its state, which it does after adb has
# lost it. The second one saves none, so shut Android down there, or it would lose the files that
# were written last.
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

# Also stops it at the end, unless it was already running.
start_emulator() {
    adb get-state >/dev/null 2>&1 || trap stop_emulator EXIT
    # Not quietly, because the emulator would keep the output open for as long as it runs.
    ./emulator.sh --headless "${second[@]}" --only-start 8>&- 9>&-
}
