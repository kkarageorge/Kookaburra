package io.github.kkarageorge.kookaburra;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.graphics.Typeface;
import android.os.Handler;
import android.os.Looper;
import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;
import android.speech.tts.Voice;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.RadioButton;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** "Briefing Voice" in the settings: every voice has its own Test button (31-Dec, KK); tap a name to pick it, then keep it. */
final class VoicePicker {
  private static final String SAMPLE = "Morning. There are two things on your plate today. The big one is paying the power bill, and after that you're free for coffee at nine.";
  private static final Map<String, TextToSpeech> apps = new HashMap<>(); // one per speech app, kept while the list is open so a test starts at once
  private static boolean open;
  private static int playing = -1, asked;
  private static BaseAdapter rows;
  static List<Voices.Choice> last = new ArrayList<>(); // for the emulator check

  static void show(Activity a) {
    if (open) return;
    open = true; playing = -1;
    BriefingService.quiet();
    TextToSpeech[] t = new TextToSpeech[1];
    t[0] = new TextToSpeech(a, st -> new Handler(Looper.getMainLooper()).post(() -> {
      List<TextToSpeech.EngineInfo> all = new ArrayList<>(t[0].getEngines());
      t[0].shutdown();
      List<Voices.Choice> found = new ArrayList<>();
      Voices.Choice auto = new Voices.Choice(); auto.label = "Automatic (best Australian)"; found.add(auto);
      gather(a, all, found);
    }));
  }

  /** Asks each speech app on the phone (Samsung's, Google's) for its voices, one after another. */
  private static void gather(Activity a, List<TextToSpeech.EngineInfo> left, List<Voices.Choice> found) {
    if (a.isDestroyed() || a.isFinishing()) { close(); return; }
    if (left.isEmpty()) { dialog(a, found); return; }
    TextToSpeech.EngineInfo e = left.remove(0);
    TextToSpeech[] t = new TextToSpeech[1];
    boolean[] moved = {false};
    Runnable next = () -> { if (!moved[0]) { moved[0] = true; gather(a, left, found); } };
    t[0] = new TextToSpeech(a, st -> new Handler(Looper.getMainLooper()).post(() -> {
      if (moved[0]) { t[0].shutdown(); return; }
      if (st == TextToSpeech.SUCCESS) {
        found.addAll(Voices.list(t[0], e.name, e.name.startsWith("com.samsung") ? "Samsung" : e.name.startsWith("com.google") ? "Google" : e.label));
        apps.put(e.name, t[0]); listen(a, t[0]);
      } else t[0].shutdown();
      next.run();
    }), e.name);
    new Handler(Looper.getMainLooper()).postDelayed(next, 15000); // one that never answers mustn't block the rest
  }

  private static void listen(Activity a, TextToSpeech t) {
    t.setOnUtteranceProgressListener(new UtteranceProgressListener() {
      @Override public void onStart(String id) { android.util.Log.i(BriefingService.TAG, "testing " + Voices.name(t)); }
      @Override public void onDone(String id) { over(id, false); }
      @Override public void onError(String id) { over(id, true); }
      private void over(String id, boolean failed) { a.runOnUiThread(() -> {
        if (!open || !id.equals("sample" + asked)) return;
        playing = -1; rows.notifyDataSetChanged();
        if (failed) android.widget.Toast.makeText(a, "That voice didn't play. If it's an online one, check your signal.", android.widget.Toast.LENGTH_LONG).show();
      }); }
    });
  }

