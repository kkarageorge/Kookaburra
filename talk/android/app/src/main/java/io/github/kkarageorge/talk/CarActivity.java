package io.github.kkarageorge.talk;

import android.app.Activity;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.WindowManager;
import android.webkit.RenderProcessGoneDetail;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;
import android.widget.TextView;
import java.util.List;
import org.json.JSONArray;

/** The car's screen: the video, filling it. Android Auto opens this only while the car is parked and takes it away when the
 *  car moves; the video then pauses and its place is kept. It uses YouTube's own embedded player. When the video's owner
 *  doesn't allow embedding, it opens the video's normal YouTube page instead. */
public class CarActivity extends Activity {
  private static final String HOME = "https://io.github.kkarageorge.talk"; // YouTube wants to know which app is asking (else error 153)
  private final Handler clock = new Handler(Looper.getMainLooper());
  private FrameLayout root; private TextView note; private WebView web; private View full;
  private WebChromeClient.CustomViewCallback fullDone;
  private String id = ""; private boolean page, shown, ready; private int at, length, saved, waited, patience = 15, lastState = -9;

  @Override protected void onCreate(Bundle b) {
    super.onCreate(b);
    getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    root = new FrameLayout(this); root.setBackgroundColor(Color.BLACK);
    note = new TextView(this); note.setTextColor(Color.WHITE); note.setTextSize(24); note.setGravity(Gravity.CENTER); note.setTypeface(Typeface.DEFAULT_BOLD);
    int pad = Math.round(32 * getResources().getDisplayMetrics().density); note.setPadding(pad, pad, pad, pad);
    root.addView(note, new FrameLayout.LayoutParams(-1, -1));
    root.setOnApplyWindowInsetsListener((v, in) -> { // only what still shows once the bars are hidden
      android.graphics.Insets i = in.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
      v.setPadding(i.left, i.top, i.right, i.bottom); return WindowInsets.CONSUMED; });
    setContentView(root);
    WindowInsetsController w = getWindow().getInsetsController();
    if (w != null) { w.setSystemBarsBehavior(WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE); w.hide(WindowInsets.Type.systemBars()); }
    android.util.Log.i(Store.TAG, "car screen on display " + getDisplay().getDisplayId() + ", " + getResources().getDisplayMetrics().widthPixels + "x" + getResources().getDisplayMetrics().heightPixels);
  }

  @Override protected void onStart() {
    super.onStart(); shown = true; Store.onCar = () -> load(true); Store.remote = this::order;
    Store.car("On the car screen");
    if (web != null) web.onResume();
    load(false); clock.removeCallbacks(tick); clock.postDelayed(tick, 1000);
  }

  /** The car moved off, or something else is on the car screen. */
  @Override protected void onStop() {
    shown = false; clock.removeCallbacks(tick); Store.onCar = null; Store.remote = null; Store.playing = false; keep(); Store.car(""); // place first: the phone reads it when it hears
    if (web != null) { run("cmd('pause')"); web.onPause(); }
    android.util.Log.i(Store.TAG, "car screen hidden, " + id + " paused at " + at);
    super.onStop();
  }
  @Override protected void onDestroy() { clock.removeCallbacksAndMessages(null); drop(); super.onDestroy(); }

  private void keep() { if (!id.isEmpty() && at != saved) { saved = at; Store.place(this, id, at, length); } }
  private void drop() { leaveFull(); if (web != null) { root.removeView(web); web.destroy(); web = null; } }
  private void say(String s) { note.setText(s); note.setVisibility(s.isEmpty() ? View.GONE : View.VISIBLE); if (!s.isEmpty()) note.bringToFront(); }

  /** fresh: a link was just sent from the phone. Otherwise the screen came back, and what was there carries on. */
  private void load(boolean fresh) {
    List<Store.Video> l = Store.all(this);
    if (l.isEmpty()) { say("Copy a YouTube link, then paste it into Cockatoo on your phone"); return; }
    Store.Video v = l.get(0);
    if (!fresh && web != null && v.id.equals(id)) { run("cmd('play')"); return; }
    keep(); id = v.id; at = saved = v.at; length = v.length; page = false; patience = 15; open();
  }

