# What you can do with this repository. A plain `just` lists it. `nix develop` has just and every
# tool used here. The scripts do the longer work, because GitHub and the scripts themselves use them
# without just.

set positional-arguments

[default]
[private]
list:
    @just --list --unsorted

# Build the app, install it on the phone and open it
[group('phone')]
deploy *gradle_args:
    ./run.sh "$@"

# The same for the debug build, a separate and slower app with its own data
[group('phone')]
deploy-debug *gradle_args:
    ./run.sh --debug "$@"

# Install an APK on the phone, keeping the app's data
[group('phone')]
[no-cd]
install apk:
    adb -d install "$1"

# Follow the app's log on the phone, crashes included
[group('phone')]
logs:
    #!/usr/bin/env bash
    set -euo pipefail
    # Of the app and of the debug build, if both are installed.
    uids=$(adb -d shell pm list packages -U io.github.ladysharkyshark.obelus | sed 's/.*uid://')
    adb -d logcat --uid="${uids//$'\n'/,}"

# Run every test. Starts and stops the emulator itself
[group('test')]
test:
    ./test.sh

# Run one class of emulator tests, or one test: QueueTest, 'QueueTest#name'
[group('test')]
test-app class:
    #!/usr/bin/env bash
    set -euo pipefail
    file=$(cd app/src/androidTest/kotlin && find * -name "${1%%#*}.kt")
    if [[ -z $file ]]; then
        echo "There is no ${1%%#*}.kt in app/src/androidTest." >&2
        exit 1
    fi
    class=${file%.kt}
    [[ $1 != *#* ]] || class+="#${1#*#}"
    ./test.sh -Pandroid.testInstrumentationRunnerArguments.class="${class////.}"

# Run the Rust tests
[group('test')]
test-rust *args:
    cargo test --quiet --locked --workspace "$@"

# Run the Kotlin tests that need no emulator. One class: --tests '*SearchTest'
[group('test')]
test-kotlin *args:
    gradle --quiet :app:testDebugUnitTest "$@"

# Check the Rust code with Clippy and rustfmt
[group('test')]
lint:
    cargo clippy --quiet --locked --workspace --all-targets -- --deny warnings
    cargo fmt --check

# Start the emulator and open the app there. No window or sound: --headless
[group('emulator')]
emulator *args:
    ./emulator.sh "$@"

# Stop the emulator and save its state
[group('emulator')]
stop-emulator:
    adb -s emulator-5580 emu kill

# List anything suspicious in a music folder on this computer. All albums: --albums
[group('library')]
[no-cd]
scan folder *args:
    cargo run --release --quiet --locked -p obelus-scan -- "$@"

# Build the release APK, signed if signing-key.jks is in this folder
[group('release')]
build:
    gradle :app:assembleRelease
    @ls app/build/outputs/apk/release/*.apk

# Update the app's list of licenses, after changing Rust dependencies
[group('release')]
licenses:
    ./licenses.sh

# Start a release on GitHub, from master there. See docs/releasing.md
[confirm("Start a release from master on GitHub? It stays a draft until you publish it. [y/N]")]
[group('release')]
release:
    gh workflow run release.yml --ref master
