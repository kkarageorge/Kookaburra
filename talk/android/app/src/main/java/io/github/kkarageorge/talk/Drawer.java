package io.github.kkarageorge.talk;

import android.app.Activity;
import android.graphics.Color;
import android.graphics.Path;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.LayerDrawable;
import android.graphics.drawable.RippleDrawable;
import android.content.res.ColorStateList;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.window.OnBackInvokedCallback;
import android.window.OnBackInvokedDispatcher;

/** The menu all KK's apps share: it slides in from the left, the X sits where the menu button was, and Check for updates
 *  (version at the right, or how the check went) is at the bottom. No Sign out: this app has no account.
 *  2-Jan KK (G33): a simple list with one line icon per row; sizes match #pm-drawer in Platypus's index.html. */
final class Drawer {
  static final int MENU = 0, CLOSE = 1, CHECK = 2, PLAY = 3, CAR = 4;
  private final Activity a;
  private final View veil;
  private final LinearLayout panel, items;
  private final TextView status, problem;
  private final View update;
  private final Runnable late = () -> tell("Couldn't check. Try again.", false);
  private final int wide;
  private final OnBackInvokedCallback back = this::close;
  private boolean open;

  Drawer(Activity a, FrameLayout root) {
    this.a = a;
    veil = new View(a); veil.setBackgroundColor(Color.argb(89, 0, 0, 0)); veil.setVisibility(View.GONE); veil.setOnClickListener(v -> close());
    veil.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
    root.addView(veil, new FrameLayout.LayoutParams(-1, -1));
    panel = new LinearLayout(a); panel.setOrientation(LinearLayout.VERTICAL); panel.setBackgroundColor(Color.WHITE); panel.setElevation(dp(8));
    panel.setClickable(true); panel.setVisibility(View.GONE); panel.setAccessibilityPaneTitle("Menu");
    wide = Math.min(dp(300), Math.round(a.getResources().getDisplayMetrics().widthPixels * .82f));
    panel.addView(header(a, CLOSE, v -> close()), new LinearLayout.LayoutParams(-1, dp(56)));
    panel.addView(line(a), new LinearLayout.LayoutParams(-1, 1));
    items = new LinearLayout(a); items.setOrientation(LinearLayout.VERTICAL); items.setPadding(0, dp(4), 0, 0);
    panel.addView(items, new LinearLayout.LayoutParams(-1, 0, 1));
    panel.addView(line(a), new LinearLayout.LayoutParams(-1, 1));
    TextView label = row("Check for updates", CHECK, false); label.setBackground(null);
    status = small(); status.setPadding(0, 0, dp(16), 0);
    problem = small(); problem.setPadding(dp(54), 0, dp(16), dp(10)); problem.setText("Couldn't check. Try again."); problem.setVisibility(View.GONE);
    LinearLayout top = new LinearLayout(a); top.setGravity(Gravity.CENTER_VERTICAL); top.addView(label, new LinearLayout.LayoutParams(0, -2, 1)); top.addView(status);
    LinearLayout box = new LinearLayout(a); box.setOrientation(LinearLayout.VERTICAL); box.addView(top); box.addView(problem);
    box.setBackground(new RippleDrawable(ColorStateList.valueOf(Color.argb(24, 0, 0, 0)), new ColorDrawable(Color.WHITE), null));
    box.setOnClickListener(v -> look()); update = box;
    panel.addView(box, new LinearLayout.LayoutParams(-1, -2));
    panel.setPadding(0, 0, 0, dp(2));
    root.addView(panel, new FrameLayout.LayoutParams(wide, -1, Gravity.LEFT));
  }

