# Kookaburra

KK's daily briefing, as an installable web app: https://kkarageorge.github.io/Kookaburra/

- Same sign-in and Supabase table as Platypus (`public.platypus_docs`, owner-only). Collections: `kb-briefing` (doc `today` = the briefing JSON built by the 5:45 routine), `kb-priorities`, `kb-stats` (`adrev`, `tcg`, `numbat`), `kb-done` (ticks), `kb-inbox` (Tell Claude notes: status new → seen → done with `reply`).
- `platypus.js` and `vendor/` are copies from the Platypus repo (sign-in + Supabase runtime). Copy them again when Platypus changes them.
- `index.html` is built from the Kookaburra source in the governance project files (head.html + tail.html); the same code runs in the Claude artifact.
- Bump `CACHE` in `sw.js` on each change.
- It lives in its own repo so it installs as its own app: under /Platypus/ the installed Platypus app claimed its links.

## Talk to Claude (Android app)
- A hands-free call with Claude: first item in Kookaburra's list in Android Auto, and its own "Talk to Claude" icon on the phone. Needs Android 14+.
- `TalkService` places a self-managed phone call (Android Telecom), so the car's microphone, speakers and hang-up button work. Speech to text and the voice are the phone's own.
- `supabase/functions/claude-talk` (deployed in Supabase, project kk-personal) answers with Claude, using KK's sign-in for data and the `ANTHROPIC_API_KEY` secret. It reads the board, briefing, notes pages and the notes page `claude-memory`; it can add to that page and leave jobs in `kb-inbox`. Conversations are kept in `car-chats`.
- `android/talk-check.sh` tests it on an emulator. The car itself can only be tested in the car.
