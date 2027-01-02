package io.github.kkarageorge.talk;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.content.res.ColorStateList;
import android.net.Uri;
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
import android.widget.SeekBar;
import android.widget.Toast;
import android.widget.TextView;
import java.util.List;

/** The phone screen: paste a YouTube link (or share one here) and it plays on the car screen. KK is left-handed, so the
 *  button sits at the bottom left. */
public class MainActivity extends Activity {
  static final int INK = Color.rgb(0x24, 0x24, 0x24), QUIET = Color.rgb(0x5C, 0x5C, 0x5C), LINE = Color.rgb(0xD1, 0xD1, 0xD1), BLUE = Color.rgb(0x0F, 0x6C, 0xBD), BRAND = Color.rgb(0x33, 0x16, 0x50);
  private TextView title, state, now, end; private SeekBar bar; private Button play, less, more, paste; private LinearLayout player; private boolean dragging;
  private LinearLayout recent; private Drawer menu;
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
    state = text(15, INK); state.setPadding(0, dp(4), 0, dp(12)); state.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE); col.addView(state);
    col.addView(player());
    recent = column(); ScrollView mid = new ScrollView(this); mid.setVerticalFadingEdgeEnabled(true); mid.setFadingEdgeLength(dp(28)); mid.addView(recent); col.addView(mid, new LinearLayout.LayoutParams(-1, 0, 1)); // fades out rather than cutting a row in half
    paste = button("Paste Link", "Paste Link"); paste.setOnClickListener(v -> paste());
    LinearLayout.LayoutParams pp = new LinearLayout.LayoutParams(dp(180), dp(56)); pp.topMargin = dp(12); col.addView(paste, pp);
    page.addView(col, new LinearLayout.LayoutParams(-1, 0, 1));

    FrameLayout root = new FrameLayout(this); root.setBackgroundColor(Color.WHITE); root.addView(page, new FrameLayout.LayoutParams(-1, -1));
    menu = new Drawer(this, root); menu.item("Play in the Car", Drawer.PLAY, true, null); menu.item("Car Setup", Drawer.CAR, false, this::setup);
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
  @Override protected void onStart() { super.onStart(); if (title != null) { Store.onPhone = this::draw; Store.onTick = this::tick; draw(); } }
  @Override protected void onStop() { Store.onPhone = null; Store.onTick = null; super.onStop(); }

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
    if (l == null) { draw(); return; }
    Store.play(this, l.id, l.start > 0 ? l.start : -1);
    Toast.makeText(this, Store.car.isEmpty() ? "Link received. Ready for the car" : "Sent to the car screen", Toast.LENGTH_LONG).show(); // still seen if he goes straight back to YouTube
  }

  private static String name(Store.Video v) { return v.title.isEmpty() ? "YouTube video" : v.title; }

  private void draw() {
    if (title == null) return; // on the car screen
    List<Store.Video> l = Store.all(this);
    title.setText(l.isEmpty() ? "Paste a YouTube link" : name(l.get(0)));
    player.setVisibility(l.isEmpty() ? View.GONE : View.VISIBLE);
    paint(paste, l.isEmpty(), true);
    if (!l.isEmpty() && Store.remote == null) { Store.at = l.get(0).at; Store.length = l.get(0).length; }
    tick();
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

  // ---- the car's player, worked from here ----

  private LinearLayout player() {
    player = column(); player.setPadding(0, 0, 0, dp(12));
    bar = new SeekBar(this); bar.setPadding(dp(10), dp(12), dp(10), dp(12)); bar.setContentDescription("Place in the video");
    ColorStateList blue = new ColorStateList(new int[][]{{-android.R.attr.state_enabled}, {}}, new int[]{QUIET, BLUE}); bar.setThumbTintList(blue); bar.setProgressTintList(blue);
    bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
      @Override public void onProgressChanged(SeekBar b, int n, boolean mine) { if (mine) now.setText(clock(n)); }
      @Override public void onStartTrackingTouch(SeekBar b) { dragging = true; }
      @Override public void onStopTrackingTouch(SeekBar b) { dragging = false; Store.at = b.getProgress(); ask("cmd('seek'," + b.getProgress() + ")"); }
    });
    player.addView(bar, new LinearLayout.LayoutParams(-1, dp(44)));
    LinearLayout times = new LinearLayout(this); now = text(13, QUIET); end = text(13, QUIET); end.setGravity(Gravity.END);
    times.addView(now, new LinearLayout.LayoutParams(0, -2, 1)); times.addView(end, new LinearLayout.LayoutParams(0, -2, 1)); player.addView(times);
    LinearLayout row = new LinearLayout(this); row.setPadding(0, dp(8), 0, 0);
    play = button("Play", null); play.setOnClickListener(v -> { boolean p = Store.playing; Store.playing = !p; ask(p ? "cmd('pause')" : "cmd('play')"); });
    less = button("\u221210 s", "Back 10 seconds"); less.setOnClickListener(v -> ask("cmd('skip',-10)"));
    more = button("+10 s", "Forward 10 seconds"); more.setOnClickListener(v -> ask("cmd('skip',10)"));
    for (Button b : new Button[]{play, less, more}) { LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(dp(b == play ? 120 : 88), dp(52)); p.rightMargin = dp(10); row.addView(b, p); }
    player.addView(row);
    Button over = button("Carry On in YouTube", null); over.setOnClickListener(v -> handOver()); paint(over, false, true);
    LinearLayout.LayoutParams op = new LinearLayout.LayoutParams(dp(316), dp(52)); op.topMargin = dp(10); player.addView(over, op); // as wide as the three above it
    return player;
  }

  /** For driving off (1-Jan-2027). Android Auto closes the car screen, and YouTube lets only its own app play with no
   *  picture showing (Premium), so the video moves there at the same spot. */
  private void handOver() {
    List<Store.Video> l = Store.all(this); if (l.isEmpty()) return;
    String id = l.get(0).id; int at = Store.at; Store.playing = false; ask("cmd('pause')");
    android.util.Log.i(Store.TAG, "hand over " + id + " at " + at);
    try {
      startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse("https://www.youtube.com/watch?v=" + id + (at > 0 ? "&t=" + at + "s" : ""))).setPackage("com.google.android.youtube").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
      Toast.makeText(this, "Lock the phone and the sound carries on", Toast.LENGTH_LONG).show();
    } catch (ActivityNotFoundException e) { problem = "The YouTube app isn't on this phone."; tick(); }
  }

  private void ask(String js) { problem = ""; if (Store.remote != null) { Store.remote.accept(js); } tick(); }

  /** Cheap enough to run every second: the status, the bar and the buttons. */
  private void tick() {
    if (title == null) return;
    boolean car = Store.remote != null, none = player.getVisibility() == View.GONE;
    String s = !problem.isEmpty() ? problem : none ? "In YouTube tap Share, then Copy link. Or share straight to Cockatoo."
        : car ? Store.car : "\u2713 Link received. Not playing yet: park, then open Cockatoo on the car screen.";
    put(state, s);
    boolean good = car && problem.isEmpty() && Store.playing;
    state.setTextColor(!problem.isEmpty() ? Color.rgb(0xB4, 0x23, 0x18) : good ? Color.rgb(0x0E, 0x70, 0x0E) : INK); state.setTypeface(good ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
    if (none) return;
    if (!dragging) { bar.setMax(Math.max(1, Store.length)); bar.setProgress(Store.length == 0 ? 0 : Math.min(Store.at, Store.length)); put(now, clock(Store.at)); }
    put(end, Store.length == 0 ? "" : clock(Store.length));
    bar.setEnabled(car && Store.length > 0);
    put(play, Store.playing ? "Pause" : "Play"); paint(play, car, car); paint(less, false, car); paint(more, false, car);
  }

  /** Only when it changes, or a screen reader would hear it every second. */
  private static void put(TextView v, String s) { if (!s.contentEquals(v.getText())) v.setText(s); }

  static String clock(int s) { return s >= 3600 ? String.format("%d:%02d:%02d", s / 3600, s / 60 % 60, s % 60) : String.format("%d:%02d", s / 60, s % 60); }

  private Button button(String label, String spoken) {
    Button b = new Button(this); b.setText(label); b.setContentDescription(spoken); b.setAllCaps(false); b.setTextSize(16); b.setStateListAnimator(null); b.setPadding(0, 0, 0, 0); return b;
  }
  private void paint(Button b, boolean main, boolean on) {
    String look = main + " " + on; if (look.equals(b.getTag())) return; b.setTag(look); // repainting every second would cut off the press
    b.setEnabled(on); b.setTextColor(main ? Color.WHITE : on ? INK : QUIET);
    GradientDrawable g = new GradientDrawable(); g.setCornerRadius(dp(6)); g.setColor(main ? BLUE : on ? Color.WHITE : Color.rgb(0xEB, 0xEB, 0xEB)); g.setStroke(dp(1), main ? BLUE : LINE);
    b.setBackground(new RippleDrawable(ColorStateList.valueOf(main ? Color.argb(60, 255, 255, 255) : Color.argb(24, 0, 0, 0)), g, null));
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
