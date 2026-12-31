package io.github.kkarageorge.kookaburra;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.os.Handler;
import android.os.Looper;
import android.speech.tts.TextToSpeech;
import android.speech.tts.Voice;
import java.util.ArrayList;
import java.util.List;

/** "Briefing Voice" in the menu: tap a voice to hear it, then keep it. */
final class VoicePicker {
  private static TextToSpeech sampler;
  private static boolean open;
  static List<Voices.Choice> last = new ArrayList<>(); // for the emulator check

  static void show(Activity a) {
    if (open) return;
    open = true;
    BriefingService.quiet();
    hush();
    sampler = new TextToSpeech(a, st -> a.runOnUiThread(() -> {
      if (a.isDestroyed() || sampler == null) { hush(); open = false; return; }
      List<Voices.Choice> found = new ArrayList<>();
      Voices.Choice auto = new Voices.Choice(); auto.label = "Automatic (best Australian)"; found.add(auto);
      gather(a, new ArrayList<>(sampler.getEngines()), found);
    }));
  }

  /** Asks each speech app on the phone (Samsung's, Google's) for its voices, one after another. */
  private static void gather(Activity a, List<TextToSpeech.EngineInfo> left, List<Voices.Choice> found) {
    hush();
    if (a.isDestroyed() || a.isFinishing()) { open = false; return; }
    if (left.isEmpty()) { dialog(a, found); return; }
    TextToSpeech.EngineInfo e = left.remove(0);
    TextToSpeech[] t = new TextToSpeech[1];
    boolean[] moved = {false};
    Runnable next = () -> { if (!moved[0]) { moved[0] = true; gather(a, left, found); } };
    t[0] = sampler = new TextToSpeech(a, st -> a.runOnUiThread(() -> {
      if (moved[0]) return;
      if (st == TextToSpeech.SUCCESS) found.addAll(Voices.list(t[0], e.name, e.name.startsWith("com.samsung") ? "Samsung" : e.name.startsWith("com.google") ? "Google" : e.label));
      next.run();
    }), e.name);
    new Handler(Looper.getMainLooper()).postDelayed(next, 15000); // one that never answers mustn't block the rest
  }

  private static void dialog(Activity a, List<Voices.Choice> all) {
    last = all;
    android.util.Log.i(BriefingService.TAG, "voices found " + (all.size() - 1));
    String[] names = new String[all.size()]; int[] at = {0};
    for (int i = 0; i < names.length; i++) {
      names[i] = all.get(i).label;
      if (i > 0 && all.get(i).voice.equals(Voices.chosen(a))) at[0] = i;
    }
    new AlertDialog.Builder(a).setTitle("Briefing Voice")
        .setSingleChoiceItems(names, at[0], (x, i) -> { at[0] = i; sample(a, all.get(i)); })
        .setPositiveButton("Use This Voice", (x, w) -> use(a, all.get(at[0])))
        .setNegativeButton("Cancel", null)
        .setNeutralButton("More Voices", (x, w) -> {
          try { a.startActivity(new Intent("com.android.settings.TTS_SETTINGS")); } catch (Exception e) { a.startActivity(new Intent(android.provider.Settings.ACTION_SETTINGS)); }
        }).setOnDismissListener(x -> { hush(); open = false; }).show();
  }

  static void use(Activity a, Voices.Choice c) { Voices.save(a, c); BriefingService.voiceChanged(); }

  private static void sample(Activity a, Voices.Choice c) {
    hush();
    TextToSpeech[] t = new TextToSpeech[1];
    String engine = c.voice != null ? c.engine : phoneHasGoogle(a) ? Voices.GOOGLE : null;
    t[0] = sampler = new TextToSpeech(a, st -> a.runOnUiThread(() -> {
      if (st != TextToSpeech.SUCCESS || t[0] != sampler) return;
      t[0].setLanguage(new java.util.Locale("en", "AU"));
      if (c.voice == null) Voices.offline(t[0]);
      else try { for (Voice v : t[0].getVoices()) if (v.getName().equals(c.voice)) t[0].setVoice(v); } catch (Exception ignored) { }
      t[0].speak("Here is your briefing. You have two things on today, and the first one is coffee at nine.", TextToSpeech.QUEUE_FLUSH, null, "sample");
    }), engine);
  }

  private static boolean phoneHasGoogle(Activity a) { try { a.getPackageManager().getPackageInfo(Voices.GOOGLE, 0); return true; } catch (Exception e) { return false; } }
  private static void hush() { if (sampler != null) { try { sampler.stop(); sampler.shutdown(); } catch (Exception ignored) { } sampler = null; } }
}
