#!/usr/bin/env bash
# TEMPORARY
set -uo pipefail
if [[ -z ${OBELUS_SYSTEM_IMAGE:-} ]]; then exec nix develop .#emulator --command scratch/closed.sh; fi
./emulator.sh --headless --only-start
export ANDROID_SERIAL=emulator-5580
P=io.github.ladysharkyshark.obelus.debug; K=io.github.ladysharkyshark.obelus
mkdir -p out
gradle --quiet :app:installDebug :app:installDebugAndroidTest -Pabi=x86_64 || exit 1
adb logcat -c
adb shell 'while true; do echo "== $(date +%T.%N | cut -c1-12)"; dumpsys media_session | grep -nE "obelus|Sessions Stack|Media button session" | cut -c1-200; dumpsys activity services io.github.ladysharkyshark.obelus.debug | grep "ServiceRecord{"; sleep .4; done' > out/watch.txt &
W=$!
for i in 1 2 3 4 5; do adb shell am instrument -w -e class $K.ui.OutsideTest $P.test/androidx.test.runner.AndroidJUnitRunner | head -20; done
kill $W
adb logcat -d | grep -E "TestRunner: (started|failed|finished)|MediaSessionStack|MediaResumeListener|ResumeMediaBrowser|Media button session" | cut -c1-250
echo "=== watch"; uniq out/watch.txt | tail -c 60000
