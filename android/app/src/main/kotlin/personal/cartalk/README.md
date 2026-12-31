# Claude voice mode from the car screen

Starts voice mode in the official Claude app from Kookaburra's car menu. Copied from the open-source
"Talk to Claude" (MIT, see LICENSE): https://github.com/offdarecord/talk-to-claude at commit 5737906, a fork of
https://github.com/joshunrau/talk-to-claude. To take a later fix, compare with that commit.

- Unchanged from there: `core/` (except one message that names this app, and `Activity`: listening, thinking or speaking, read from Claude's screen), `AndroidAudio`, `AndroidCar`, `AndroidPhone`,
  `HandOffActivity`, `HelperService`, `Report`, and the tests in `src/test`.
- Ours: `ClaudePins` (projects pinned for KK from a chat, fetched by `Pins.java`), `ClaudeTile` (what `BriefingService` uses), `ClaudeApp`, `ClaudeSetup` (the setup screen).

Rules
- `HelperService` is an accessibility service. It must only ever read or press the Claude app
  (`com.anthropic.claude`). The original app has no internet permission; Kookaburra does, so nothing in this package may
  use the network. The one thing it ever writes in Claude is the briefing that `BriefingService` hands it, in a new
  chat, when KK taps that button. The web page may only open the setup screen, never read or steer Claude.
- It finds Claude's buttons by their English wording (`core/ClaudeScreen.kt`). A Claude update can break that.
