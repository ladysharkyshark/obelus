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
shot(){ adb exec-out screencap -p > out/$1.png; echo "=== IMG $1"; nix run nixpkgs#imagemagick -- out/$1.png -resize 40% -quality 60 jpg:- 2>/dev/null | base64 -w 0; echo; echo "=== END"; }
killit(){ adb shell "su 0 kill -9 \$(pidof $P)"; sleep 4; }
TILE=$P/$K.playback.PlayTile
adb shell cmd statusbar add-tile $TILE; sleep 4
adb shell cmd statusbar click-tile $TILE; sleep 5
adb shell cmd statusbar expand-settings; sleep 4; shot playing; adb shell cmd statusbar collapse
adb shell cmd media_session dispatch pause; sleep 2; killit; state "2 killed"
adb shell cmd media_session dispatch play; sleep 5; state "3 play button while closed"
adb shell cmd media_session dispatch pause; sleep 2; killit
ui(){ adb shell dumpsys activity service com.android.systemui/.SystemUIService > out/sysui-$1.txt; grep -n -iE "resumeComponents|resumption=|resumeAction" out/sysui-$1.txt | cut -c1-900 | head -20; grep -nE "MediaData\(.*obelus" out/sysui-$1.txt | cut -c1-1500 | head -5; }
ui closed; adb shell cmd statusbar expand-notifications; sleep 3; adb shell cmd statusbar expand-settings; sleep 4; shot closed; adb shell cmd statusbar collapse
adb logcat -d > out/log1.txt
adb reboot; sleep 10; adb wait-for-device; until [[ $(adb shell getprop sys.boot_completed | tr -d '\r') == 1 ]]; do sleep 1; done; sleep 30
adb shell wm dismiss-keyguard; ui reboot; adb shell cmd statusbar expand-notifications; sleep 3; adb shell cmd statusbar expand-settings; sleep 12; shot reboot; adb logcat -d | grep -iE "media|obelus" | grep -viE "No result|mediaprovider|codec|mediametrics|MediaPlayerWrapper|Bluetooth|avrcp" | cut -c1-260 | tail -80; adb shell cmd statusbar collapse
adb shell cmd media_session dispatch play; sleep 6; state "4 play button after reboot"
adb logcat -d > out/log2.txt
grep -hE "AudioHardening|MediaResume|ForegroundServiceDidNot|ForegroundServiceStartNot|FATAL|Error.*obelus|MediaLibrarySession|MediaButtonReceiver|ResumeMediaBrowser|MediaDataManager|MediaDataProcessor" out/log*.txt | tail -60
echo "=== the test"
adb logcat -c
adb shell am instrument -w -e class $K.ui.OutsideTest $P.test/androidx.test.runner.AndroidJUnitRunner | head -20
adb logcat -d | grep -E "TestRunner|MediaButton|MediaSessionService|ForegroundService|FGS|MediaSessionStack|Broadcast" | grep -v "onSessionPlaybackStateChanged\|	at " | tail -110 | cut -c1-420
