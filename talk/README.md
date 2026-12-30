# Talk to Claude (Cockatoo)

A hands-free call with Claude, for Android Auto and the phone. Its own app (`io.github.kkarageorge.talk`), with its own sign-in, icon and updates. Needs Android 14+. The app's display name is in `android/app/src/main/res/values/strings.xml`.

- `TalkService` places a self-managed phone call (Android Telecom), so the car's microphone, speakers and hang-up button work. Speech to text and the voice are the phone's own; `Voices` holds the voice list.
- `CarService` puts one item, "Talk to Claude", among Android Auto's media apps.
- `index.html` here is the sign-in page the app opens once (same account as Platypus). The app then takes the session over.
- `../supabase/functions/claude-talk` (deployed in Supabase, project kk-personal) answers with Claude, using KK's sign-in for data and the `ANTHROPIC_API_KEY` secret. It reads the board, briefing, notes pages and the notes page `claude-memory`; it can add to that page and leave jobs in `kb-inbox`. Conversations are kept in `car-chats`.
- Release: merging a change under `talk/android/` builds it and publishes `Talk.apk` to the `talk` release; the app offers the update itself. Same signing key as Kookaburra (`../android/upload-key.p12`); never replace it.
- `android/check.sh` tests it on an emulator. The car itself can only be tested in the car.
