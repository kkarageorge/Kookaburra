package io.github.kkarageorge.talk;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.speech.tts.TextToSpeech;
import android.view.Gravity;
import android.view.View;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.List;

/** The phone screen: Call, what was last said, and which voice Claude uses. Signing in and allowing the microphone happen
 *  here too, once. KK is left-handed, so the buttons sit at the bottom left. */
public class MainActivity extends Activity {
  static final int INK = Color.rgb(0x24, 0x24, 0x24), QUIET = Color.rgb(0x5C, 0x5C, 0x5C), LINE = Color.rgb(0xD1, 0xD1, 0xD1), BRAND = Color.rgb(0x33, 0x16, 0x50);
  private TextView state, words;
  private Button call, voice;
  private boolean asked;
  private Drawer menu;
  private TextToSpeech sampler;

  @Override protected void onCreate(Bundle b) {
    super.onCreate(b);
    int pad = dp(16);
    LinearLayout page = column();
    page.setBackgroundColor(Color.WHITE);
    // the header all KK's apps share: white, 56 high, menu on the left, 28 logo, name in the logo's colour
    page.addView(Drawer.header(this, Drawer.MENU, v -> menu.open()), new LinearLayout.LayoutParams(-1, dp(56)));
    page.addView(Drawer.line(this), new LinearLayout.LayoutParams(-1, 1));

    LinearLayout col = column(); col.setPadding(pad, pad, pad, pad); col.setBackgroundColor(Color.rgb(0xF5, 0xF5, 0xF5));
    state = text("", 20, INK); state.setTypeface(Typeface.DEFAULT_BOLD); state.setPadding(0, 0, 0, dp(12));
    state.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
    words = text("", 15, INK);
    ScrollView mid = new ScrollView(this); mid.addView(words); mid.setVerticalScrollBarEnabled(false);
    col.addView(state); col.addView(mid, new LinearLayout.LayoutParams(-1, 0, 1));
    LinearLayout row = new LinearLayout(this);
    call = button(); call.setOnClickListener(v -> { if (TalkService.running) startService(new Intent(TalkService.END).setClass(this, TalkService.class)); else begin(); });
    voice = button(); voice.setText("Voice"); voice.setTextColor(INK); paint(voice, Color.WHITE, LINE); voice.setOnClickListener(v -> pickVoice());
    LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(dp(140), dp(56)); cp.rightMargin = dp(12);
    row.addView(call, cp); row.addView(voice, new LinearLayout.LayoutParams(dp(100), dp(56)));
    LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(-1, -2); rp.topMargin = dp(12); col.addView(row, rp);
    page.addView(col, new LinearLayout.LayoutParams(-1, 0, 1));
    android.widget.FrameLayout root = new android.widget.FrameLayout(this); root.setBackgroundColor(Color.WHITE);
    root.addView(page, new android.widget.FrameLayout.LayoutParams(-1, -1));
    menu = new Drawer(this, root, this::signOut);
    menu.item("Talk", true, null);
    menu.item("Voice", false, () -> { if (!TalkService.running && voice.isEnabled()) pickVoice(); });
    root.setOnApplyWindowInsetsListener((v, in) -> {
      android.graphics.Insets i = in.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
      v.setPadding(i.left, i.top, i.right, i.bottom);
      return WindowInsets.CONSUMED;
    });
    setContentView(root);
    int light = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
    getWindow().getInsetsController().setSystemBarsAppearance(light, light);
    TalkTest.maybe(this, getIntent());
    if (getIntent().getBooleanExtra("talkTest", false) && TalkService.script != null) begin();
    else if (b == null && TalkService.script == null && !Api.signedIn(this) && !getIntent().getBooleanExtra("look", false)) signIn();
    if (TalkTest.voices(this, getIntent())) pickVoice();
    TalkTest.signedIn(this, getIntent()); // before anything draws
    if (TalkTest.menu(this, getIntent())) { menu.open(); call.postDelayed(menu::look, 6000); }
    else Updater.check(this, null);
  }

  @Override protected void onStart() { super.onStart(); TalkService.watcher = (s, y, c) -> runOnUiThread(this::draw); draw(); }
  @Override protected void onStop() { TalkService.watcher = null; super.onStop(); }
  @Override protected void onDestroy() { hush(); super.onDestroy(); }

  private void signOut() {
    if (TalkService.running) startService(new Intent(TalkService.END).setClass(this, TalkService.class));
    TalkService.status = TalkService.lastYou = TalkService.lastClaude = "";
    Api.signOut(this); draw();
  }
  private void signIn() { startActivityForResult(new Intent(this, SignIn.class), 3); }
  @Override protected void onActivityResult(int code, int result, Intent i) {
    if (code == 3 && result == RESULT_OK) { TalkService.status = ""; allowMic(); }
    draw();
  }

