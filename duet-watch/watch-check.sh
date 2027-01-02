#!/usr/bin/env bash
# The watch half on an emulated watch with no phone: it opens, can be picked for press and hold, and the main screens draw.
set -u
P=io.github.kkarageorge.duetwatch
fail() { echo "FAILED: $1"; adb logcat -d -s DuetWatch:V DuetVoice:V DuetLink:V AndroidRuntime:E | tail -60; exit 1; }
alive() { sleep 4; adb logcat -d -s AndroidRuntime:E | grep -q "FATAL EXCEPTION" && fail "$1 crashed"; adb shell pidof $P >/dev/null || fail "$1 is not running"; echo "ok: $1"; }
adb install -r duet-watch/wear/build/outputs/apk/debug/wear-debug.apk || exit 1
adb shell pm grant $P android.permission.RECORD_AUDIO
adb shell input keyevent WAKEUP; adb logcat -c
adb shell am start -W -n $P/app.duetwatch.wear.MainActivity >/dev/null
alive "the app opens with one push"
adb shell cmd package query-activities -a android.intent.action.ASSIST -c android.intent.category.DEFAULT | grep -q "$P" || fail "not offered for press and hold"
echo "ok: can be picked for press and hold"
for d in listening waiting answer conversation phone; do
  adb shell input keyevent WAKEUP
  adb shell am start -S -W -n $P/app.duetwatch.wear.DemoActivity --es demo $d >/dev/null
  alive "screen: $d"; adb exec-out screencap -p > duet-$d.png
done
echo "Watch check passed"
for d in listening waiting answer conversation phone; do echo "PNG duet-$d $(base64 -w0 duet-$d.png)"; done