  private void open() {
    ready = false; waited = 0; lastState = -9;
    leaveFull(); if (web == null) make();
    say(page ? "" : "Loading\u2026");
    android.util.Log.i(Store.TAG, "load " + id + " at " + at + (page ? " on its YouTube page" : ""));
    if (page) web.loadUrl("https://m.youtube.com/watch?v=" + id + "&t=" + at + "s");
    else web.loadDataWithBaseURL(HOME + "/", (Store.standIn ? PLAYER.replace("<script src='https://www.youtube.com/iframe_api'></script>", "<script>" + STAND_IN + "</script>") : PLAYER).replace("START", String.valueOf(at)).replace("HOME", HOME).replace("ID", id), "text/html", "utf-8", null);
  }

  private void make() {
    web = new WebView(this); web.setBackgroundColor(Color.BLACK);
    WebSettings s = web.getSettings();
    s.setJavaScriptEnabled(true); s.setDomStorageEnabled(true); s.setMediaPlaybackRequiresUserGesture(false);
    s.setAllowFileAccess(false); s.setAllowContentAccess(false); s.setGeolocationEnabled(false);
    web.setWebViewClient(new WebViewClient() {
      @Override public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) { // stay on the video
        if (!r.isForMainFrame()) return false;
        String h = r.getUrl().getHost();
        return !(page && "https".equals(r.getUrl().getScheme()) && h != null && (h.endsWith(".youtube.com") || h.equals("consent.google.com")));
      }
      @Override public void onPageFinished(WebView v, String u) { if (page) v.evaluateJavascript(PAGE, null); }
      @Override public boolean onRenderProcessGone(WebView v, RenderProcessGoneDetail d) { drop(); if (shown) open(); else id = ""; return true; }
    });
    web.setWebChromeClient(new WebChromeClient() {
      @Override public void onShowCustomView(View v, CustomViewCallback done) { leaveFull(); full = v; fullDone = done; root.addView(v, new FrameLayout.LayoutParams(-1, -1)); }
      @Override public void onHideCustomView() { leaveFull(); }
    });
    root.addView(web, new FrameLayout.LayoutParams(-1, -1)); web.requestFocus();
  }
  private void leaveFull() {
    if (full == null) return;
    root.removeView(full); full = null;
    WebChromeClient.CustomViewCallback d = fullDone; fullDone = null; if (d != null) d.onCustomViewHidden();
  }

  private void run(String js) { if (web != null) web.evaluateJavascript("window.cmd&&" + js, null); }

  /** From the phone's buttons. Asks the player again straight after, so the phone doesn't lag. */
  private void order(String js) { android.util.Log.i(Store.TAG, "phone asks " + js); run(js); clock.removeCallbacks(tick); clock.postDelayed(tick, 350); }

  /** Once a second: ask the player how it's going. (Asking, rather than letting pages call the app, keeps the app out of their reach.) */
  private final Runnable tick = new Runnable() {
    @Override public void run() {
      clock.postDelayed(this, 1000);
      if (web == null || id.isEmpty()) return;
      final String asked = id; final boolean onPage = page;
      web.evaluateJavascript("window.look?look():null", r -> { if (shown && asked.equals(id) && onPage == page) hear(r); });
    }
  };

  /** [state, seconds, error, length]: states are YouTube's (-1 not started, 0 ended, 1 playing, 2 paused, 3 loading, 5 ready). */
  private void hear(String r) {
    int st = -9, t = 0, err = 0;
    try { JSONArray a = new JSONArray(r); st = a.getInt(0); t = a.getInt(1); err = a.getInt(2); length = Math.max(0, a.optInt(3)); } catch (Exception e) { /* not there yet */ }
    if (st != lastState) { lastState = st; android.util.Log.i(Store.TAG, "player state " + st + " at " + t + (err == 0 ? "" : " error " + err)); }
    if (err != 0 && !page) { // 101 and 150: no embedding allowed; 153: YouTube didn't accept the app. The page works for all of them
      if (err == 100 || err == 2) { say("That video isn't available"); return; }
      page = true; open(); return;
    }
    if (st == -9) {
      if (!ready && ++waited >= patience) { patience = Math.min(120, patience * 2); say("No connection. Trying again\u2026"); web.stopLoading(); open(); }
      return;
    }
    if (!ready) { ready = true; say(""); }
    if (st == 0) at = 0; else if (t > 0) at = t;
    if (Math.abs(at - saved) >= 5) keep();
    Store.playing = st == 1 || st == 3; Store.at = at; Store.length = length;
    Store.car(st == 1 ? "Playing in the car" : st == 2 ? "Paused in the car" : st == 3 ? "Loading in the car" : st == 0 ? "Finished" : "On the car screen");
    if (Store.onTick != null) Store.onTick.run();
  }

  /** BMW's round controller and the steering wheel arrive as keys. */
  @Override public boolean dispatchKeyEvent(KeyEvent e) {
    String js = null;
    switch (e.getKeyCode()) {
      case KeyEvent.KEYCODE_DPAD_CENTER: case KeyEvent.KEYCODE_ENTER: case KeyEvent.KEYCODE_SPACE: case KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE: js = "cmd('toggle')"; break;
      case KeyEvent.KEYCODE_MEDIA_PLAY: js = "cmd('play')"; break;
      case KeyEvent.KEYCODE_MEDIA_PAUSE: js = "cmd('pause')"; break;
      case KeyEvent.KEYCODE_DPAD_LEFT: js = "cmd('skip',-10)"; break;
      case KeyEvent.KEYCODE_DPAD_RIGHT: js = "cmd('skip',10)"; break;
      default:
    }
    if (js == null || web == null) return super.dispatchKeyEvent(e);
    if (e.getAction() == KeyEvent.ACTION_DOWN) run(js);
    return true;
  }

  private static final String PLAYER = "<!doctype html><meta name=viewport content='width=device-width,initial-scale=1'><meta name=referrer content=strict-origin-when-cross-origin>"
      + "<style>html,body{margin:0;height:100%;background:#000;overflow:hidden}#p{position:absolute;inset:0;width:100%;height:100%;border:0}</style><div id=p></div><script>"
      + "var p,ok=0,err=0;function onYouTubeIframeAPIReady(){p=new YT.Player('p',{videoId:'ID',width:'100%',height:'100%',"
      + "playerVars:{autoplay:1,playsinline:1,rel:0,fs:0,start:START,origin:'HOME',widget_referrer:'HOME'},"
      + "events:{onReady:function(){ok=1;p.playVideo()},onError:function(e){err=e.data}}})}"
      + "function look(){return err?[-1,0,err]:ok?[p.getPlayerState(),Math.floor(p.getCurrentTime()||0),0,Math.floor(p.getDuration()||0)]:null}"
      + "function cmd(c,n){if(!ok)return;if(c=='toggle')c=p.getPlayerState()==1?'pause':'play';"
      + "if(c=='play')p.playVideo();if(c=='pause')p.pauseVideo();if(c=='skip')p.seekTo(Math.max(0,p.getCurrentTime()+n),true);if(c=='seek')p.seekTo(n,true)}"
      + "</script><script src='https://www.youtube.com/iframe_api'></script>";

  /** Emulator check only: a pretend player, because YouTube asks test machines to sign in. It counts seconds while playing. */
  private static final String STAND_IN = "YT={Player:function(i,o){var s=5,t=o.playerVars.start,m=this;document.body.style.background='#331650';"
      + "setInterval(function(){if(s==1)t++},1000);m.getPlayerState=function(){return s};m.getCurrentTime=function(){return t};m.getDuration=function(){return 600};"
      + "m.playVideo=function(){s=1};m.pauseVideo=function(){s=2};m.seekTo=function(n){t=n};setTimeout(o.events.onReady,300)}};onYouTubeIframeAPIReady()";

  /** The same two questions and orders, for a normal YouTube page. */
  private static final String PAGE = "(function(){function v(){return document.querySelector('video')}"
      + "window.look=function(){var x=v();return x?[x.ended?0:x.paused?2:1,Math.floor(x.currentTime||0),0,isFinite(x.duration)?Math.floor(x.duration):0]:[-1,0,0]};"
      + "window.cmd=function(c,n){var x=v();if(!x)return;if(c=='toggle')c=x.paused?'play':'pause';"
      + "if(c=='play')x.play();if(c=='pause')x.pause();if(c=='skip')x.currentTime=Math.max(0,x.currentTime+n);if(c=='seek')x.currentTime=n}})()";
}
