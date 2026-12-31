package io.github.kkarageorge.talk;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.content.res.ColorStateList;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.Display;
import android.view.Gravity;
import android.view.View;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.util.List;

/** The phone screen: paste a YouTube link (or share one here) and it plays on the car screen. KK is left-handed, so the
 *  button sits at the bottom left. */
public class MainActivity extends Activity {
  static final int INK = Color.rgb(0x24, 0x24, 0x24), QUIET = Color.rgb(0x5C, 0x5C, 0x5C), LINE = Color.rgb(0xD1, 0xD1, 0xD1), BRAND = Color.rgb(0x33, 0x16, 0x50);
  private TextView title, state; private LinearLayout recent; private Drawer menu;
  private String problem = "";

  @Override protected void onCreate(Bundle b) {
    super.onCreate(b);
    if (getDisplay() != null && getDisplay().getDisplayId() != Display.DEFAULT_DISPLAY) { // opened on the car by the phone's icon
      shared(getIntent()); startActivity(new Intent(this, CarActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); finish(); return;
    }
    LinearLayout page = column(); page.setBackgroundColor(Color.WHITE);
    page.addView(Drawer.header(this, Drawer.MENU, v -> menu.open()), new LinearLayout.LayoutParams(-1, dp(56)));
    page.addView(Drawer.line(this), new LinearLayout.LayoutParams(-1, 1));

    LinearLayout col = column(); col.setPadding(dp(16), dp(16), dp(16), dp(16)); col.setBackgroundColor(Color.rgb(0xF5, 0xF5, 0xF5));
    title = text(20, INK); title.setTypeface(Typeface.DEFAULT_BOLD); title.setMaxLines(3); title.setEllipsize(TextUtils.TruncateAt.END); col.addView(title);
    state = text(15, INK); state.setPadding(0, dp(4), 0, dp(16)); state.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE); col.addView(state);
    recent = column(); ScrollView mid = new ScrollView(this); mid.addView(recent); col.addView(mid, new LinearLayout.LayoutParams(-1, 0, 1));
    Button paste = new Button(this); paste.setText("Paste Link"); paste.setAllCaps(false); paste.setTextSize(16); paste.setTextColor(Color.WHITE); paste.setStateListAnimator(null);
    GradientDrawable g = new GradientDrawable(); g.setCornerRadius(dp(6)); g.setColor(Color.rgb(0x0F, 0x6C, 0xBD));
    paste.setBackground(new RippleDrawable(ColorStateList.valueOf(Color.argb(60, 255, 255, 255)), g, null)); paste.setOnClickListener(v -> paste());
    LinearLayout.LayoutParams pp = new LinearLayout.LayoutParams(dp(180), dp(56)); pp.topMargin = dp(12); col.addView(paste, pp);
    page.addView(col, new LinearLayout.LayoutParams(-1, 0, 1));

    FrameLayout root = new FrameLayout(this); root.setBackgroundColor(Color.WHITE); root.addView(page, new FrameLayout.LayoutParams(-1, -1));
    menu = new Drawer(this, root); menu.item("Play in the Car", true, null); menu.item("Car Setup", false, this::setup);
    root.setOnApplyWindowInsetsListener((v, in) -> {
      android.graphics.Insets i = in.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
      v.setPadding(i.left, i.top, i.right, i.bottom); return WindowInsets.CONSUMED; });
    setContentView(root);
    int light = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
    getWindow().getInsetsController().setSystemBarsAppearance(light, light);
    if (b == null) shared(getIntent());
    if (Store.test(this, getIntent(), "menuTest")) { menu.open(); title.postDelayed(menu::look, 6000); }
    else if (!Store.test(this, getIntent(), "quiet")) Updater.check(this, null);
  }

  @Override protected void onNewIntent(Intent i) { super.onNewIntent(i); setIntent(i); if (title != null) shared(i); }
  @Override protected void onStart() { super.onStart(); if (title != null) { Store.onPhone = this::draw; draw(); } }
  @Override protected void onStop() { Store.onPhone = null; super.onStop(); }

