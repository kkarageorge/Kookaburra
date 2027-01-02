#!/usr/bin/env bash
# The watch app on an emulated watch with no phone: it opens, says the phone is missing, and every screen fits.
set -u
P=io.github.kkarageorge.kookaburra
log() { adb logcat -d -s ClaudeWatch:I AndroidRuntime:E; }
want() { for _ in $(seq 1 60); do log > watch-log.txt; grep -q "FATAL EXCEPTION" watch-log.txt && { cat watch-log.txt; exit 1; }; grep -q "$1" watch-log.txt && { echo "ok: $2"; return; }; sleep 0.5; done; echo "FAILED: $2"; cat watch-log.txt; exit 1; }
adb install -r android/wear/build/outputs/apk/debug/wear-debug.apk || exit 1
adb shell input keyevent WAKEUP; adb logcat -c
adb shell am start -W -n $P/personal.cartalk.watch.TalkActivity >/dev/null
want "LISTEN" "one push and the watch listens straight away"
adb shell input keyevent BACK; adb shell input keyevent BACK; adb logcat -c
adb shell am start -W -n $P/personal.cartalk.watch.TalkActivity --ez live true >/dev/null
want "STARTING: Opening Claude" "live voice mode asks the phone for Claude"
want "PROBLEM: " "without a phone it says so instead of waiting"
adb shell cmd package query-activities -a android.intent.action.ASSIST -c android.intent.category.DEFAULT | grep -q "$P" && echo "ok: can be picked for press and hold" || { echo "FAILED: not offered as assistant"; exit 1; }
# the words must be on the screen itself, not only in the log: the emulated watch shows its own "Starting" page for a while
shot() {
  adb shell input keyevent WAKEUP; adb logcat -c; adb shell "am start -n $P/personal.cartalk.watch.TalkActivity --es sample '$2' --es as '${3:-state}'" >/dev/null; case "${3:-state}" in list) want "LIST: " "$1 is asked for";; reply) want "REPLY " "$1 is asked for";; *) want "${2%%|*}: " "$1 is asked for";; esac
  big=${4:-$(echo "$2" | cut -d'|' -f2)}
  for _ in $(seq 1 20); do adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1; adb shell cat /sdcard/ui.xml | grep -q "text=\"$big\"" && { sleep 2; adb exec-out screencap -p > watch-$1.png; echo "ok: $1 is on the screen"; return; }; sleep 1; done
  echo "FAILED: $1 never reached the screen"; adb shell dumpsys window | grep mCurrentFocus; adb shell cat /sdcard/ui.xml | head -c 2000; exit 1
}
shot talking 'TALKING|Listening|Tap to stop'
shot problem 'PROBLEM|Couldn’t start|Turn on the helper in Kookaburra'
shot projects 'chan_A PMO|chan_B Finances|chan_C Bowerbird|new New chat' list 'Live voice on phone'
shot reply 'DONE|Added. Your next card is the watch app, and nothing else needs you today.' reply
echo "Watch check passed"
for f in watch-talking watch-problem watch-projects watch-reply; do echo "PNG $f $(base64 -w0 $f.png)"; done
