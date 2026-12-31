#!/usr/bin/env bash
# Emulator check for Cockatoo. A second screen the size of a wide car screen stands in for the car. Android Auto itself, and
# its parked check, can only be tried in the car.
set -u
P=io.github.kkarageorge.talk; V1=aqz-KE-bpKQ; V2=M7lc1UVf-VE # Big Buck Bunny; YouTube's own sample
ok=1
bad() { echo "PROBLEM: $1"; ok=0; }
log() { adb logcat -d -s Cockatoo:V AndroidRuntime:E; }
await() { for i in $(seq 1 "$2"); do log | grep -qE "$1" && return 0; sleep 1; done; bad "never saw '$1'"; return 1; }
see() { adb shell uiautomator dump /sdcard/w.xml >/dev/null 2>&1; adb shell cat /sdcard/w.xml; }
tap() { b=$(see | tr '>' '\n' | grep -E "(text|content-desc)=\"$1\"" | grep -oE '\[[0-9]+,[0-9]+\]\[[0-9]+,[0-9]+\]' | head -1 | tr -c '0-9\n' ' ')
  [ -z "$b" ] && { bad "no '$1' to tap"; return; }; set -- $b; adb shell input tap $((($1 + $3) / 2)) $((($2 + $4) / 2)); sleep 1; }
share() { adb shell "am start -W -n $P/.MainActivity -a android.intent.action.SEND -t text/plain --ez quiet true --es android.intent.extra.TEXT '$1'"; }
adb install -r -g "$(ls talk/android/app/build/outputs/apk/debug/*.apk)" || exit 1
adb shell wm size 1248x1972; adb shell wm density 520 # the Fold 8 cover screen
adb shell settings put secure immersive_mode_confirmations confirmed
adb logcat -c; adb shell am start -W -n $P/.MainActivity --ez quiet true; sleep 3; adb exec-out screencap -p > talk-home.png
see | grep -q "Paste a YouTube link" || bad "the empty screen doesn't say what to do"
tap "Paste Link"; see | grep -q "No YouTube link copied" || bad "an empty clipboard isn't explained"
share "https://example.com/nothing"; sleep 1; see | grep -q "link to a YouTube video" || bad "a wrong link isn't explained"
share "Have a look: https://youtu.be/$V1?si=abc&t=60"; await "link $V1 from 60" 10
sleep 4; adb exec-out screencap -p > talk-ready.png; see | grep -q "Ready. Park" || bad "the phone doesn't say it's ready"
# the car
adb shell settings put global overlay_display_devices 1920x720/160; sleep 4
D=$(adb shell dumpsys display | grep -oE "mDisplayId=[0-9]+" | grep -oE "[0-9]+" | sort -un | tail -1); echo "car screen is display $D"
[ "$D" != 0 ] || bad "no second screen"
adb shell cmd package query-activities -a android.intent.action.MAIN -c android.intent.category.CAR_LAUNCHER | grep -q "$P" || bad "not in the car's list of apps"
adb shell am start -W --display "$D" -n $P/.CarActivity
await "car screen on display $D" 15; await "load $V1 at 60" 5
await "player state (-1|1|2|3|5)" 60; sleep 12; adb exec-out screencap -p > talk-car.png
if log | grep -qE "player state 1 "; then echo "the video played"; else echo "NOTE: the player loaded but didn't play here"; fi
# a new link while the car screen is open
share "https://www.youtube.com/watch?v=$V2"; await "load $V2 at 0" 10; sleep 12; adb exec-out screencap -p > talk-new.png
# the car drives off: Android Auto covers the screen
adb shell am start -W --display "$D" -a android.settings.SETTINGS -f 0x18000000; await "car screen hidden, $V2" 15
adb shell am start -W --display "$D" -n $P/.CarActivity; sleep 3
[ "$(log | grep -c 'car screen hidden')" = 1 ] || bad "hidden more than once"
# opened on the car by the phone's icon
adb shell am force-stop $P; adb logcat -c; adb shell am start -W --display "$D" -n $P/.MainActivity --ez quiet true; await "car screen on display $D" 15
adb shell settings delete global overlay_display_devices; sleep 2
menu() { adb logcat -c; adb shell am start -W -S -n $P/.MainActivity --ez menuTest true $3; await "update check: $2" 30; sleep 1; adb exec-out screencap -p > "talk-$1.png"; }
menu newer "Update found" ""; menu latest "You're up to date" "--ez newest true"
tap "Car Setup"; adb exec-out screencap -p > talk-setup.png; see | grep -q "Unknown sources" || bad "Car Setup didn't open"
log > talk-log.txt; log | grep -q FATAL && bad "crashed"
for f in talk-home talk-ready talk-car talk-new talk-latest talk-setup; do echo "PNG $f $(base64 -w0 $f.png)"; done
[ $ok = 1 ] && echo "Cockatoo check passed" || exit 1
