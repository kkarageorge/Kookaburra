package io.github.kkarageorge.talk;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.webkit.CookieManager;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;
import java.util.Locale;
import org.json.JSONObject;
import org.json.JSONTokener;

/** Signs in once with the same account as Platypus. The website does the sign-in; the app then takes the session over
 *  and clears it from the page, so only the app ever refreshes it. */
public class SignIn extends Activity {
  static final String PAGE = "https://kkarageorge.github.io/Kookaburra/talk/";
  private static final String KEY = JSONObject.quote(Api.STORE);
  private final Handler main = new Handler(Looper.getMainLooper());
  private WebView web;
  private boolean done;

  @SuppressLint("SetJavaScriptEnabled")
  @Override protected void onCreate(Bundle b) {
    super.onCreate(b);
    web = new WebView(this);
    web.setVerticalScrollBarEnabled(false);
    WebSettings s = web.getSettings();
    s.setJavaScriptEnabled(true); s.setDomStorageEnabled(true); s.setTextZoom(100);
    CookieManager.getInstance().setAcceptThirdPartyCookies(web, true);
    web.setWebViewClient(new WebViewClient() {
      @Override public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) {
        if (inApp(r.getUrl())) return false;
        try { startActivity(new Intent(Intent.ACTION_VIEW, r.getUrl())); } catch (Exception ignored) { }
        return true;
      }
    });
    FrameLayout frame = new FrameLayout(this);
    frame.setBackgroundColor(Color.WHITE);
    frame.addView(web, new FrameLayout.LayoutParams(-1, -1));
    frame.setOnApplyWindowInsetsListener((v, in) -> {
      android.graphics.Insets i = in.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout() | WindowInsets.Type.ime());
      v.setPadding(i.left, i.top, i.right, i.bottom);
      return WindowInsets.CONSUMED;
    });
    setContentView(frame);
    int light = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
    getWindow().getInsetsController().setSystemBarsAppearance(light, light);
    web.loadUrl(PAGE);
    main.postDelayed(this::look, 1000);
  }

  /** The sign-in can finish on this page or on Platypus (same site), so watch the site's storage rather than the address. */
  private void look() {
    if (done || isDestroyed()) return;
    if (onSite(web.getUrl())) web.evaluateJavascript("localStorage.getItem(" + KEY + ")", j -> {
      if (done) return;
      try {
        String json = j == null || "null".equals(j) ? null : new JSONTokener(j).nextValue().toString();
        if (!Api.keep(this, json)) return;
        done = true;
        web.evaluateJavascript("localStorage.removeItem(" + KEY + ")", x -> { web.loadUrl("about:blank"); setResult(RESULT_OK); finish(); });
      } catch (Exception ignored) { }
    });
    main.postDelayed(this::look, 700);
  }

  private static boolean onSite(String url) { Uri u = url == null ? null : Uri.parse(url); return u != null && "https".equals(u.getScheme()) && "kkarageorge.github.io".equals(u.getHost()); }

  /** The sign-in's own pages stay in the app; anything else opens in the browser. */
  private static boolean inApp(Uri u) {
    if (!"https".equals(u.getScheme()) || u.getHost() == null) return false;
    String h = u.getHost().toLowerCase(Locale.ROOT);
    return h.equals("kkarageorge.github.io") || h.equals("kigbyxxmhxxfdqqacrfc.supabase.co") || h.endsWith(".microsoftonline.com") || h.endsWith(".microsoft.com")
        || h.endsWith(".live.com") || h.endsWith(".msauth.net") || h.endsWith(".msftauth.net") || h.endsWith(".windows.net");
  }

  @Override public void onBackPressed() { if (web.canGoBack()) web.goBack(); else super.onBackPressed(); }
  @Override protected void onDestroy() { done = true; web.destroy(); super.onDestroy(); }
}
