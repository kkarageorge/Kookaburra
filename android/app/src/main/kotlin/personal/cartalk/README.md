# Claude voice mode from the car screen

Starts voice mode in the official Claude app from Kookaburra's car menu. Copied from the open-source
"Talk to Claude" (MIT, see LICENSE): https://github.com/offdarecord/talk-to-claude at commit 5737906, a fork of
https://github.com/joshunrau/talk-to-claude. To take a later fix, compare with that commit.

- Unchanged from there: `core/` (except one message that names this app, and `Activity`: listening, thinking or speaking, read from Claude's screen), `AndroidAudio`, `AndroidCar`, `AndroidPhone`,
  `HandOffActivity`, `HelperService`, `Report`, and the tests in `src/test`.
- Also ours (2-Jan-2027, voice briefing): `Talk.start(prompt = ...)` types a message into a new chat, sends it, waits for
  Claude's answer and only then starts voice mode; `ClaudeScreen.messageBox`, `sendButton`, `answered`; `HelperService.type`
  (Claude's text boxes only); `UiNode.editable`. The message comes from Kookaburra's `VoiceBrief`, never from the web page.
- Ours: `ClaudePins` (projects pinned for KK from a chat, fetched by `Pins.java`, with short names for the car), `core/CarWords` (the words on the conversation screen, and project names by voice), `ClaudeTile` (what `BriefingService` uses), `ClaudeApp`, `ClaudeSetup` (the setup screen).
- Watch (2-Jan-2027): `WatchLink`/`WatchService` start and stop a conversation when the watch app (`android/wear`) asks, and tell it
  the status (`core/WatchWords`). The watch has no microphone or internet permission: the sound is the phone's or its earbuds'.
  It opens the first pinned project, or the one picked with Use on watch in `ClaudeSetup`, or a new chat (`Project.onWatch`).
  It also lists the pinned projects, and sends a written message (`core/Ask`): typed into the project's chat, sent, and the reply read
  off the screen by wording and position (`ClaudeScreen.reply`). A new Claude version can break that; it never types over a draft.
  Same application id and signing key as the phone app, or Google won't pass the messages. Published in its own release, `watch`.

Rules
- `HelperService` is an accessibility service. It must only ever read or press the Claude app
  (`com.anthropic.claude`) and the Muse app (`com.facebook.aura`). The original app has no internet permission; Kookaburra does, so nothing in this package may
  use the network, and the web page may only open the setup screen, never read or steer Claude.
- Muse (2-Jan-2027, asked for by the owner): `core/MuseTalk.kt` opens Muse on its first screen and presses the phone icon at
  the top right of the chat; `core/MuseScreen.kt` finds it by wording. Muse has no Android Auto support, link or shortcut of its own.
  Claude and Muse never run at once. If a button isn't recognised, the report lists what was there.
- It finds Claude's buttons by their English wording (`core/ClaudeScreen.kt`). A Claude update can break that.
- The car menu (2-Jan-2027): Briefing tab (Today's briefing, and Week ahead when the refresh wrote one), then Talk. The big word on the
  conversation screen is the status. Play after a pause carries the same chat on. Work projects are left off the list on a day off
  (`CarDay`), but still open by voice. Short names and the work mark come from Supabase, never from this repository.
  Muse's icon is read from the Muse app on the phone; `muse_talk` is only the stand-in.
