package io.github.kkarageorge.kookaburra;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import java.util.ArrayList;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONObject;
import personal.cartalk.ClaudePins;

/** Fetches the Claude projects pinned for KK from a chat (31-Dec): kb-car/claude-pins {number, items:[{name, link, icon}]}.
 *  Raise the number to send a new list. It needs the app's sign-in; without it, nothing happens until the next time. */
final class Pins {
  static void sync(Context c) {
    Context a = c.getApplicationContext();
    if (!Api.signedIn(a)) return;
    new Thread(() -> {
      try {
        JSONObject d = Api.doc(a, "kb-car", "claude-pins");
        if (d != null) new Handler(Looper.getMainLooper()).post(() -> use(a, d));
      } catch (Exception e) { android.util.Log.w("KookaburraPins", "not now: " + e.getClass().getSimpleName()); }
    }).start();
  }

  static void use(Context c, JSONObject d) {
    List<String> names = new ArrayList<>(), links = new ArrayList<>(), icons = new ArrayList<>();
    JSONArray it = d.optJSONArray("items");
    for (int i = 0; it != null && i < it.length(); i++) {
      JSONObject x = it.optJSONObject(i); if (x == null) continue;
      names.add(x.optString("name")); links.add(x.optString("link")); icons.add(x.optString("icon"));
    }
    if (ClaudePins.apply(c, d.optInt("number"), names, links, icons)) BriefingService.claudePinsChanged();
  }
}
