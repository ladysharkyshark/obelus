#!/usr/bin/env bash
# Starts an Android emulator, builds the app for it, installs it there and opens it.
# With --headless, the emulator gets no window and makes no sound. With --second, it is another one
# with its own data, which can run beside the first. With --only-start, that is all it does. Other
# arguments go to Gradle.
set -euo pipefail
cd "$(dirname "${BASH_SOURCE[0]}")"

# Enter the flake's emulator shell first, unless we are already in it.
if [[ -z ${OBELUS_SYSTEM_IMAGE:-} ]]; then
    exec nix develop .#emulator --command ./emulator.sh "$@"
fi

mode=()
extra=()
only_start=
name=obelus
port=5580
while true; do
    case ${1:-} in
        --headless) mode=(-no-window -no-audio) ;;
        --second)
            name=obelus-2 port=5582
            # The emulator raises any smaller size to 4 GB, unless QEMU gets it directly.
            extra=(-no-snapshot -qemu -m 2560)
            ;;
        --only-start) only_start=1 ;;
        *) break ;;
    esac
    shift
done

if [[ ! -w /dev/kvm ]]; then
    echo "/dev/kvm is missing or not writable, and the emulator is unusably slow without it." >&2
    exit 1
fi

# Outside the repository, so that all worktrees share one emulator.
data=${XDG_DATA_HOME:-$HOME/.local/share}/obelus-emulator
export ANDROID_AVD_HOME=$data/avd
mkdir -p "$ANDROID_AVD_HOME"

# adb and Gradle only use this device, even when a phone is connected too.
export ANDROID_SERIAL=emulator-$port

if [[ ! -e $ANDROID_AVD_HOME/$name.ini ]]; then
    avdmanager --silent create avd --name "$name" --package "$OBELUS_SYSTEM_IMAGE" --device pixel_7
    cat >>"$ANDROID_AVD_HOME/$name.avd/config.ini" <<-END
		hw.cpu.ncore=4
		hw.ramSize=4096
		hw.keyboard=yes
		hw.gpu.enabled=yes
		hw.gpu.mode=host
	END
fi

if ! adb get-state >/dev/null 2>&1; then
    if [[ $name == obelus-2 ]] && (($(awk '/^MemAvailable/ { print $2 }' /proc/meminfo) < 5000000)); then
        echo "A second emulator needs 3 GB of memory, and 2 GB should stay free. Close something first." >&2
        exit 1
    fi
    echo "Starting the emulator. Its log is $data/$name.log"
    # The emulator's window only supports X11, also on a Wayland desktop.
    QT_QPA_PLATFORM=xcb setsid emulator -avd "$name" -port "$port" -gpu "${OBELUS_GPU:-host}" -no-boot-anim "${mode[@]}" "${extra[@]}" \
        >"$data/$name.log" 2>&1 </dev/null &
    emulator=$!
fi
until [[ $(adb shell getprop sys.boot_completed 2>/dev/null) == 1 ]]; do
    if [[ -n ${emulator:-} ]] && ! kill -0 "$emulator" 2>/dev/null; then
        echo "The emulator stopped:" >&2
        tail -n 20 "$data/$name.log" >&2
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

# One build at a time, also across worktrees, because each needs a lot of memory. Gradle must not
# inherit the lock, or its background process would keep it. That process also keeps several GB, so
# it ends after two minutes without a build.
flock --close "$data/build.lock" gradle -Dorg.gradle.daemon.idletimeout=120000 :app:installRelease -Pabi=x86_64 \
    -Pandroid.injected.signing.store.file="$key" \
    -Pandroid.injected.signing.store.password=android \
    -Pandroid.injected.signing.key.alias=androiddebugkey \
    -Pandroid.injected.signing.key.password=android "$@"
adb shell am start -W -n \
    io.github.ladysharkyshark.obelus/.MainActivity
