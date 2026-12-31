package io.github.kkarageorge.talk;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.os.Handler;
import android.os.Looper;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONObject;

/** What to play, how far through it is, and the last few videos. Kept on the phone only. The phone screen writes it and the
 *  car screen reads it; both run in the same app, so a change reaches the other straight away. Main thread only. */
final class Store {
  static final String TAG = "Cockatoo";
  static final class Video { String id, title = ""; int at, length; } // both in seconds; length 0 = not known, or live
  static Runnable onPhone, onCar; // told when something changes
  static String car = ""; // what the car screen is doing, "" when it isn't showing
  static Runnable onTick; // once a second while the car screen is showing
  static java.util.function.Consumer<String> remote; // the phone's buttons, sent to the car screen; null when it isn't showing
  static boolean playing; static int at, length; // as last heard from the car screen
  static boolean standIn; // emulator check only
  private static final Handler MAIN = new Handler(Looper.getMainLooper());

  private static SharedPreferences p(Context c) { return c.getApplicationContext().getSharedPreferences("videos", Context.MODE_PRIVATE); }

  /** Newest first; the first one is the one to play. */
  static List<Video> all(Context c) {
    List<Video> l = new ArrayList<>();
    try {
      JSONArray a = new JSONArray(p(c).getString("list", "[]"));
      for (int i = 0; i < a.length(); i++) { JSONObject o = a.getJSONObject(i); Video v = new Video(); v.id = o.getString("id"); v.title = o.optString("title"); v.at = o.optInt("at"); v.length = o.optInt("length"); l.add(v); }
    } catch (Exception e) { android.util.Log.w(TAG, "list unreadable", e); }
    return l;
  }
  private static void save(Context c, List<Video> l) {
    JSONArray a = new JSONArray();
    try { for (Video v : l) a.put(new JSONObject().put("id", v.id).put("title", v.title).put("at", v.at).put("length", v.length)); } catch (Exception e) { return; }
    p(c).edit().putString("list", a.toString()).apply();
  }

  /** start: seconds from the link, or -1 to carry on from where it was left. */
  static void play(Context c, String id, int start) {
    List<Video> l = all(c); Video v = null;
    for (Video x : l) if (x.id.equals(id)) v = x;
    if (v == null) { v = new Video(); v.id = id; } else l.remove(v);
    if (start >= 0) v.at = start;
    l.add(0, v); while (l.size() > 12) l.remove(l.size() - 1);
    save(c, l);
    if (v.title.isEmpty()) name(c.getApplicationContext(), id);
    if (onCar != null) onCar.run();
    if (onPhone != null) onPhone.run();
  }

  static void place(Context c, String id, int at, int length) {
    List<Video> l = all(c);
    for (Video v : l) if (v.id.equals(id) && (v.at != at || v.length != length)) { v.at = at; v.length = length; save(c, l); return; }
  }

  static void car(String s) { if (!s.equals(car)) { car = s; android.util.Log.i(TAG, "phone says: " + s); if (onPhone != null) onPhone.run(); } }

  /** The video's name, from YouTube's public lookup. If it fails the list says "YouTube video". */
  private static void name(Context c, String id) {
    new Thread(() -> {
      try {
        HttpURLConnection h = (HttpURLConnection) new URL("https://www.youtube.com/oembed?format=json&url="
            + URLEncoder.encode("https://www.youtube.com/watch?v=" + id, "UTF-8")).openConnection();
        h.setConnectTimeout(10000); h.setReadTimeout(10000);
        if (h.getResponseCode() != 200) return;
        String t = new JSONObject(new String(h.getInputStream().readAllBytes(), "UTF-8")).optString("title");
        MAIN.post(() -> { List<Video> l = all(c); for (Video v : l) if (v.id.equals(id)) v.title = t; save(c, l); if (onPhone != null) onPhone.run(); });
      } catch (Exception ignored) { }
    }).start();
  }

  /** Extras only the emulator check uses; ignored in the released app. */
  static boolean test(Activity a, Intent i, String what) {
    return (a.getApplicationInfo().flags & ApplicationInfo.FLAG_DEBUGGABLE) != 0 && i != null && i.getBooleanExtra(what, false);
  }
}
