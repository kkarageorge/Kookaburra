#!/usr/bin/env bash
# Called inside the emulator runner. Fails if the app crashes, the sample briefing doesn't build,
# ticked or household-finance items would be read out, or the morning message doesn't post.
set -u
P=io.github.kkarageorge.kookaburra
adb install -r -g android/app/build/outputs/apk/debug/app-debug.apk || exit 1
adb shell am wait-for-broadcast-idle || true  # let Android finish its 'package installed' handling first (30-Dec: it may have cleared the morning message)
adb logcat -c
adb shell am start -W -n $P/.MainActivity --ez selfTest true
ok=1
for i in $(seq 1 30); do
  sleep 2
  adb logcat -d -s KookaburraTest:V KookaburraMorning:I KookaburraAudio:I AndroidRuntime:E > emulator-log.txt 2>/dev/null
  if grep -q "FATAL EXCEPTION" emulator-log.txt; then echo "App crashed"; ok=0; break; fi
  if grep -q "RESULT" emulator-log.txt; then break; fi
done
# a freshly started phone can take a while to show the message
for i in $(seq 1 20); do adb shell dumpsys notification --noredact | grep -q "pkg=$P" && break; sleep 1; done
echo "--- notification ---" >> emulator-log.txt
adb shell dumpsys notification --noredact | grep -A3 "pkg=$P" | head -20 >> emulator-log.txt
echo "--- media browser ---" >> emulator-log.txt
adb shell dumpsys package $P | grep -B1 -A3 "MediaBrowserService" | head -10 >> emulator-log.txt
adb logcat -d -s AndroidRuntime:E >> emulator-log.txt
cat emulator-log.txt | head -80
adb shell pidof $P >/dev/null || { echo "App is not running any more"; ok=0; }
grep -q "RESULT sections=" emulator-log.txt || { echo "Sample briefing didn't build"; ok=0; }
grep -q "leaked=false" emulator-log.txt || { echo "Ticked, old or finance items would be read out"; ok=0; }
grep -q "todo=3 priorities=2" emulator-log.txt || { echo "Wrong to-do or priority count"; ok=0; }
grep -q "pkg=$P" emulator-log.txt || { echo "Morning message didn't post"; adb logcat -d -s NotificationService:V | tail -40; ok=0; }
grep -q "MediaBrowserService" emulator-log.txt || { echo "Car audio service not registered"; ok=0; }
grep -q "FATAL EXCEPTION" emulator-log.txt && ok=0
[ $ok = 1 ] && echo "Emulator check passed" || exit 1
