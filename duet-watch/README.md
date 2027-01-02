# Duet Watch (KK's copy)

Press a key on the watch, speak, and the message goes to Claude Duet on the phone; the answer comes back to the watch and is read aloud.

This is a cut-down copy of [danmano411/claude-duet-watch](https://github.com/danmano411/claude-duet-watch) by Dan Mano, MIT licence (see `LICENSE`, which must stay). It was copied from commit `174478a`, and the first commit of this folder is that code unchanged, so `git diff` shows everything that was altered.

- `mobile/`: the phone half. It reads the chosen Duet app's notifications and answers through their own reply action. It has no Duet sign-in and no keys.
- `wear/`: the watch half. It has no internet permission.
- `shared/`: what they send each other, over Google's Data Layer. Both halves need the same app id (`io.github.kkarageorge.duetwatch`) and the same signing key.

## Taken out of the original
- Updates from the original project, and every automatic update check. **Check now** on the phone is the only thing that uses the network: it reads the `duet-watch` release of this repository.
- The accessibility screen reader, the device admin phone lock, the health scores and the watch face. `ScreenParser.kt` and `withScreen` are left over from the screen reader; nothing calls them, they stay so that fixes from the original still apply.

## Limits that come from Claude Duet
- The phone must be unlocked (Extend Unlock counts). Otherwise the message waits.
- No notification is posted while Duet is open on the phone, so nothing reaches the watch then.
- About 170 characters of each answer arrive, unless Duet has been sent the "Watch-sized replies" note.

## Build and install
`.github/workflows/duet-watch.yml` tests both halves and, on main, publishes `duet-watch-phone.apk` and `duet-watch-watch.apk`. Both have the same app id, so check which file goes to which device: the wrong one replaces the right one without a warning. The first install on the watch is by adb over Wi-Fi; later ones come through **Check now**.
