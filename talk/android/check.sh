#!/usr/bin/env bash
# Emulator check for Cockatoo. A second screen the size of a wide car screen stands in for the car. Android Auto itself, and
# its parked check, can only be tried in the car.
set -u
P=io.github.kkarageorge.talk; V1=aqz-KE-bpKQ; V2=M7lc1UVf-VE # Big Buck Bunny; YouTube's own sample
ok=1
bad() { echo "PROBLEM: $1"; ok=0; }
log() { adb logcat -d -s Cockatoo:V AndroidRuntime:E; }
await() { for i in $(seq 1 "$2"); do log | grep -qE "$1" && return 0; sleep 1; done; bad "never saw '$1'"; return 1; }
# the reader gives up while the screen keeps changing (a playing video's clock does), so never fall back on an old reading
see() { adb shell rm -f /sdcard/w.xml; for i in 1 2 3; do adb shell uiautomator dump /sdcard/w.xml 2>&1 | grep -q "dumped to" && break; done; adb shell cat /sdcard/w.xml; }
box() { tr '>' '\n' | grep -E "(text|content-desc)=\"$1\"" | grep -oE '\[[0-9]+,[0-9]+\]\[[0-9]+,[0-9]+\]' | head -1 | tr -c '0-9\n' ' '; }
hit() { [ $# -ge 4 ] || { bad "nothing to tap"; return; }; adb shell input -d 0 tap $((($1 + $3) / 2)) $((($2 + $4) / 2)); sleep 1; }
tap() { b=$(see | box "$1"); [ -n "$b" ] && hit $b || bad "no '$1' to tap"; }
share() { adb shell "am start -W --display 0 -n $P/.MainActivity -a android.intent.action.SEND -t text/plain --ez quiet true --es android.intent.extra.TEXT '$1'"; }
adb install -r -g "$(ls talk/android/app/build/outputs/apk/debug/*.apk)" || exit 1
adb shell wm size 1248x1972; adb shell wm density 520; sleep 8 # the Fold 8 cover screen, and time to settle
adb shell settings put secure immersive_mode_confirmations confirmed
adb logcat -c; adb shell am start -W --display 0 -n $P/.MainActivity --ez quiet true; sleep 3; adb exec-out screencap -p > talk-home.png
see | grep -q "Paste a YouTube link" || bad "the empty screen doesn't say what to do"
tap "Paste Link"; see | grep -q "No YouTube link copied" || bad "an empty clipboard isn't explained"
share "https://example.com/nothing"; sleep 1; see | grep -q "link to a YouTube video" || bad "a wrong link isn't explained"
share "Have a look: https://youtu.be/$V1?si=abc&t=60"; await "link $V1 from 60" 10
sleep 4; adb exec-out screencap -p > talk-ready.png; see | grep -q "Link received" || bad "the phone doesn't say it's ready"
# the car
adb shell settings put global overlay_display_devices 1920x720/160; sleep 4
D=$(adb shell dumpsys display | grep -oE "mDisplayId=[0-9]+" | grep -oE "[0-9]+" | sort -un | tail -1); echo "car screen is display $D"
[ "$D" != 0 ] || bad "no second screen"
adb shell cmd package query-activities -a android.intent.action.MAIN -c android.intent.category.CAR_LAUNCHER | grep -q "$P" || bad "not in the car's list of apps"
adb shell am start -W --display "$D" -n $P/.CarActivity
await "car screen on display $D" 15; await "load $V1 at 60" 5
for i in 1 2 3 4 5 6 7 8; do sleep 1; adb exec-out screencap -p > /tmp/e$i.png; log | grep -q "on its YouTube page" && break; cp /tmp/e$i.png talk-embed.png; done
await "player state (-1|1|2|3|5)" 60; sleep 12; adb exec-out screencap -p > talk-car.png
if log | grep -qE "player state 1 "; then echo "the video played"; else echo "NOTE: the player loaded but didn't play here"; fi
# a new link while the car screen is open
share "https://www.youtube.com/watch?v=$V2"; await "load $V2 at 0" 10; sleep 12; adb exec-out screencap -p > talk-new.png
# the car drives off: Android Auto covers the screen
adb shell am start -W --display "$D" -a android.settings.SETTINGS -f 0x18000000; await "car screen hidden, $V2" 15
adb shell am start -W --display "$D" -n $P/.CarActivity; sleep 3
[ "$(log | grep -c 'car screen hidden')" = 1 ] || bad "hidden more than once"
log | tee talk-real.txt | grep Cockatoo | sed 's/^/REAL /'
# the same with a pretend player: plays, keeps its place when the car moves, carries on after
adb shell am force-stop $P; adb logcat -c; share "https://youtu.be/$V1?t=100" >/dev/null
adb shell "am start -W --display 0 -n $P/.MainActivity -a android.intent.action.SEND -t text/plain --ez quiet true --ez standIn true --es android.intent.extra.TEXT 'https://youtu.be/$V1?t=100'"
adb shell am start -W --display "$D" -n $P/.CarActivity; await "player state 1 at 10[0-9]" 20; sleep 6
await "phone says: Playing in the car" 5; adb exec-out screencap -p > talk-playing.png # (the reader looks at the car screen here, so check the log)
adb shell input -d "$D" keyevent KEYCODE_DPAD_RIGHT; sleep 2; adb shell input -d "$D" keyevent KEYCODE_DPAD_CENTER; await "player state 2 at 1[12]" 5
# the phone's own buttons (found while paused, when the screen is still), then dragging the bar to about halfway through the 10 minutes
await "phone says: Paused in the car" 5; adb shell input -d 0 tap 1100 1600; sleep 2; adb exec-out screencap -p > talk-paused.png; w=$(see)
play=$(echo "$w" | box Play); more=$(echo "$w" | box "Forward 10 seconds"); less=$(echo "$w" | box "Back 10 seconds"); b=$(echo "$w" | box "Place in the video"); over=$(echo "$w" | box "Carry On in YouTube")
echo "play $play / forward $more / back $less / bar $b / over $over"; adb logcat -c
echo "$w" | grep -q "Recent" || bad "the list of recent videos is missing"
hit $play; await "phone asks cmd..play" 5; await "phone says: Playing in the car" 5
hit $play; await "phone asks cmd..pause" 5; await "phone says: Paused in the car" 5
hit $play; hit $more; await "phone asks cmd..skip.,10" 5; hit $less; await "phone asks cmd..skip.,-10" 5
set -- $b; [ $# -ge 4 ] || { bad "no bar"; set -- 52 611 1196 754; }
adb shell input -d 0 swipe $((($1 + $3) / 4)) $((($2 + $4) / 2)) $((($1 + $3) / 2)) $((($2 + $4) / 2)) 600; await "phone asks cmd..seek.,(2[6-9]|3[0-3])[0-9]" 5; sleep 2; adb exec-out screencap -p > talk-seek.png
# handing over to the YouTube app before driving off
adb shell pm grant com.google.android.youtube android.permission.POST_NOTIFICATIONS 2>/dev/null # or its question covers the video
adb logcat -c; hit $over; await "hand over $V1 at (2[6-9]|3[0-3])[0-9]" 5; await "phone says: Paused in the car" 5; sleep 4; adb exec-out screencap -p > talk-over.png
if adb shell pm list packages | grep -q "com.google.android.youtube$"; then adb shell dumpsys activity activities | grep -i resumed | grep -q com.google.android.youtube && echo "YouTube opened" || bad "YouTube didn't open"; else echo "NOTE: no YouTube app on this emulator"; fi
adb shell am start -W --display 0 -n $P/.MainActivity --ez quiet true
adb shell am start -W --display "$D" -a android.settings.SETTINGS -f 0x18000000; await "paused at (2[6-9]|3[0-4])[0-9]" 15
sleep 1; adb exec-out screencap -p > talk-away.png
was=$(log | grep -oE "paused at [0-9]+" | tail -1 | grep -oE "[0-9]+"); sleep 8; adb logcat -c
adb shell am start -W --display "$D" -n $P/.CarActivity; sleep 5
adb shell am start -W --display "$D" -a android.settings.SETTINGS -f 0x18000000; await "paused at" 15
now=$(log | grep -oE "paused at [0-9]+" | tail -1 | grep -oE "[0-9]+"); echo "hidden at $was, 8 seconds later came back, hidden again at $now"
[ "$now" -ge "$was" ] && [ "$now" -le $((was + 11)) ] || bad "it didn't stay paused while hidden"
log | grep Cockatoo | sed 's/^/STANDIN /'
# opened on the car by the phone's icon
adb shell am force-stop $P; adb logcat -c; adb shell am start -W --display "$D" -n $P/.MainActivity --ez quiet true; await "car screen on display $D" 15
adb shell settings delete global overlay_display_devices; sleep 2
menu() { adb logcat -c; adb shell am start -W -S --display 0 -n $P/.MainActivity --ez menuTest true $3; await "update check: $2" 30 || log | grep -E "version.txt|couldn.t check"; sleep 1; adb exec-out screencap -p > "talk-$1.png"; }
menu newer "Update found" ""; menu latest "You're up to date" "--ez newest true"
tap "Car Setup"; adb exec-out screencap -p > talk-setup.png; see | grep -q "Unknown sources" || bad "Car Setup didn't open"
log > talk-log.txt; log | grep -q FATAL && bad "crashed"
for f in talk-home talk-ready talk-embed talk-car talk-new talk-playing talk-paused talk-seek talk-over talk-away talk-latest talk-setup; do echo "PNG $f $(base64 -w0 $f.png)"; done
[ $ok = 1 ] && echo "Cockatoo check passed" || exit 1