  private boolean mic() { return checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED; }
  private void allowMic() { if (!mic()) requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO, Manifest.permission.POST_NOTIFICATIONS}, 2); }

  private void begin() {
    if (TalkService.running) { draw(); return; }
    if (!Api.signedIn(this) && TalkService.script == null) { signIn(); return; }
    if (!mic()) {
      if (!asked) { asked = true; allowMic(); return; }
      TalkService.status = "Allow the microphone for this app in the phone's settings, then tap Call."; draw(); return;
    }
    String p = TalkService.start(this);
    if (p != null) TalkService.status = p;
    draw();
  }

  @Override public void onRequestPermissionsResult(int code, String[] what, int[] got) { if (asked && mic()) begin(); else draw(); }

  private void draw() {
    boolean on = TalkService.running, in = Api.signedIn(this) || TalkService.script != null;
    state.setText(!in ? "Sign in to talk to Claude" : TalkService.status.isEmpty() ? "Ready to talk" : TalkService.status);
    String t = TalkService.lastYou.isEmpty() ? "" : "You: " + TalkService.lastYou;
    if (!TalkService.lastClaude.isEmpty()) t += (t.isEmpty() ? "" : "\n\n") + "Claude: " + TalkService.lastClaude;
    if (t.isEmpty()) t = in ? "Tap Call, or pick " + getString(R.string.app) + " in Android Auto. Say \"bye\" to hang up." : "Use the same account as Platypus. You only need to do this once.";
    words.setText(t);
    call.setText(on ? "Hang Up" : in ? "Call" : "Sign In"); call.setTextColor(Color.WHITE);
    int c = on ? Color.rgb(0xC5, 0x0F, 0x1F) : Color.rgb(0x0F, 0x6C, 0xBD); paint(call, c, c);
    voice.setVisibility(on ? View.GONE : View.VISIBLE);
  }

  // ---- the voice list ----

  private void hush() { if (sampler != null) { try { sampler.stop(); sampler.shutdown(); } catch (Exception ignored) { } sampler = null; } }

  private void pickVoice() {
    voice.setEnabled(false); voice.setText("Loading");
    hush();
    sampler = new TextToSpeech(this, st -> runOnUiThread(() -> {
      if (sampler == null || isDestroyed()) return;
      android.util.Log.i(TalkService.TAG, "engines " + sampler.getEngines());
      gather(new ArrayList<>(sampler.getEngines()), new ArrayList<>());
    }));
  }

  /** Asks each speech app on the phone (Samsung's, Google's) for its voices, one after another. */
  private void gather(List<TextToSpeech.EngineInfo> left, List<Voices.Choice> found) {
    hush();
    if (isDestroyed()) return;
    if (left.isEmpty()) { showVoices(found); return; }
    TextToSpeech.EngineInfo e = left.remove(0);
    TextToSpeech[] t = new TextToSpeech[1];
    boolean[] moved = {false};
    Runnable next = () -> { if (!moved[0]) { moved[0] = true; gather(left, found); } };
    t[0] = sampler = new TextToSpeech(this, st -> runOnUiThread(() -> {
      android.util.Log.i(TalkService.TAG, "engine " + e.name + " answered " + st + (moved[0] ? ", too late" : ""));
      if (moved[0]) return;
      if (st == TextToSpeech.SUCCESS) found.addAll(Voices.list(t[0], e.name, e.name.startsWith("com.samsung") ? "Samsung" : e.name.startsWith("com.google") ? "Google" : e.label));
      next.run();
    }), e.name);
    voice.postDelayed(next, 15000); // one that never answers mustn't block the rest
  }

  private void showVoices(List<Voices.Choice> all) {
    voice.setEnabled(true); voice.setText("Voice");
    android.util.Log.i(TalkService.TAG, "voices " + all.size());
    AlertDialog.Builder d = new AlertDialog.Builder(this).setNeutralButton("More Voices", (x, w) -> {
      try { startActivity(new Intent("com.android.settings.TTS_SETTINGS")); } catch (Exception e) { startActivity(new Intent(android.provider.Settings.ACTION_SETTINGS)); }
    }).setNegativeButton("Cancel", null).setOnDismissListener(x -> hush());
    if (all.isEmpty()) { d.setTitle("No English voices found").setMessage("Download one in the phone's text-to-speech settings, then come back.").show(); return; }
    String[] names = new String[all.size()]; int[] at = {-1};
    for (int i = 0; i < names.length; i++) {
      names[i] = all.get(i).label;
      if (all.get(i).voice.equals(Voices.chosen(this)) && all.get(i).engine.equals(Voices.engine(this))) at[0] = i;
    }
    d.setTitle("Choose Claude's Voice").setSingleChoiceItems(names, at[0], (x, i) -> { at[0] = i; sample(all.get(i)); })
        .setPositiveButton("Use This Voice", (x, w) -> { if (at[0] >= 0) Voices.save(this, all.get(at[0])); }).show();
  }

  private void sample(Voices.Choice c) {
    hush();
    TextToSpeech[] t = new TextToSpeech[1];
    t[0] = sampler = new TextToSpeech(this, st -> runOnUiThread(() -> {
      if (st != TextToSpeech.SUCCESS || t[0] != sampler) return;
      try { for (android.speech.tts.Voice v : t[0].getVoices()) if (v.getName().equals(c.voice)) t[0].setVoice(v); } catch (Exception ignored) { }
      t[0].speak("Hi Kostas. You have two things on today, and the first one is coffee.", TextToSpeech.QUEUE_FLUSH, null, "sample");
    }), c.engine);
  }

  // ---- small helpers ----

  private LinearLayout column() { LinearLayout l = new LinearLayout(this); l.setOrientation(LinearLayout.VERTICAL); return l; }
  private Button button() { Button v = new Button(this); v.setAllCaps(false); v.setTextSize(15); v.setStateListAnimator(null); return v; }
  private void paint(Button v, int fill, int edge) { GradientDrawable g = new GradientDrawable(); g.setCornerRadius(dp(6)); g.setColor(fill); g.setStroke(dp(1), edge); v.setBackground(g); }
  private TextView text(String s, int sp, int colour) { TextView v = new TextView(this); v.setText(s); v.setTextSize(sp); v.setTextColor(colour); v.setLineSpacing(0, 1.25f); return v; }
  private int dp(int n) { return Math.round(n * getResources().getDisplayMetrics().density); }
}
