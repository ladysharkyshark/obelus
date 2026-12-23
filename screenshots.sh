#!/usr/bin/env bash
# Takes the pictures for the app's page in stores and in the README, with invented albums, and puts
# them into fastlane/metadata. Look at them before committing them. Arguments go to Gradle.
set -euo pipefail
cd "$(dirname "${BASH_SOURCE[0]}")"

# Enter the flake's emulator shell first, unless we are already in it.
if [[ -z ${OBELUS_SYSTEM_IMAGE:-} ]]; then
    exec nix develop .#emulator --command ./screenshots.sh "$@"
fi

source ./test-emulator.sh
start_emulator
from=/data/local/tmp/obelus-screenshots
adb shell rm -rf "$from"
quietly gradle --quiet -Dorg.gradle.daemon.idletimeout=120000 :app:connectedDebugAndroidTest \
    -Pabi=x86_64 -Pandroid.testInstrumentationRunnerArguments.screenshots=1 \
    -Pandroid.testInstrumentationRunnerArguments.class=io.github.ladysharkyshark.obelus.ui.StoreScreenshots "$@"
to=fastlane/metadata/android/en-US/images/phoneScreenshots
quietly adb pull "$from/." "$to"
echo "The pictures are in $to."