  /** The white bar: menu button (or X), logo, name. The same on the page and in the menu, so nothing jumps. */
  static LinearLayout header(Activity a, int icon, View.OnClickListener tap) {
    float d = a.getResources().getDisplayMetrics().density;
    LinearLayout bar = new LinearLayout(a); bar.setGravity(Gravity.CENTER_VERTICAL); bar.setPadding(Math.round(4 * d), 0, Math.round(16 * d), 0);
    ImageView b = new ImageView(a); b.setImageDrawable(new Lines(icon, d)); b.setScaleType(ImageView.ScaleType.CENTER);
    b.setContentDescription(icon == MENU ? "Menu" : "Close menu"); b.setOnClickListener(tap);
    b.setBackground(new RippleDrawable(ColorStateList.valueOf(Color.argb(24, 0, 0, 0)), null, new ColorDrawable(Color.WHITE)));
    LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(Math.round(44 * d), Math.round(44 * d)); bp.rightMargin = Math.round(10 * d); bar.addView(b, bp);
    ImageView logo = new ImageView(a); logo.setImageResource(R.mipmap.cockatoo_tile); logo.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
    LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(Math.round(28 * d), Math.round(28 * d)); lp.rightMargin = Math.round(8 * d); bar.addView(logo, lp);
    TextView name = new TextView(a); name.setText(R.string.app); name.setTextSize(19); name.setTextColor(MainActivity.BRAND); name.setTypeface(Typeface.DEFAULT_BOLD); bar.addView(name);
    return bar;
  }

  static View line(Activity a) { View v = new View(a); v.setBackgroundColor(MainActivity.LINE); return v; }

  void item(String label, int icon, boolean current, Runnable go) {
    TextView v = row(label, icon, current); v.setOnClickListener(x -> { close(); if (go != null) go.run(); }); items.addView(v);
  }

