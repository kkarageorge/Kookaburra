#!/usr/bin/env bash
# Called after emulator-check.sh. Starts, resumes and stops voice mode in a stand-in Claude app from the car menu,
# the way Android Auto would, with the real accessibility helper switched on.
set -u
P=io.github.kkarageorge.kookaburra
H=$P/personal.cartalk.HelperService
log() { adb logcat -d -s KookaburraTest:I StandIn:I TalkToClaude:I KookaburraAudio:I AndroidRuntime:E; }
fail() {
  echo "FAILED: $1"; log | tail -80
  echo "--- phone state"; adb devices; adb shell pidof $P; adb shell dumpsys window | grep mCurrentFocus; adb shell dumpsys activity processes | grep -A3 "$P" | head -12
  adb logcat -d -b main,system | grep -iE "anr|freez|kookaburra" | tail -30; exit 1
}
# in the foreground queue: Android 14 can hold back an ordinary broadcast to an app in the background (31-Dec: no step arrived in 20 s)
step() { adb logcat -c; adb shell am broadcast --receiver-foreground -a kookaburra.TEST --es do "$1" >/dev/null; }
want() { for _ in $(seq 1 40); do log > claude-log.txt; grep -q "FATAL EXCEPTION" claude-log.txt && fail "app crashed"; grep -qE "$1" claude-log.txt && { echo "ok: $2"; return; }; sleep 0.5; done; fail "$2"; }
never() { log | grep -qE "$1" && fail "$2"; echo "ok: $2"; }

adb install -r android/test-claude/build/outputs/apk/debug/test-claude-debug.apk || exit 1
adb shell wm dismiss-keyguard
adb shell am force-stop $P; adb logcat -c
adb shell am start -W -n $P/.MainActivity --ez claudeTest true >/dev/null
want "CAR menu tab:claude \[claude:new\] \[claude:brief\] \[claude:current\]" "Claude's buttons load without a sign-in or briefing"
want "CAR menu root \[tab:claude\] \[tab:briefing\]" "the car menu has a Claude tab and a Briefing tab"
want "CAR menu tab:briefing \[claude:brief\]" "the Briefing tab holds the voice briefing and nothing else (read-aloud retired 2-Jan-2027)"

step claude:new
want "error=When parked, turn on the helper in Kookaburra" "with the helper off, the car says what to do"

adb shell wm size 1248x1972; adb shell wm density 520
step setup; sleep 4; adb exec-out screencap -p > claude-setup.png
adb shell input swipe 600 1500 600 300 300; sleep 1; adb exec-out screencap -p > claude-setup2.png
adb shell wm size reset; adb shell wm density reset; sleep 2

adb logcat -c
adb shell settings put secure enabled_accessibility_services $H; adb shell settings put secure accessibility_enabled 1
want "Helper on" "the helper starts"
adb shell input keyevent HOME; sleep 4
step claude:new
want "StandIn *: voice on" "one tap opens Claude and starts voice mode"
want "CAR state=3 title=Talking to Claude" "the car shows the conversation"
adb logcat -c; adb shell am start -n com.anthropic.claude/testclaude.StandIn --ez banner true >/dev/null
want "StandIn *: resumed" "a paused Claude is resumed"
step pause
want "StandIn *: voice off" "pause leaves voice mode"
want "CAR state=2 title=Talk to Claude" "the car shows it has stopped"
sleep 3; never "StandIn *: (WRONG|voice on)" "no other button was pressed and Claude stayed closed"

# Muse: its own voice call, never at the same time as Claude
adb install -r android/test-muse/build/outputs/apk/debug/test-muse-debug.apk || exit 1
step claude:muse
want "StandIn *: muse call on" "one tap opens Muse and starts its voice call"
want "CAR state=3 title=Talking to Muse" "the car shows the Muse call"
step pause
want "StandIn *: muse call off" "pause hangs up on Muse"
want "CAR state=2 title=Talk to Muse" "the car shows the call has ended"
sleep 3; never "StandIn *: (WRONG|muse call on)" "nothing else in Muse was pressed and it stayed hung up"
step play; want "StandIn *: muse call on" "play calls Muse again"
want "CAR state=3 title=Talking to Muse" "and the car shows it"
step claude:new; want "StandIn *: muse call off" "asking for Claude hangs up on Muse first"
want "CAR state=3 title=Talking to Claude" "then Claude starts"
step claude:muse; want "StandIn *: voice off" "asking for Muse closes Claude first"
want "CAR state=3 title=Talking to Muse" "then Muse starts"
step pause; want "CAR state=2 title=Talk to Muse" "and stops"
# the tab as the car asks for it, now that Muse is installed
step pin; want "\[claude:muse\] \[claude:project:chan_TestProject1" "Muse and a pinned project appear in the car"
step claude:project:chan_TestProject1
want "opened https://claude.ai/code/project/chan_TestProject1" "the project tile opens that project"
want "CAR state=3 title=Test Project" "voice mode starts in the project"
adb logcat -c; adb shell am start -n com.anthropic.claude/testclaude.StandIn --es status Thinking... >/dev/null
want "CAR state=3 title=Test Project .*sub=Thinking" "the car shows when Claude is thinking"
step all
want "KookaburraAudio: state 7" "a tile left over from the read-aloud briefing asks for the voice briefing (here: asks for sign-in)"
step pin; sleep 2; never "CAR menu tab:claude" "the same list of pins is used only once"

step pause; want "StandIn *: voice off" "pause still closes the conversation"
adb shell pidof $P >/dev/null || fail "app is not running any more"
echo "Claude check passed"
for f in claude-setup claude-setup2; do echo "PNG $f $(base64 -w0 $f.png)"; done
