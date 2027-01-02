#!/usr/bin/env bash
# The phone half on an emulator, with the debug build's stand-in for Duet: a message from the "watch" reaches it,
# its answer comes back, and another app's notification is never read.
set -u
P=io.github.kkarageorge.duetwatch; R=$P/app.duetwatch.mobile.FakeDuetReceiver
log() { adb logcat -d -s DuetListener:V DuetState:V DuetService:V DuetApp:V DuetUpdater:V FakeDuet:V AndroidRuntime:E; }
fail() { echo "FAILED: $1"; log | tail -80; exit 1; }
want() { for _ in $(seq 1 60); do log > duet-log.txt; grep -q "FATAL EXCEPTION" duet-log.txt && fail "crash"; grep -qE "$1" duet-log.txt && { echo "ok: $2"; return; }; sleep 0.5; done; fail "$2"; }
fake() { adb shell "am broadcast -n $R -a app.duetwatch.$1 ${2:-}" >/dev/null; }
adb install -r duet-watch/mobile/build/outputs/apk/debug/mobile-debug.apk || exit 1
adb shell pm grant $P android.permission.POST_NOTIFICATIONS
adb shell input keyevent WAKEUP; adb shell wm dismiss-keyguard; adb logcat -c
adb shell cmd notification allow_listener $P/app.duetwatch.mobile.DuetNotificationListener
adb shell am start -W -n $P/app.duetwatch.mobile.MainActivity >/dev/null
want "listener connected" "notification access works"
sleep 2; adb exec-out screencap -p > duet-phone.png
fake SELECT_FAKE; sleep 3
fake FAKE_DUET "--es text 'Good morning'"
want "duet notification: 1 messages, reply=true" "Duet's message is read"
adb shell "cmd notification post -t Bank other 'Your code is 123456'" >/dev/null
want "ignored a notification from another package" "another app's notification is ignored"
fake FAKE_SEND "--es text 'An idea from the watch'"
want "duet notification: 3 messages" "the watch's message reached Duet and it answered"
sleep 2; fake FAKE_SHAPE
want "thread: C:RECE:12 U:SENT:22 C:RECE:[0-9]+$" "the watch gets the three messages in order, each once"
adb shell dumpsys package $P | grep -qE 'BIND_ACCESSIBILITY|DEVICE_ADMIN' && fail "a permission that was taken out is back"
echo "Phone check passed"
echo "PNG duet-phone $(base64 -w0 duet-phone.png)"