  private static void dialog(Activity a, List<Voices.Choice> all) {
    last = all;
    android.util.Log.i(BriefingService.TAG, "voices found " + (all.size() - 1));
    int[] at = {0};
    for (int i = 1; i < all.size(); i++) if (all.get(i).voice.equals(Voices.chosen(a))) at[0] = i;
    float dp = a.getResources().getDisplayMetrics().density;
    rows = new BaseAdapter() {
      @Override public int getCount() { return all.size(); }
      @Override public Object getItem(int i) { return all.get(i); }
      @Override public long getItemId(int i) { return i; }
      @Override public View getView(int i, View old, ViewGroup p) {
        LinearLayout row = (LinearLayout) old;
        if (row == null) {
          row = new LinearLayout(a); row.setGravity(Gravity.CENTER_VERTICAL); row.setPadding((int) (12 * dp), 0, (int) (12 * dp), 0);
          Button b = new Button(a); b.setAllCaps(false); b.setTextSize(15); b.setPadding(0, 0, 0, 0);
          row.addView(b, new LinearLayout.LayoutParams((int) (76 * dp), (int) (48 * dp))); // on the left: KK is left-handed
          RadioButton r = new RadioButton(a); r.setTextSize(16); r.setMinHeight((int) (56 * dp)); r.setPadding((int) (6 * dp), 0, 0, 0);
          LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1); lp.leftMargin = (int) (8 * dp);
          row.addView(r, lp);
        }
        Button b = (Button) row.getChildAt(0); RadioButton r = (RadioButton) row.getChildAt(1);
        b.setText(playing == i ? "Stop" : "Test"); b.setTypeface(null, playing == i ? Typeface.BOLD : Typeface.NORMAL);
        b.setContentDescription((playing == i ? "Stop " : "Test ") + all.get(i).label);
        b.setOnClickListener(v -> test(a, i));
        r.setText(all.get(i).label); r.setChecked(at[0] == i);
        r.setOnClickListener(v -> { at[0] = i; notifyDataSetChanged(); });
        return row;
      }
    };
    ListView list = new ListView(a); list.setAdapter(rows); list.setDivider(null); list.setItemsCanFocus(true);
    if (at[0] > 2) list.setSelection(at[0] - 1);
    new AlertDialog.Builder(a).setTitle("Briefing Voice").setView(list)
        .setPositiveButton("Use This Voice", (x, w) -> use(a, all.get(at[0])))
        .setNegativeButton("Cancel", null)
        .setNeutralButton("More Voices", (x, w) -> {
          try { a.startActivity(new Intent("com.android.settings.TTS_SETTINGS")); } catch (Exception e) { a.startActivity(new Intent(android.provider.Settings.ACTION_SETTINGS)); }
        }).setOnDismissListener(x -> close()).show();
  }

  static void use(Activity a, Voices.Choice c) { Voices.save(a, c); BriefingService.voiceChanged(); }
  /** Test copies only: presses Test beside the last voice. */
  static void sampleTest(Activity a) { test(a, last.size() - 1); }

  private static void test(Activity a, int i) {
    boolean stop = playing == i;
    asked++; playing = -1;
    for (TextToSpeech t : apps.values()) t.stop();
    if (!stop) {
      Voices.Choice c = last.get(i);
      String app = c.voice != null ? c.engine : apps.containsKey(Voices.GOOGLE) ? Voices.GOOGLE : apps.isEmpty() ? null : apps.keySet().iterator().next();
      TextToSpeech t = app == null ? null : apps.get(app);
      boolean ok = t != null;
      if (ok) {
        t.setLanguage(new java.util.Locale("en", "AU"));
        if (c.voice == null) Voices.offline(t);
        else try { for (Voice v : t.getVoices()) if (v.getName().equals(c.voice)) t.setVoice(v); } catch (Exception ignored) { }
        ok = t.speak(SAMPLE, TextToSpeech.QUEUE_FLUSH, null, "sample" + asked) == TextToSpeech.SUCCESS;
      }
      if (ok) playing = i; else android.widget.Toast.makeText(a, "That voice didn't play. Try again.", android.widget.Toast.LENGTH_LONG).show();
    }
    rows.notifyDataSetChanged();
  }

  private static void close() {
    open = false; playing = -1; asked++;
    for (TextToSpeech t : apps.values()) try { t.stop(); t.shutdown(); } catch (Exception ignored) { }
    apps.clear();
  }
}
