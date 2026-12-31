package io.github.kkarageorge.kookaburra;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.net.Uri;
import android.os.Bundle;
import android.webkit.CookieManager;
import android.webkit.JavascriptInterface;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import androidx.webkit.WebViewCompat;
import androidx.webkit.WebViewFeature;
import java.util.Collections;
import org.json.JSONObject;

/** Kookaburra as an Android app: the live page (always the latest), plus the car parts that need an app:
 *  the briefing read aloud in Android Auto (BriefingService) and the morning message you can reply to (Morning). */
public class MainActivity extends Activity {
  static final String HOME = "https://kkarageorge.github.io/Kookaburra/";
  static final String ORIGIN = "https://kkarageorge.github.io";
  private WebView web;
  private boolean injected;
  private Player player;
  private static MainActivity shown;

  @SuppressLint("SetJavaScriptEnabled")
  @Override protected void onCreate(Bundle b) {
    super.onCreate(b);
    web = new WebView(this);
    shown = this;
    player = new Player(this, j -> { if (web != null) web.evaluateJavascript("window.kbPlayer&&window.kbPlayer(" + j + ")", null); });
    web.setVerticalScrollBarEnabled(false);
    web.setHorizontalScrollBarEnabled(false);
    web.setBackgroundColor(Color.rgb(0xF5, 0xF5, 0xF5));
    WebSettings s = web.getSettings();
    s.setJavaScriptEnabled(true);
    s.setDomStorageEnabled(true);
    s.setTextZoom(100); // the page is laid out for the Fold cover screen; large-text settings would squash it
    s.setSupportMultipleWindows(false);
    s.setUserAgentString(s.getUserAgentString() + " KookaburraAndroid/1");
    CookieManager.getInstance().setAcceptThirdPartyCookies(web, true);
    // if the car parts refreshed the sign-in while the app was closed, give the page that session before it starts
    String pending = Api.forPage(this);
    if (pending != null && WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
      WebViewCompat.addDocumentStartJavaScript(web, "try{localStorage.setItem(" + JSONObject.quote(Api.STORE) + "," + JSONObject.quote(pending) + ")}catch(e){}",
          Collections.singleton(ORIGIN));
      injected = true;
    }
    web.setWebViewClient(new WebViewClient() {
      @Override public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) {
        Uri u = r.getUrl();
        if (inApp(u)) return false;
        try { startActivity(new Intent(Intent.ACTION_VIEW, u)); } catch (Exception ignored) { }
        return true;
      }
      @Override public void onPageFinished(WebView v, String url) {
        if (!onSite(url)) return;
        syncFromPage(); player.connect();
        // a sign-in can finish on the Platypus page (same sign-in): once it has, come back to Kookaburra
        Uri u = Uri.parse(url);
        if (u.getPath() != null && u.getPath().startsWith("/Platypus")) v.postDelayed(() -> {
          v.evaluateJavascript("localStorage.getItem(" + JSONObject.quote(Api.STORE) + ")", j -> { if (j != null && !"null".equals(j)) v.loadUrl(HOME); });
        }, 3000);
      }
    });
    // "Check for updates" at the bottom of the page's menu (KK, 30-Dec) also checks the app itself
    web.addJavascriptInterface(new Object() {
      @JavascriptInterface public void checkForUpdates() { runOnUiThread(() -> Updater.check(MainActivity.this, true, (st, v) -> toPage(st, v))); }
      // a card link that opens another of KK's apps (e.g. Osprey, 31-Dec); if that app isn't installed, open the https fallback
      @JavascriptInterface public void openApp(String uri, String fallback) { runOnUiThread(() -> {
        Uri u = Uri.parse(uri == null ? "" : uri); String sc = u.getScheme() == null ? "" : u.getScheme().toLowerCase(java.util.Locale.ROOT);
        boolean ok = sc.matches("[a-z][a-z0-9+.-]*") && !java.util.Arrays.asList("http", "javascript", "file", "content", "intent", "data").contains(sc);
        try { if (!ok) throw new IllegalArgumentException(); startActivity(new Intent(Intent.ACTION_VIEW, u).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); }
        catch (Exception e) { if (fallback != null && fallback.startsWith("https://")) try { startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(fallback))); } catch (Exception ignored) { } }
      }); }
      // "Claude in the car" in the page's menu: only opens the setup screen, the page can't read or steer Claude
      @JavascriptInterface public void claudeSetup() { runOnUiThread(() -> startActivity(new Intent(MainActivity.this, personal.cartalk.ClaudeSetup.class))); }
      // "Briefing Voice" in the page's menu
      // the page's own player: start, play, pause, next, previous, stop. What it is doing comes back through window.kbPlayer
      @JavascriptInterface public void player(String what) { runOnUiThread(() -> player.tell(what)); }
      @JavascriptInterface public void briefingVoice() { runOnUiThread(() -> VoicePicker.show(MainActivity.this)); }
      @JavascriptInterface public long version() { try { return getPackageManager().getPackageInfo(getPackageName(), 0).getLongVersionCode(); } catch (Exception e) { return 0; } }
    }, "KookaburraAndroid");
    android.widget.FrameLayout frame = new android.widget.FrameLayout(this);
    frame.addView(web, new android.widget.FrameLayout.LayoutParams(-1, -1));
    frame.setOnApplyWindowInsetsListener((v, in) -> {
      android.graphics.Insets i = in.getInsets(android.view.WindowInsets.Type.systemBars() | android.view.WindowInsets.Type.displayCutout() | android.view.WindowInsets.Type.ime());
      v.setPadding(i.left, i.top, i.right, i.bottom);
      return android.view.WindowInsets.CONSUMED;
    });
    // the page is always light; the header is white like all KK's apps (30-Dec), so a white status bar with dark icons
    frame.setBackgroundColor(Color.WHITE);
    getWindow().setStatusBarColor(Color.WHITE);
    getWindow().setNavigationBarColor(Color.rgb(0xF5, 0xF5, 0xF5));
    getWindow().getInsetsController().setSystemBarsAppearance(android.view.WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS | android.view.WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS,
        android.view.WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS | android.view.WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS);
    setContentView(frame);
    frame.requestApplyInsets();
    if (b != null) web.restoreState(b); else web.loadUrl(HOME);
    if (checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED)
      requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 1); // for the morning message
    Morning.schedule(this);
    Updater.check(this, false, null);
    selfTest();
  }

  /** Tells the page's "Check for updates" line how the app check went: up, found or error. */
  void toPage(String state, long v) { if (web != null) web.evaluateJavascript("window.kbAppUpdate&&window.kbAppUpdate(" + JSONObject.quote(state) + "," + v + ")", null); }

  static boolean onSite(String url) { try { Uri u = Uri.parse(url); return "https".equals(u.getScheme()) && "kkarageorge.github.io".equals(u.getHost()); } catch (Exception e) { return false; } }

  /** Kookaburra and its sign-in (Supabase, Microsoft; it can finish on Platypus) stay in the app; other links open in the browser. */
  static boolean inApp(Uri u) {
    String h = u.getHost() == null ? "" : u.getHost().toLowerCase(java.util.Locale.ROOT);
    if (!"https".equals(u.getScheme())) return false;
    if (h.equals("kkarageorge.github.io")) { String p = u.getPath() == null ? "" : u.getPath(); return p.startsWith("/Kookaburra") || p.startsWith("/Platypus"); }
    return h.endsWith(".supabase.co") || h.endsWith("microsoftonline.com") || h.endsWith(".microsoft.com")
        || h.endsWith(".live.com") || h.endsWith(".msauth.net") || h.endsWith(".msftauth.net") || h.endsWith(".office.com")
        || h.endsWith(".windows.net") || h.equals("login.live.com");
  }

  /** Copies the page's sign-in to the car parts. If they hold a newer one the page missed, the page gets it and reloads. */
  private void syncFromPage() {
    web.evaluateJavascript("localStorage.getItem(" + JSONObject.quote(Api.STORE) + ")", j -> {
      try {
        String json = j == null || "null".equals(j) ? null : new org.json.JSONTokener(j).nextValue().toString();
        Api.fromPage(this, json);
        Pins.sync(this);
        String pending = Api.forPage(this);
        if (pending != null && !injected) {
          injected = true;
          web.evaluateJavascript("localStorage.setItem(" + JSONObject.quote(Api.STORE) + "," + JSONObject.quote(pending) + ");location.reload()", null);
        }
      } catch (Exception ignored) { }
    });
  }

  /** Test copies only: the emulator's page may be offline, so it never asks for the player itself. */
  static void playerTest() { if (shown != null) shown.player.connect(); }
  @Override protected void onDestroy() { if (shown == this) shown = null; player.close(); super.onDestroy(); }
  @Override protected void onPause() { if (web != null && onSite(web.getUrl())) syncFromPage(); super.onPause(); }
  @Override protected void onResume() {
    super.onResume();
    if (web != null && Api.forPage(this) != null) { injected = false; if (onSite(web.getUrl())) syncFromPage(); }
  }
  @Override protected void onSaveInstanceState(Bundle o) { super.onSaveInstanceState(o); web.saveState(o); }
  @Override public void onBackPressed() { if (web.canGoBack()) web.goBack(); else super.onBackPressed(); }

  /** Test copies only (never the signed release): the emulator check starts the app with --ez selfTest true. It builds the
   *  spoken briefing and the morning message from a bundled sample (no sign-in on the emulator) and posts the message. */
  private void selfTest() {
    if ((getApplicationInfo().flags & android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE) == 0) return;
    if (getIntent() != null && getIntent().getBooleanExtra("claudeTest", false)) { ClaudeTest.start(this); return; }
    if (getIntent() == null || !getIntent().getBooleanExtra("selfTest", false)) return;
    new Thread(() -> {
      try {
        JSONObject d = new JSONObject(SelfTest.BRIEFING), p = new JSONObject(SelfTest.PRIORITIES), done = new JSONObject(SelfTest.DONE), st = new JSONObject(SelfTest.STATS);
        java.time.LocalDate today = java.time.LocalDate.now(Briefing.PERTH);
        d.put("date", today.toString()); p.put("date", today.toString()); st.getJSONObject("adrev").put("date", today.toString());
        Briefing b = Briefing.build(d, p, done, st, null, today, java.time.LocalTime.of(8, 0));
        boolean fin = false; for (Briefing.Point x : b.points) { String l = x.title + ": " + x.text; if (l.contains("household") || l.contains("Old card") || l.contains("Already ticked")) fin = true; android.util.Log.i("KookaburraTest", "point " + l); }
        for (String m : b.message()) android.util.Log.i("KookaburraTest", "message " + m);
        Morning.post(this, b, b.message());
        android.util.Log.i("KookaburraTest", "RESULT points=" + b.points.size() + " todo=" + b.todoCount + " priorities=" + b.priorities.size()
            + " leaked=" + fin);
      } catch (Exception e) { android.util.Log.e("KookaburraTest", "RESULT failed " + e, e); }
    }).start();
  }
}
