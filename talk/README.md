# Cockatoo

Plays a YouTube link on the car's Android Auto screen while the car is parked. Paste the link on the phone, or share it from YouTube. Its own app, with its own icon and updates. No account and no server. (Until 31 Dec 2026 it was "Talk to Claude", which is why the folder, package `io.github.kkarageorge.talk` and release tag are called `talk`. Don't rename them: installed copies would stop updating.)

- `MainActivity`: the phone screen and the share-menu entry. `Links` finds the video in the text. `Store` keeps the last 12 videos and how far through each one is, on the phone only.
- The phone screen also controls the car: play, pause, 10-second skips and the bar go through `Store.remote`, and the car screen reports back every second.
- "Carry On in YouTube" opens the video at the same spot in the YouTube app, for the sound while driving. Android Auto closes the car screen outside Park, and YouTube allows background play only in its own app with Premium, so don't try to keep the embedded player going.
- `CarActivity`: the car screen (`CAR_LAUNCHER`), using YouTube's embedded player. If a video can't be embedded, it opens the video's YouTube page.
- **Parked only.** Android Auto opens this kind of app only when parked and removes it when the car moves; the video then pauses. The app has no driving check of its own and must never be marked `distractionOptimized`.
- **Marked as a game.** Google lists games as the only parked apps open to everyone on Android Auto; video apps are for invited partners. Installed directly, it needs Android Auto's developer setting "Unknown sources" and Android 15 or later. A change by Google could hide it.
- Release: merging a change under `talk/android/` builds it and publishes `Talk.apk` to the `talk` release; the app offers the update itself. Same signing key as Kookaburra (`../android/upload-key.p12`); never replace it.
- `android/check.sh` tests it on an emulator with a second screen. The car itself can only be tested in the car.
- `../supabase/functions/claude-talk` belonged to the old app and nothing uses it now.
