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
want "CAR menu tab:claude \[claude:new\] \[claude:current\]" "Claude's buttons load without a sign-in or briefing"
want "CAR menu root \[tab:briefing\] \[tab:claude\]" "the car menu has a Briefing tab, then a Talk tab"
want "CAR menu tab:briefing \[claude:brief\]" "the Briefing tab holds the voice briefing and nothing else (read-aloud retired 2-Jan-2027)"
want "CAR rows tab:claude \| Talk to Claude / Helper is off, fix when parked / null \| Carry on / Last Claude chat / null" "the first row says that the helper is off"
want "CAR rows tab:briefing \| Today.s briefing / Helper is off" "on both tabs"

step claude:new
want "error=When parked, turn on the helper in Kookaburra" "with the helper off, the car says what to do"
step drive
want "CAR state=0 .*error=null" "the next drive starts without the old error"
step play; sleep 2; never "CAR state=" "and play has nothing to start"

adb shell wm size 1248x1972; adb shell wm density 520
step setup; sleep 4; adb exec-out screencap -p > claude-setup.png
adb shell input swipe 600 1500 600 300 300; sleep 1; adb exec-out screencap -p > claude-setup2.png
adb shell wm size reset; adb shell wm density reset; sleep 2

adb logcat -c
adb shell settings put secure enabled_accessibility_services $H; adb shell settings put secure accessibility_enabled 1
want "Helper on" "the helper starts"
want "CAR rows tab:claude \| Talk to Claude / New chat / null" "the menu no longer says the helper is off"
adb shell input keyevent HOME; sleep 4
step claude:new
want "StandIn *: voice on" "one tap opens Claude and starts voice mode"
want "CAR state=3 title=Talking to Claude" "the car shows the conversation"
adb logcat -c; adb shell am start -n com.anthropic.claude/testclaude.StandIn --ez banner true >/dev/null
want "StandIn *: resumed" "a paused Claude is resumed"
step pause
want "StandIn *: voice off" "pause leaves voice mode"
want "CAR state=2 title=Claude paused .*sub=Play to carry on" "the car shows it has stopped and what play does"
sleep 3; never "StandIn *: (WRONG|voice on)" "no other button was pressed and Claude stayed closed"
step play; want "StandIn *: voice on" "play carries on talking"
never "StandIn *: opened https" "in the chat that was open, not a new one"
for s in Listening Thinking Speaking; do
  adb logcat -c; adb shell am start -n com.anthropic.claude/testclaude.StandIn --es status $s >/dev/null
  want "CAR state=3 title=$s .*sub=Claude" "the car shows $s as the big word"
done
step pause; want "CAR state=2 title=Claude paused" "and it stops again"

# the watch's button: the same start and stop, without the car menu
adb shell input keyevent HOME; sleep 2
step watch:start
want "WATCH STARTING.Opening Claude" "the watch hears that Claude is opening"
want "StandIn *: voice on" "a push on the watch starts voice mode"
want "WATCH TALKING" "and the watch is told when to talk"
step watch:start; want "WATCH TALKING" "another push shows the conversation that is running"
sleep 2; never "StandIn *: (voice off|opened https)" "and doesn't start a second one"
step watch:stop
want "StandIn *: voice off" "a tap on the watch leaves voice mode"
want "WATCH IDLE.Stopped" "and the watch says so"

