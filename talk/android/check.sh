#!/usr/bin/env bash
# Emulator check for Talk to Claude. Scripted words and a canned answer; the call, microphone and voice are real.
# 0: the phone screen. 1: started from the phone's icon. 2: started by a media button with the app in the background, as Android Auto does. 3: the voice list.
set -u
P=io.github.kkarageorge.talk
ok=1
one() { # name, seconds
  for i in $(seq 1 "$2"); do sleep 1; adb logcat -d -s TalkApp:V TalkCar:V AndroidRuntime:E > "talk-$1.txt"; grep -qE "ended:|FATAL" "talk-$1.txt" && break
    [ "$i" = 7 ] && { adb shell dumpsys telecom | grep -iE "kkarageorge.talk" | head -5 > "talk-$1-call.txt"; adb exec-out screencap -p > "talk-$1.png"; }
  done
  echo "=== $1"; cat "talk-$1.txt" "talk-$1-call.txt"
  grep -q "goodbye check true" "talk-$1.txt" || { echo "$1: goodbye check failed"; ok=0; }
  grep -q "call active" "talk-$1.txt" || { echo "$1: the phone didn't accept the call"; ok=0; }
  grep -q "silenced=false" "talk-$1.txt" || { echo "$1: no microphone"; ok=0; }
  [ "$(grep -c "say [0-9]* letters" "talk-$1.txt")" -ge 5 ] || { echo "$1: not everything was spoken"; ok=0; }
  grep -q "ended: goodbye" "talk-$1.txt" || { echo "$1: the call didn't end by itself"; ok=0; }
  grep -q FATAL "talk-$1.txt" && { echo "$1: crashed"; ok=0; }
  # the phone takes a moment to clear a call after the app hangs up
  for i in $(seq 1 10); do open=$(adb shell dumpsys telecom | grep -A3 "mCalls:" | grep -i kkarageorge.talk); [ -z "$open" ] && break; sleep 1; done
  [ -z "$open" ] || { echo "$1: call left open"; ok=0; }
}
apk=$(ls talk/android/app/build/outputs/apk/debug/*.apk); adb install -r -g "$apk" || exit 1
adb shell wm size 1248x1972; adb shell wm density 520 # the Fold 8 cover screen
adb logcat -c; adb shell am start -W -n $P/.MainActivity --ez look true; sleep 3; adb exec-out screencap -p > talk-home.png
# the menu: Check for updates finds a newer version, says so when there isn't one, and Back closes the menu
menu() { # name, what it should say, extra
  adb logcat -c; adb shell am start -W -S -n $P/.MainActivity --ez look true --ez menuTest true $3
  sleep 2; adb exec-out screencap -p > "talk-menu.png"
  for i in $(seq 1 25); do sleep 1; adb logcat -d -s TalkApp:V AndroidRuntime:E > "talk-$1.txt"; grep -qE "update check:|FATAL" "talk-$1.txt" && break; done
  sleep 1; adb exec-out screencap -p > "talk-$1.png"; cat "talk-$1.txt"
  grep -q "update check: $2" "talk-$1.txt" || { echo "$1: the update check didn't say '$2'"; ok=0; }
}
menu newer "Update found" ""
menu latest "You're up to date" "--ez newest true"
adb shell input keyevent KEYCODE_BACK; sleep 1; adb shell uiautomator dump /sdcard/w.xml >/dev/null; w=$(adb shell cat /sdcard/w.xml)
echo "$w" | grep -q "Close menu" && { echo "Back didn't close the menu"; ok=0; }
echo "$w" | grep -q 'content-desc="Menu"' || { echo "Back left the app"; ok=0; }
# signing out from the menu
see() { adb shell uiautomator dump /sdcard/w.xml >/dev/null; adb shell cat /sdcard/w.xml; }
tap() { # the middle of whatever has this text or description
  b=$(see | tr '>' '\n' | grep -E "(text|content-desc)=\"$1\"" | grep -oE '\[[0-9]+,[0-9]+\]\[[0-9]+,[0-9]+\]' | head -1 | tr -c '0-9\n' ' ')
  [ -z "$b" ] && { echo "no '$1' to tap"; ok=0; return; }; set -- $b; adb shell input tap $((($1 + $3) / 2)) $((($2 + $4) / 2)); sleep 1; }
adb shell am start -W -S -n $P/.MainActivity --ez look true --ez signedInTest true --ez newest true; sleep 2
tap Menu; adb exec-out screencap -p > talk-signout.png; tap "Sign out"
see | grep -q "Sign in to talk to Claude" || { echo "Sign out didn't sign out"; ok=0; }
tap Menu; see | grep -q 'text="Sign out"' && { echo "Sign out is still there when signed out"; ok=0; }
adb shell am force-stop $P; adb logcat -c
adb shell am start -W -n $P/.MainActivity --ez talkTest true
one phone 60
adb shell am force-stop $P; adb logcat -c
adb shell am start -W -n $P/.MainActivity --ez carTest true
sleep 3; adb shell input keyevent KEYCODE_HOME; sleep 20
adb shell dumpsys media_session | grep -iE "kkarageorge.talk|button session" | head
adb shell cmd media_session dispatch play
one car 60
adb logcat -c # last, when the phone has had time to download a voice, as a phone in use has
adb shell am start -W -S -n $P/.MainActivity --ez look true --ez voiceTest true
for i in $(seq 1 60); do sleep 1; adb logcat -d -s TalkApp:V AndroidRuntime:E > talk-voices.txt; grep -qE "voices |FATAL" talk-voices.txt && break; done
sleep 2; adb exec-out screencap -p > talk-voices.png; cat talk-voices.txt
grep -qE "voices [1-9]" talk-voices.txt || { echo "the voice list didn't open"; ok=0; }
code=$(curl -s -o /dev/null -w '%{http_code}' -X POST https://kigbyxxmhxxfdqqacrfc.supabase.co/functions/v1/claude-talk)
echo "Claude's side answers a stranger with $code"; [ "$code" = 401 ] || ok=0
# the pictures go in the log too, because some places that read these checks can't download files
for f in talk-home talk-menu talk-newer talk-latest talk-signout talk-phone talk-voices; do echo "PNG $f $(base64 -w0 $f.png)"; done
[ $ok = 1 ] && echo "Talk check passed" || exit 1
