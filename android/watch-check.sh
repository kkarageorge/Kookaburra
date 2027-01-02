#!/usr/bin/env bash
# The watch app on an emulated watch with no phone: it opens, says the phone is missing, and every screen fits.
set -u
P=io.github.kkarageorge.kookaburra
log() { adb logcat -d -s ClaudeWatch:I AndroidRuntime:E; }
want() { for _ in $(seq 1 60); do log > watch-log.txt; grep -q "FATAL EXCEPTION" watch-log.txt && { cat watch-log.txt; exit 1; }; grep -q "$1" watch-log.txt && { echo "ok: $2"; return; }; sleep 0.5; done; echo "FAILED: $2"; cat watch-log.txt; exit 1; }
adb install -r android/wear/build/outputs/apk/debug/wear-debug.apk || exit 1
adb shell input keyevent WAKEUP; adb logcat -c
adb shell am start -W -n $P/personal.cartalk.watch.TalkActivity >/dev/null
want "STARTING: Opening Claude" "one push asks for Claude straight away"
want "PROBLEM: " "without a phone it says so instead of waiting"
adb shell cmd package query-activities -a android.intent.action.ASSIST -c android.intent.category.DEFAULT | grep -q "$P" && echo "ok: can be picked for press and hold" || { echo "FAILED: not offered as assistant"; exit 1; }
# the words must be on the screen itself, not only in the log: the emulated watch shows its own "Starting" page for a while
shot() {
  adb shell input keyevent WAKEUP; adb logcat -c; adb shell "am start -n $P/personal.cartalk.watch.TalkActivity --es sample '$2'" >/dev/null; want "${2%%|*}: " "$1 is asked for"
  big=$(echo "$2" | cut -d'|' -f2)
  for _ in $(seq 1 20); do adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1; adb shell cat /sdcard/ui.xml | grep -q "text=\"$big\"" && { sleep 2; adb exec-out screencap -p > watch-$1.png; echo "ok: $1 is on the screen"; return; }; sleep 1; done
  echo "FAILED: $1 never reached the screen"; adb shell dumpsys window | grep mCurrentFocus; adb shell cat /sdcard/ui.xml | head -c 2000; exit 1
}
shot talking 'TALKING|Listening|Tap to stop'
shot problem 'PROBLEM|Couldn’t start|Turn on the helper in Kookaburra'
echo "Watch check passed"
for f in watch-talking watch-problem; do echo "PNG $f $(base64 -w0 $f.png)"; done
