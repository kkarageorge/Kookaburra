package io.github.kkarageorge.kookaburra;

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
    if (car) { BriefingService.testTalk = true; a.startService(new Intent(a, BriefingService.class)); }
  }
}
