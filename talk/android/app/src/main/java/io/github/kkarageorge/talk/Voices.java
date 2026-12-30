package io.github.kkarageorge.talk;

import android.content.Context;
import android.speech.tts.TextToSpeech;
import android.speech.tts.Voice;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Which voice Claude speaks with. The phone's own voices are used, so nothing extra is paid and the first word comes fast. */
final class Voices {
  static class Choice { String engine, voice, label; }

  static String engine(Context c) { return c.getSharedPreferences("voice", 0).getString("engine", null); }
  static String chosen(Context c) { return c.getSharedPreferences("voice", 0).getString("voice", null); }
  static String label(Context c) { return c.getSharedPreferences("voice", 0).getString("label", null); }
  static void save(Context c, Choice v) { c.getSharedPreferences("voice", 0).edit().putString("engine", v.engine).putString("voice", v.voice).putString("label", v.label).apply(); }

  /** Sets the chosen voice, or the most natural Australian one that works offline. */
  static void apply(Context c, TextToSpeech tts) {
    tts.setLanguage(new Locale("en", "AU"));
    try {
      String want = chosen(c); Voice best = null;
      for (Voice v : tts.getVoices()) {
        if (!installed(v)) continue;
        if (v.getName().equals(want)) { tts.setVoice(v); return; }
        if (v.isNetworkConnectionRequired()) continue;
        if ("AU".equals(country(v)) && (best == null || v.getQuality() > best.getQuality())) best = v;
      }
      if (best != null && (tts.getVoice() == null || best.getQuality() > tts.getVoice().getQuality())) tts.setVoice(best);
    } catch (Exception ignored) { }
  }

  /** The English voices one speech app has on this phone, Australian first. */
  static List<Choice> list(TextToSpeech tts, String engine, String engineName) {
    List<Voice> all = new ArrayList<>();
    int seen = 0;
    try { for (Voice v : tts.getVoices()) { seen++; if (installed(v)) all.add(v); } } catch (Exception e) { android.util.Log.w(TalkService.TAG, "no voices from " + engine + ": " + e); }
    android.util.Log.i(TalkService.TAG, "engine " + engine + ": " + seen + " in all, " + all.size() + " English and installed");
    // a new phone can speak before it lists any voice as downloaded; always offer the one it is using
    try { tts.setLanguage(new Locale("en", "AU")); Voice now = tts.getVoice(); if (all.isEmpty() && now != null && isEnglish(now)) all.add(now); } catch (Exception ignored) { }
    all.sort((a, b) -> { int r = rank(a) - rank(b); if (r == 0) r = Boolean.compare(a.isNetworkConnectionRequired(), b.isNetworkConnectionRequired()); return r != 0 ? r : a.getName().compareTo(b.getName()); });
    List<Choice> out = new ArrayList<>(); String last = ""; int n = 0;
    for (Voice v : all) {
      String who = accent(v); n = who.equals(last) ? n + 1 : 1; last = who;
      Choice c = new Choice(); c.engine = engine; c.voice = v.getName(); c.label = who + " " + n + " (" + engineName + (v.isNetworkConnectionRequired() ? ", online)" : ")"); out.add(c);
    }
    return out;
  }

  private static boolean installed(Voice v) {
    return isEnglish(v) && (v.getFeatures() == null || !v.getFeatures().contains(TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED));
  }
  // Samsung's voices use three-letter codes (eng, AUS); Google's use two (en, AU)
  private static boolean isEnglish(Voice v) { String l = v.getLocale().getLanguage(); return l.equals("en") || l.equals("eng"); }
  private static String country(Voice v) {
    String c = v.getLocale().getCountry();
    switch (c) { case "AUS": return "AU"; case "GBR": return "GB"; case "USA": return "US"; case "IND": return "IN"; default: return c; }
  }
  private static int rank(Voice v) { switch (country(v)) { case "AU": return 0; case "GB": return 1; case "US": return 2; default: return 3; } }
  private static String accent(Voice v) {
    switch (country(v)) {
      case "AU": return "Australian"; case "GB": return "British"; case "US": return "American"; case "IN": return "Indian";
      default: String n = new Locale("", country(v)).getDisplayCountry(Locale.ENGLISH); return n.isEmpty() ? "English" : n;
    }
  }
}