  /** From the share menu. Opening the app again from the recent apps list repeats the old share, so that one is ignored. */
  private void shared(Intent i) {
    if (Store.test(this, i, "standIn")) Store.standIn = true;
    if (i == null || !Intent.ACTION_SEND.equals(i.getAction()) || (i.getFlags() & Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY) != 0) return;
    CharSequence t = i.getCharSequenceExtra(Intent.EXTRA_TEXT); take(t, "That isn't a link to a YouTube video.");
  }

  private void paste() {
    ClipData c = getSystemService(ClipboardManager.class).getPrimaryClip();
    take(c == null || c.getItemCount() == 0 ? null : c.getItemAt(0).coerceToText(this), "No YouTube link copied. In YouTube tap Share, then Copy link, then come back here.");
  }

  private void take(CharSequence t, String none) {
    Links l = Links.find(t == null ? null : t.toString());
    android.util.Log.i(Store.TAG, "link " + (l == null ? "none" : l.id + " from " + l.start));
    problem = l == null ? none : "";
    if (l == null) draw(); else Store.play(this, l.id, l.start > 0 ? l.start : -1);
  }

  private static String name(Store.Video v) { return v.title.isEmpty() ? "YouTube video" : v.title; }

  private void draw() {
    if (title == null) return; // on the car screen
    List<Store.Video> l = Store.all(this);
    title.setText(l.isEmpty() ? "Paste a YouTube link" : name(l.get(0)));
    state.setText(!problem.isEmpty() ? problem : l.isEmpty() ? "In YouTube tap Share, then Copy link. Or share straight to Cockatoo."
        : Store.car.isEmpty() ? "Ready. Park, then open Cockatoo on the car screen." : Store.car);
    state.setTextColor(problem.isEmpty() ? INK : Color.rgb(0xB4, 0x23, 0x18));
    recent.removeAllViews();
    if (l.size() < 2) return;
    TextView h = text(13, QUIET); h.setText("Recent"); h.setPadding(0, 0, 0, dp(4)); recent.addView(h);
    for (Store.Video v : l.subList(1, l.size())) {
      TextView r = text(16, INK); r.setText(name(v)); r.setMaxLines(2); r.setEllipsize(TextUtils.TruncateAt.END); r.setMinHeight(dp(52)); r.setGravity(Gravity.CENTER_VERTICAL);
      r.setPadding(dp(12), dp(6), dp(12), dp(6)); r.setBackground(new RippleDrawable(ColorStateList.valueOf(Color.argb(24, 0, 0, 0)), new ColorDrawable(Color.WHITE), null));
      r.setOnClickListener(x -> { problem = ""; Store.play(this, v.id, -1); });
      recent.addView(r, new LinearLayout.LayoutParams(-1, -2)); recent.addView(Drawer.line(this), new LinearLayout.LayoutParams(-1, 1));
    }
  }

  private void setup() {
    new AlertDialog.Builder(this).setTitle("Car Setup").setMessage("You only do this once.\n\n1. Open the phone's Settings, Apps, Android Auto, then Additional settings in the app.\n"
        + "2. Scroll down and tap Version 10 times, then OK.\n3. Tap the three dots, Developer settings, and turn on Unknown sources.\n"
        + "4. Unplug or disconnect from the car, then connect again.\n5. While parked, look for Cockatoo among the car's apps.\n\n"
        + "If it isn't there, check Customise launcher in the Android Auto settings.").setPositiveButton("Close", null).show();
  }

  private LinearLayout column() { LinearLayout l = new LinearLayout(this); l.setOrientation(LinearLayout.VERTICAL); return l; }
  private TextView text(int sp, int colour) { TextView v = new TextView(this); v.setTextSize(sp); v.setTextColor(colour); v.setLineSpacing(0, 1.2f); return v; }
  private int dp(int n) { return Math.round(n * getResources().getDisplayMetrics().density); }
}
