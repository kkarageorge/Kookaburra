package io.github.kkarageorge.talk;

import android.content.Context;
import android.content.SharedPreferences;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import org.json.JSONObject;

/** The app's own sign-in (Supabase, the same account as Platypus). Only this class refreshes it. */
final class Api {
  static final String URL_BASE = "https://kigbyxxmhxxfdqqacrfc.supabase.co";
  static final String KEY = "sb_publishable_-AiJurIhfKaOyud5vWL25Q_IIr8JYL4"; // public key, the same one the page uses
  static final String STORE = "sb-kigbyxxmhxxfdqqacrfc-auth-token";         // where the page keeps its session
  static final String NEEDED = "You need to sign in again. When you're parked, open the app on the phone.";
  private static final Object LOCK = new Object();

  static class SignedOut extends Exception { SignedOut(String m) { super(m); } }

  private static SharedPreferences prefs(Context c) { return c.getSharedPreferences("session", Context.MODE_PRIVATE); }

  /** Takes over the session the sign-in page made. False if there isn't a complete one yet. */
  static boolean keep(Context c, String json) {
    try {
      JSONObject s = new JSONObject(json);
      if (s.optString("refresh_token").isEmpty() || s.optString("access_token").isEmpty()) return false;
      synchronized (LOCK) { prefs(c).edit().putString("json", json).commit(); }
      return true;
    } catch (Exception e) { return false; }
  }
  static void forget(Context c) { synchronized (LOCK) { prefs(c).edit().clear().commit(); } }
  /** Forgets the sign-in here at once, then tells Supabase to end this one session. The other apps stay signed in. */
  static void signOut(Context c) {
    String j = prefs(c).getString("json", null);
    forget(c);
    if (j != null) new Thread(() -> {
      try {
        HttpURLConnection h = open(URL_BASE + "/auth/v1/logout?scope=local", "POST", new JSONObject(j).getString("access_token"));
        send(h, "{}"); h.getResponseCode();
      } catch (Exception ignored) { }
    }).start();
  }
  static boolean signedIn(Context c) { return prefs(c).getString("json", null) != null; }

  static String token(Context c) throws Exception {
    synchronized (LOCK) {
      String j = prefs(c).getString("json", null);
      if (j == null) throw new SignedOut(NEEDED);
      JSONObject s = new JSONObject(j);
      if (s.optLong("expires_at") - 90 > System.currentTimeMillis() / 1000) return s.getString("access_token");
      JSONObject body = new JSONObject().put("refresh_token", s.getString("refresh_token"));
      HttpURLConnection h = open(URL_BASE + "/auth/v1/token?grant_type=refresh_token", "POST", null);
      send(h, body.toString());
      int code = h.getResponseCode();
      String r = read(h, code);
      if (code == 400 || code == 401) { forget(c); throw new SignedOut(NEEDED); }
      if (code != 200) throw new Exception("Sign-in refresh failed (" + code + ")");
      JSONObject n = new JSONObject(r);
      if (!n.has("expires_at")) n.put("expires_at", System.currentTimeMillis() / 1000 + n.optLong("expires_in", 3600));
      if (!n.has("user") && s.has("user")) n.put("user", s.get("user"));
      prefs(c).edit().putString("json", n.toString()).commit();
      return n.getString("access_token");
    }
  }

  private static HttpURLConnection open(String u, String method, String bearer) throws Exception {
    HttpURLConnection h = (HttpURLConnection) new URL(u).openConnection();
    h.setRequestMethod(method); h.setConnectTimeout(15000); h.setReadTimeout(20000);
    h.setRequestProperty("apikey", KEY);
    h.setRequestProperty("Content-Type", "application/json");
    if (bearer != null) h.setRequestProperty("Authorization", "Bearer " + bearer);
    return h;
  }
  private static void send(HttpURLConnection h, String body) throws Exception {
    h.setDoOutput(true);
    try (OutputStream o = h.getOutputStream()) { o.write(body.getBytes("UTF-8")); }
  }
  private static String read(HttpURLConnection h, int code) throws Exception {
    InputStream in = code >= 400 ? h.getErrorStream() : h.getInputStream();
    if (in == null) return "";
    try (InputStream i = in) { ByteArrayOutputStream b = new ByteArrayOutputStream(); byte[] buf = new byte[16384]; int n; while ((n = i.read(buf)) > 0) b.write(buf, 0, n); return b.toString("UTF-8"); }
  }
}