# Muse: its own voice call, never at the same time as Claude
adb install -r android/test-muse/build/outputs/apk/debug/test-muse-debug.apk || exit 1
step claude:muse
want "StandIn *: muse call on" "one tap opens Muse and starts its voice call"
want "CAR state=3 title=Talking to Muse" "the car shows the Muse call"
step pause
want "StandIn *: muse call off" "pause hangs up on Muse"
want "CAR state=2 title=Muse call ended" "the car shows the call has ended"
sleep 3; never "StandIn *: (WRONG|muse call on)" "nothing else in Muse was pressed and it stayed hung up"
step play; want "StandIn *: muse call on" "play calls Muse again"
want "CAR state=3 title=Talking to Muse" "and the car shows it"
step claude:new; want "StandIn *: muse call off" "asking for Claude hangs up on Muse first"
want "CAR state=6 title=Switching to Claude" "the car says it is switching"
want "CAR state=3 title=Talking to Claude" "then Claude starts"
step claude:muse; want "StandIn *: voice off" "asking for Muse closes Claude first"
want "CAR state=6 title=Switching to Muse" "the car says it is switching"
want "CAR state=3 title=Talking to Muse" "then Muse starts"
step pause; want "CAR state=2 title=Muse call ended" "and stops"
# the tab as the car asks for it, now that Muse is installed
step workday; sleep 1
step pin; want "\[claude:muse\] \[claude:project:chan_TestProject1" "Muse and a pinned project appear in the car"
want "CAR rows tab:claude .*\| Testing / null / Projects" "the project has its short name, under a heading"
step claude:project:chan_TestProject1
want "opened https://claude.ai/code/project/chan_TestProject1" "the project tile opens that project"
want "CAR state=3 title=Talking to Claude .*sub=Testing" "voice mode starts in the project"
adb logcat -c; adb shell am start -n com.anthropic.claude/testclaude.StandIn --es status Thinking... >/dev/null
want "CAR state=3 title=Thinking .*sub=Testing" "the car shows when Claude is thinking"
step watch:stop; want "StandIn *: voice off" "the watch stops a conversation in a project"
adb shell input keyevent HOME; sleep 2
step watch:start
want "WATCH STARTING.Opening Claude.Testing" "the watch names the pinned project it opens"
want "opened https://claude.ai/code/project/chan_TestProject1" "a push on the watch opens that project"
want "WATCH TALKING" "and talks"
step watch:start:new
want "WATCH STARTING.Switching.New chat" "picking something else on the watch switches"
want "StandIn *: voice off" "the chat in the project closes first"
want "opened https://claude.ai/new" "then a new chat opens"
want "WATCH TALKING" "and talks"
step watch:stop; want "StandIn *: voice off" "and stops"
step watch:projects; want "WATCH list chan_TestProject1 Testing.current Carry on.new New chat" "the watch gets the list, its own project first"
step watch:start:chan_Gone; want "WATCH PROBLEM.Project not pinned" "a project that isn't pinned is never swapped for another"
step watch:start:current; want "WATCH TALKING" "carry on talks"
never "StandIn *: opened https" "in the chat that was open"
step watch:stop; want "StandIn *: voice off" "and stops"
step claude:project:chan_TestProject1; want "CAR state=3 title=Talking to Claude .*sub=Testing" "the car can start it again"
step claude:new; want "CAR state=6 title=Switching to a new chat" "another Claude chat closes this one first"
want "opened https://claude.ai/new" "and then opens"
want "CAR state=3 title=Talking to Claude" "and talks"
step say:play_testing_on_kookaburra; want "opened https://claude.ai/code/project/chan_TestProject1" "a project opens by its short name, by voice"
want "CAR state=3 title=Talking to Claude .*sub=Testing" "and talks"
step pause; want "StandIn *: voice off" "pause still closes the conversation"
step all
want "KookaburraAudio: state 7" "a tile left over from the read-aloud briefing asks for the voice briefing (here: asks for sign-in)"
step pin; sleep 2; never "CAR menu tab:claude" "the same list of pins is used only once"

step week; want "CAR menu tab:briefing \[claude:brief\] \[claude:week\]" "Week ahead shows when there is one"
want "CAR menu tab:claude \[claude:new\] \[claude:current\] \[claude:muse\]$" "a work project is off the list on a day off"
step say:testing; want "opened https://claude.ai/code/project/chan_TestProject1" "but still opens by voice"
want "CAR state=3 title=Talking to Claude" "and talks"
step pause; want "CAR state=2 title=Testing paused" "and pauses by name"
# the test of the watch's microphone: an emulator has no watch, so it must open its call, say so, and hang up
adb shell pm grant $P android.permission.BLUETOOTH_CONNECT
step watchcall
want "Watch test: Try 1 of 3" "the watch test starts"
want "Watch test: 0 Bluetooth devices for calls" "the watch test opens its call"
want "Watch test: Android doesn't offer the watch" "and says that there is no watch"
sleep 2; never "StandIn *: voice on" "without starting Claude"
adb shell dumpsys telecom | grep -q "State=ACTIVE\|state=ACTIVE" && fail "the call stayed open"
adb shell pidof $P >/dev/null || fail "app is not running any more"
echo "Claude check passed"
for f in claude-setup claude-setup2; do echo "PNG $f $(base64 -w0 $f.png)"; done
