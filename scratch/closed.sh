#!/usr/bin/env bash
# TEMPORARY
set -uo pipefail
if [[ -z ${OBELUS_SYSTEM_IMAGE:-} ]]; then exec nix develop .#emulator --command scratch/closed.sh; fi
./emulator.sh --headless --only-start
export ANDROID_SERIAL=emulator-5580
P=io.github.ladysharkyshark.obelus.debug; K=io.github.ladysharkyshark.obelus
mkdir -p out
gradle --quiet :app:installDebug :app:installDebugAndroidTest -Pabi=x86_64 || exit 1
adb shell am instrument -w -e class $K.ui.ClosedCheckTest $P.test/androidx.test.runner.AndroidJUnitRunner
state(){ echo "--- $1"; echo "pid: $(adb shell pidof $P)"; adb shell dumpsys media_session | grep -A25 "$P" | grep -E "state=PlaybackState|description=|active=" | head -4; adb shell dumpsys audio | grep -A6 "Audio Focus stack" ; adb shell dumpsys activity services $P | grep -E "ServiceRecord|isForeground|WhileInUse|allowWhile" | head; }
adb logcat -c
adb shell am start -W -n $P/$K.MainActivity; sleep 6
adb shell input keyevent HOME; sleep 3
adb shell cmd media_session dispatch play; sleep 3; state "1 play with empty queue, app in background"
adb shell cmd media_session dispatch pause; sleep 12; state "2 paused"
adb shell am kill $P; sleep 2
adb shell "kill -9 \$(pidof $P)" ; adb shell "su 0 kill -9 \$(pidof $P)"; sleep 3; state "3 killed"
adb shell cmd media_session dispatch play; sleep 5; state "4 play button while closed"; sleep 3; state "4b still advancing?"
adb shell cmd media_session dispatch pause; sleep 3
TILE=$P/$K.playback.PlayTile
adb shell cmd statusbar add-tile $TILE; sleep 3
adb shell "su 0 kill -9 \$(pidof $P)"; sleep 5; state "5 killed"
adb shell cmd statusbar click-tile $TILE; sleep 6; state "6 tile while closed"
adb shell cmd statusbar expand-settings; sleep 3; adb exec-out screencap -p > out/tile.png
adb shell cmd statusbar collapse
adb shell cmd statusbar click-tile $TILE; sleep 12; state "7 tile pauses"
adb logcat -d > out/log1.txt
adb reboot; sleep 10; adb wait-for-device; until [[ $(adb shell getprop sys.boot_completed | tr -d '\r') == 1 ]]; do sleep 1; done; sleep 30
adb shell wm dismiss-keyguard; adb shell cmd statusbar expand-settings; sleep 4; adb exec-out screencap -p > out/after-reboot.png
state "8 after reboot"
adb shell cmd statusbar collapse; adb shell cmd statusbar click-tile $TILE; sleep 8; state "9 tile after reboot"
adb logcat -d > out/log2.txt
grep -hE "AudioHardening|MediaResume|ForegroundServiceDidNot|ForegroundServiceStartNot|FATAL|AndroidRuntime|MediaSessionImpl|MediaLibrarySession" out/log*.txt | tail -60
