package io.github.kkarageorge.kookaburra;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/** The "Talk to Claude" icon on the phone: opens straight into a call. Also where the microphone is allowed the first time.
 *  KK is left-handed, so the one button sits at the bottom left. */
public class TalkActivity extends Activity {
  private TextView state, words;
  private Button button;
  private boolean asked;

  @Override protected void onCreate(Bundle b) {
    super.onCreate(b);
    int ink = Color.rgb(0x24, 0x24, 0x24), quiet = Color.rgb(0x5C, 0x5C, 0x5C), pad = dp(20);
    LinearLayout col = new LinearLayout(this);
    col.setOrientation(LinearLayout.VERTICAL);
    col.setBackgroundColor(Color.rgb(0xF5, 0xF5, 0xF5));
    TextView title = text("Talk to Claude", 20, ink); title.setTypeface(Typeface.DEFAULT_BOLD);
    state = text("", 15, ink); state.setPadding(0, dp(4), 0, dp(16));
    state.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
    words = text("", 15, quiet);
    ScrollView mid = new ScrollView(this); mid.addView(words);
    button = new Button(this); button.setAllCaps(false); button.setTextSize(15); button.setTextColor(Color.WHITE); button.setMinHeight(dp(56));
    button.setOnClickListener(v -> { if (TalkService.running) startService(new Intent(TalkService.END).setClass(this, TalkService.class)); else begin(); });
    col.addView(title); col.addView(state);
    col.addView(mid, new LinearLayout.LayoutParams(-1, 0, 1));
    LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(dp(160), -2); bp.gravity = Gravity.START; bp.topMargin = dp(12);
    col.addView(button, bp);
    col.setOnApplyWindowInsetsListener((v, in) -> {
      android.graphics.Insets i = in.getInsets(android.view.WindowInsets.Type.systemBars() | android.view.WindowInsets.Type.displayCutout());
      v.setPadding(i.left + pad, i.top + pad, i.right + pad, i.bottom + pad);
      return android.view.WindowInsets.CONSUMED;
    });
    setContentView(col);
    getWindow().getInsetsController().setSystemBarsAppearance(
        android.view.WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS | android.view.WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS,
        android.view.WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS | android.view.WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS);
    TalkTest.maybe(this, getIntent());
    if (b == null && !getIntent().getBooleanExtra("look", false) && !getIntent().getBooleanExtra("carTest", false)) begin();
  }

  @Override protected void onStart() { super.onStart(); TalkService.watcher = (s, y, c) -> runOnUiThread(this::draw); draw(); }
  @Override protected void onStop() { TalkService.watcher = null; super.onStop(); }

  private void begin() {
    if (TalkService.running) { draw(); return; }
    if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
      if (!asked) { asked = true; requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO, Manifest.permission.POST_NOTIFICATIONS}, 2); return; }
      TalkService.status = "Allow the microphone for Kookaburra in the phone's app settings, then tap Call."; draw(); return;
    }
    if (!Api.signedIn(this) && TalkService.script == null) { startActivity(new Intent(this, MainActivity.class)); finish(); return; } // sign in first
    String p = TalkService.start(this);
    if (p != null) TalkService.status = p;
    draw();
  }

  @Override public void onRequestPermissionsResult(int code, String[] what, int[] got) { begin(); }

  private void draw() {
    boolean on = TalkService.running;
    state.setText(TalkService.status.isEmpty() ? "Tap Call to start." : TalkService.status);
    String t = TalkService.lastYou.isEmpty() ? "" : "You: " + TalkService.lastYou;
    if (!TalkService.lastClaude.isEmpty()) t += (t.isEmpty() ? "" : "\n\n") + "Claude: " + TalkService.lastClaude;
    words.setText(t);
    button.setText(on ? "Hang Up" : "Call");
    GradientDrawable bg = new GradientDrawable(); bg.setCornerRadius(dp(6)); bg.setColor(on ? Color.rgb(0xC5, 0x0F, 0x1F) : Color.rgb(0x0F, 0x6C, 0xBD));
    button.setBackground(bg);
  }

  private TextView text(String s, int sp, int colour) { TextView v = new TextView(this); v.setText(s); v.setTextSize(sp); v.setTextColor(colour); v.setLineSpacing(0, 1.25f); return v; }
  private int dp(int n) { return Math.round(n * getResources().getDisplayMetrics().density); }
}
