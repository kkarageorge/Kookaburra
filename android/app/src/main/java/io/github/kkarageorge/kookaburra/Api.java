package io.github.kkarageorge.kookaburra;

import android.content.Context;
import android.content.SharedPreferences;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import org.json.JSONArray;
import org.json.JSONObject;

/** Reads and writes Kookaburra's data (Supabase table platypus_docs, collections kb-*) for the car parts,
 *  which run without the page open. They use the same sign-in as the page: the app copies the page's
 *  session here, and hands a refreshed one back to the page, so the two never use an old token. */
final class Api {
  static final String URL_BASE = "https://kigbyxxmhxxfdqqacrfc.supabase.co";
  static final String KEY = "sb_publishable_-AiJurIhfKaOyud5vWL25Q_IIr8JYL4"; // public key, the same one the page uses
  static final String STORE = "sb-kigbyxxmhxxfdqqacrfc-auth-token";         // where the page keeps its session
  private static final Object LOCK = new Object();

  static class SignedOut extends Exception { SignedOut(String m) { super(m); } }

  private static SharedPreferences prefs(Context c) { return c.getSharedPreferences("session", Context.MODE_PRIVATE); }

  /** The page's session JSON, as read from its storage. Kept if it is newer than ours. */
  static void fromPage(Context c, String json) {
    if (json == null || json.isEmpty() || "null".equals(json)) return;
    try {
      JSONObject s = new JSONObject(json);
      if (s.optString("refresh_token").isEmpty()) return;
      synchronized (LOCK) {
        String mine = prefs(c).getString("json", null);
        long myExp = mine == null ? 0 : new JSONObject(mine).optLong("expires_at");
        SharedPreferences.Editor e = prefs(c).edit();
        if (mine != null && new JSONObject(mine).optString("refresh_token").equals(s.optString("refresh_token"))) e.putBoolean("pageBehind", false);
        if (s.optLong("expires_at") >= myExp) { e.putString("json", json).putBoolean("pageBehind", false); }
        e.apply();
      }
    } catch (Exception ignored) { }
  }

  /** A session the page should take over (we refreshed while it was closed), or null. */
  static String forPage(Context c) { return prefs(c).getBoolean("pageBehind", false) ? prefs(c).getString("json", null) : null; }
  static boolean signedIn(Context c) { return prefs(c).getString("json", null) != null; }

  static String token(Context c) throws Exception {
    synchronized (LOCK) {
      String j = prefs(c).getString("json", null);
      if (j == null) throw new SignedOut("Open Kookaburra once and sign in, so the car can read your briefing.");
      JSONObject s = new JSONObject(j);
      if (s.optLong("expires_at") - 90 > System.currentTimeMillis() / 1000) return s.getString("access_token");
      // refresh: the old refresh token stops working, so the page gets the new session next time it opens
      JSONObject body = new JSONObject().put("refresh_token", s.getString("refresh_token"));
      HttpURLConnection h = open(URL_BASE + "/auth/v1/token?grant_type=refresh_token", "POST", null);
      send(h, body.toString());
      int code = h.getResponseCode();
      String r = read(h, code);
      if (code == 400 || code == 401) throw new SignedOut("Kookaburra's sign-in has expired. Open the app once to sign in again.");
      if (code != 200) throw new Exception("Sign-in refresh failed (" + code + ")");
      JSONObject n = new JSONObject(r);
      if (!n.has("expires_at")) n.put("expires_at", System.currentTimeMillis() / 1000 + n.optLong("expires_in", 3600));
      if (!n.has("user") && s.has("user")) n.put("user", s.get("user"));
      prefs(c).edit().putString("json", n.toString()).putBoolean("pageBehind", true).apply();
      return n.getString("access_token");
    }
  }

  /** One document's data, or null if it isn't there. */
  static JSONObject doc(Context c, String collection, String id) throws Exception {
    JSONArray a = new JSONArray(get(c, "/rest/v1/platypus_docs?select=id,data&collection=eq." + enc(collection) + "&id=eq." + enc(id)));
    return a.length() == 0 ? null : a.getJSONObject(0).optJSONObject("data");
  }

  /** Every document in a collection: id -> data. */
  static JSONObject all(Context c, String collection) throws Exception {
    JSONArray a = new JSONArray(get(c, "/rest/v1/platypus_docs?select=id,data&collection=eq." + enc(collection)));
    JSONObject o = new JSONObject();
    for (int i = 0; i < a.length(); i++) { JSONObject r = a.getJSONObject(i); if (r.optJSONObject("data") != null) o.put(r.getString("id"), r.getJSONObject("data")); }
    return o;
  }

  static void put(Context c, String collection, String id, JSONObject data) throws Exception {
    HttpURLConnection h = open(URL_BASE + "/rest/v1/platypus_docs?on_conflict=collection,id", "POST", token(c));
    h.setRequestProperty("Prefer", "resolution=merge-duplicates,return=minimal");
    send(h, new JSONObject().put("collection", collection).put("id", id).put("data", data).toString());
    int code = h.getResponseCode(); read(h, code);
    if (code >= 300) throw new Exception("Couldn't save (" + code + ")");
  }

  private static String get(Context c, String path) throws Exception {
    HttpURLConnection h = open(URL_BASE + path, "GET", token(c));
    int code = h.getResponseCode(); String r = read(h, code);
    if (code == 401) throw new SignedOut("Kookaburra's sign-in has expired. Open the app once to sign in again.");
    if (code != 200) throw new Exception("Couldn't load (" + code + ")");
    return r;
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
  private static String enc(String s) throws Exception { return URLEncoder.encode(s, "UTF-8"); }
}
