#!/usr/bin/env bash
# Starts an Android emulator, builds the app for it, installs it there and opens it.
# With --headless, the emulator gets no window and makes no sound. With --only-start, that is all it
# does. Other arguments go to Gradle.
set -euo pipefail
cd "$(dirname "${BASH_SOURCE[0]}")"

# Enter the flake's emulator shell first, unless we are already in it.
if [[ -z ${OBELUS_SYSTEM_IMAGE:-} ]]; then
    exec nix develop .#emulator --command ./emulator.sh "$@"
fi

mode=()
if [[ ${1:-} == --headless ]]; then
    mode=(-no-window -no-audio)
    shift
fi
only_start=
if [[ ${1:-} == --only-start ]]; then
    only_start=1
    shift
fi

if [[ ! -w /dev/kvm ]]; then
    echo "/dev/kvm is missing or not writable, and the emulator is unusably slow without it." >&2
    exit 1
fi

# Outside the repository, so that all worktrees share one emulator.
data=${XDG_DATA_HOME:-$HOME/.local/share}/obelus-emulator
export ANDROID_AVD_HOME=$data/avd
mkdir -p "$ANDROID_AVD_HOME"

# adb and Gradle only use this device, even when a phone is connected too.
port=5580
export ANDROID_SERIAL=emulator-$port

if [[ ! -e $ANDROID_AVD_HOME/obelus.ini ]]; then
    avdmanager --silent create avd --name obelus --package "$OBELUS_SYSTEM_IMAGE" --device pixel_7
    cat >>"$ANDROID_AVD_HOME/obelus.avd/config.ini" <<-END
		hw.cpu.ncore=4
		hw.ramSize=4096
		hw.keyboard=yes
		hw.gpu.enabled=yes
		hw.gpu.mode=host
	END
fi

if ! adb get-state >/dev/null 2>&1; then
    echo "Starting the emulator. Its log is $data/emulator.log"
    # The emulator's window only supports X11, also on a Wayland desktop.
    QT_QPA_PLATFORM=xcb setsid emulator -avd obelus -port "$port" -gpu "${OBELUS_GPU:-host}" -no-boot-anim "${mode[@]}" \
        >"$data/emulator.log" 2>&1 </dev/null &
    emulator=$!
fi
until [[ $(adb shell getprop sys.boot_completed 2>/dev/null) == 1 ]]; do
    if [[ -n ${emulator:-} ]] && ! kill -0 "$emulator" 2>/dev/null; then
        echo "The emulator stopped:" >&2
        tail -n 20 "$data/emulator.log" >&2
        exit 1
    fi
    sleep 0.5
done
echo "The emulator is ready after $SECONDS s."
[[ -z $only_start ]] || exit 0

# The app's real signing key isn't needed here, so use the one that Android's tools use for debugging.
key=$HOME/.android/debug.keystore
if [[ ! -e $key ]]; then
    mkdir -p "$HOME/.android"
    keytool -genkeypair -keystore "$key" -storepass android -keypass android \
        -alias androiddebugkey -dname "CN=Android Debug,O=Android,C=US" \
        -keyalg RSA -keysize 2048 -validity 10000
fi

gradle :app:installRelease -Pabi=x86_64 \
    -Pandroid.injected.signing.store.file="$key" \
    -Pandroid.injected.signing.store.password=android \
    -Pandroid.injected.signing.key.alias=androiddebugkey \
    -Pandroid.injected.signing.key.password=android "$@"
adb shell am start -W -n \
    io.github.ladysharkyshark.obelus/.MainActivity
