# Kookaburra

KK's daily briefing, as an installable web app: https://kkarageorge.github.io/Kookaburra/

- Same sign-in and Supabase table as Platypus (`public.platypus_docs`, owner-only). Collections: `kb-briefing` (doc `today` = the briefing JSON built by the 5:45 routine), `kb-priorities`, `kb-stats` (`adrev`, `tcg`, `numbat`), `kb-done` (ticks), `kb-speech` (doc `today` = the briefing's points as spoken words, written by the refresh, which the voice briefing uses; doc `prefs` = what KK has said he wants from the briefing), `kb-inbox` (Tell Claude notes: status new → seen → done with `reply`).
- `platypus.js` and `vendor/` are copies from the Platypus repo (sign-in + Supabase runtime). Copy them again when Platypus changes them.
- `index.html` is built from the Kookaburra source in the governance project files (head.html + tail.html); the same code runs in the Claude artifact.
- Bump `CACHE` in `sw.js` on each change.
- It lives in its own repo so it installs as its own app: under /Platypus/ the installed Platypus app claimed its links.

`android/` is the Android app: the page, the morning message, and Claude voice mode from the car screen, including the voice briefing where Claude rings KK with the rundown (`BriefingService`, `VoiceBrief`; see `android/app/src/main/kotlin/personal/cartalk/README.md`). The briefing read aloud by the phone's own voice (Play Briefing, Briefing Voice) was retired on 2-Jan-2027 at KK's request: voice mode is the only spoken briefing.

`talk/` is a separate Android app that shares this repo (see its README). It does not use Kookaburra.
