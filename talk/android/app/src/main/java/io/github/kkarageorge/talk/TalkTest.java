package io.github.kkarageorge.talk;

import android.app.Activity;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import java.util.ArrayList;
import java.util.List;

/** Test copies only (never the signed release). --ez talkTest true: a scripted call. --ez carTest true: gets ready for a
 *  call started by a media button while the app is closed, the way Android Auto starts one. */
final class TalkTest {
  static void maybe(Activity a, Intent i) {
    if ((a.getApplicationInfo().flags & ApplicationInfo.FLAG_DEBUGGABLE) == 0 || i == null) return;
    boolean car = i.getBooleanExtra("carTest", false);
    if (!car && !i.getBooleanExtra("talkTest", false)) return;
    TalkService.script = new ArrayList<>(List.of("what's on today"));
    boolean ok = TalkService.isGoodbye("Okay, thanks Claude. Bye!") && TalkService.isGoodbye("that's all") && TalkService.isGoodbye("Goodbye")
        && !TalkService.isGoodbye("goodbye to the old report, what replaced it") && !TalkService.isGoodbye("say bye to Dan for me");
    android.util.Log.i(TalkService.TAG, "goodbye check " + ok);
    if (car) { CarService.test = true; a.startService(new Intent(a, CarService.class)); }
  }

  static boolean voices(Activity a, Intent i) {
    return (a.getApplicationInfo().flags & ApplicationInfo.FLAG_DEBUGGABLE) != 0 && i != null && i.getBooleanExtra("voiceTest", false);
  }

  /** --ez menuTest true opens the menu, then taps Check for updates. --ez newest true pretends this is the latest version. */
  static boolean menu(Activity a, Intent i) { return on(a, i, "menuTest"); }
  static boolean newest(Activity a) { return on(a, a.getIntent(), "newest"); }
  /** --ez signedInTest true: a made-up sign-in, to test signing out. */
  static void signedIn(Activity a, Intent i) {
    if (on(a, i, "signedInTest")) Api.keep(a, "{\"access_token\":\"test\",\"refresh_token\":\"test\",\"expires_at\":4102444800}");
  }
  private static boolean on(Activity a, Intent i, String what) {
    return (a.getApplicationInfo().flags & ApplicationInfo.FLAG_DEBUGGABLE) != 0 && i != null && i.getBooleanExtra(what, false);
  }

  /** Android sends media buttons to the app that last played sound, so play two silent seconds first. */
  static void beHeard() {
    byte[] quiet = new byte[16000 * 2 * 2];
    android.media.AudioTrack t = new android.media.AudioTrack.Builder()
        .setAudioAttributes(new android.media.AudioAttributes.Builder().setUsage(android.media.AudioAttributes.USAGE_MEDIA).build())
        .setAudioFormat(new android.media.AudioFormat.Builder().setSampleRate(16000).setEncoding(android.media.AudioFormat.ENCODING_PCM_16BIT)
            .setChannelMask(android.media.AudioFormat.CHANNEL_OUT_MONO).build())
        .setTransferMode(android.media.AudioTrack.MODE_STATIC).setBufferSizeInBytes(quiet.length).build();
    t.write(quiet, 0, quiet.length); t.play();
    new android.os.Handler(android.os.Looper.getMainLooper()).postDelayed(t::release, 2500);
  }
}