  private TextView small() {
    TextView v = new TextView(a); v.setTextSize(13); v.setTextColor(Color.rgb(0x61, 0x61, 0x61)); v.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE); return v;
  }

  private TextView row(String label, int icon, boolean current) {
    TextView v = new TextView(a); v.setText(label); v.setTextSize(17); v.setTextColor(MainActivity.INK); v.setGravity(Gravity.CENTER_VERTICAL);
    v.setMinHeight(dp(46)); v.setPadding(dp(18), 0, dp(16), 0);
    v.setCompoundDrawablesRelativeWithIntrinsicBounds(new Lines(icon, a.getResources().getDisplayMetrics().density), null, null, null); v.setCompoundDrawablePadding(dp(14)); v.setLayoutParams(new LinearLayout.LayoutParams(-1, -2));
    android.graphics.drawable.Drawable fill = new ColorDrawable(Color.WHITE);
    if (current) {
      v.setTypeface(Typeface.DEFAULT_BOLD); v.setSelected(true);
      LayerDrawable l = new LayerDrawable(new android.graphics.drawable.Drawable[]{new ColorDrawable(Color.rgb(0xF5, 0xF5, 0xF5)), new ColorDrawable(Color.rgb(0x0F, 0x6C, 0xBD))});
      l.setLayerGravity(1, Gravity.LEFT | Gravity.FILL_VERTICAL); l.setLayerWidth(1, dp(4)); fill = l;
    }
    v.setBackground(new RippleDrawable(ColorStateList.valueOf(Color.argb(24, 0, 0, 0)), fill, null));
    return v;
  }

  void open() {
    if (open) return;
    open = true; if (update.isEnabled()) { status.setText(version()); problem.setVisibility(View.GONE); }
    veil.setVisibility(View.VISIBLE); panel.setVisibility(View.VISIBLE); panel.setTranslationX(-wide);
    panel.animate().translationX(0).setDuration(200).withEndAction(null);
    a.getOnBackInvokedDispatcher().registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT, back);
  }

  void close() {
    if (!open) return;
    open = false; veil.setVisibility(View.GONE);
    panel.animate().translationX(-wide).setDuration(200).withEndAction(() -> panel.setVisibility(View.GONE));
    a.getOnBackInvokedDispatcher().unregisterOnBackInvokedCallback(back);
  }

  void look() {
    update.setEnabled(false); problem.setVisibility(View.GONE); status.setText("Checking…"); status.postDelayed(late, 20000);
    Updater.check(a, found -> {
      if (update.isEnabled()) return; // answered after we gave up
      if (found == null) tell("Couldn't check. Try again.", false);
      else if (found) tell("Update found", true);
      else tell("Up to date", false);
    });
  }

  private void tell(String s, boolean shut) {
    boolean failed = s.startsWith("Couldn't"); // too long for the right-hand side, so it gets a line of its own
    status.removeCallbacks(late); update.setEnabled(true); status.setText(failed ? version() : s); problem.setVisibility(failed ? View.VISIBLE : View.GONE);
    android.util.Log.i(Store.TAG, "update check: " + s);
    if (shut) close();
  }

  private String version() {
    try { return "v" + a.getPackageManager().getPackageInfo(a.getPackageName(), 0).getLongVersionCode(); } catch (Exception e) { return ""; }
  }

  private int dp(int n) { return Math.round(n * a.getResources().getDisplayMetrics().density); }

  /** The line icons, drawn the same as in the other apps (24-unit pictures). */
  private static final class Lines extends android.graphics.drawable.Drawable {
    private final android.graphics.Paint p = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path(); private final int size;
    Lines(int icon, float d) {
      size = Math.round((icon >= CHECK ? 22 : 26) * d); float s = size / 24f;
      p.setStyle(android.graphics.Paint.Style.STROKE); p.setStrokeWidth((icon >= CHECK ? 1.8f : 2.4f) * s); p.setStrokeJoin(android.graphics.Paint.Join.ROUND); p.setStrokeCap(android.graphics.Paint.Cap.ROUND); p.setColor(MainActivity.INK);
      if (icon == CHECK) {
        path.addArc(4 * s, 4 * s, 20 * s, 20 * s, 0, 315); path.lineTo(20 * s, 9 * s);
        path.moveTo(20 * s, 4 * s); path.lineTo(20 * s, 9 * s); path.lineTo(15 * s, 9 * s);
        return;
      }
      if (icon == PLAY) {
        path.addRoundRect(3 * s, 5 * s, 21 * s, 19 * s, 3 * s, 3 * s, Path.Direction.CW);
        path.moveTo(10.5f * s, 9.2f * s); path.lineTo(10.5f * s, 14.8f * s); path.lineTo(15 * s, 12 * s); path.close();
        return;
      }
      if (icon == CAR) {
        path.moveTo(5 * s, 11 * s); path.lineTo(6.6f * s, 6 * s); path.lineTo(17.4f * s, 6 * s); path.lineTo(19 * s, 11 * s);
        path.addRoundRect(3 * s, 11 * s, 21 * s, 17 * s, s, s, Path.Direction.CW);
        for (float x : new float[]{6, 18}) { path.moveTo(x * s, 17 * s); path.lineTo(x * s, 19 * s); }
        for (float x : new float[]{7, 17}) { path.moveTo(x * s, 14 * s); path.lineTo((x + .1f) * s, 14 * s); }
        return;
      }
      float[][] l = icon == MENU ? new float[][]{{4, 6, 20, 6}, {4, 12, 20, 12}, {4, 18, 20, 18}} : new float[][]{{6, 6, 18, 18}, {18, 6, 6, 18}};
      for (float[] q : l) { path.moveTo(q[0] * s, q[1] * s); path.lineTo(q[2] * s, q[3] * s); }
    }
    @Override public void draw(android.graphics.Canvas c) { c.save(); c.translate(getBounds().left, getBounds().top); c.drawPath(path, p); c.restore(); }
    @Override public int getIntrinsicWidth() { return size; }
    @Override public int getIntrinsicHeight() { return size; }
    @Override public void setAlpha(int n) { p.setAlpha(n); }
    @Override public void setColorFilter(android.graphics.ColorFilter f) { p.setColorFilter(f); }
    @Override public int getOpacity() { return android.graphics.PixelFormat.TRANSLUCENT; }
  }
}
