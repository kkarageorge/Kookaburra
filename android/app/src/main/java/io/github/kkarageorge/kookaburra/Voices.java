package io.github.kkarageorge.kookaburra;

import android.content.Context;
import android.content.SharedPreferences;
import android.speech.tts.TextToSpeech;
import android.speech.tts.Voice;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Which of the phone's own voices reads the briefing (31-Dec: until then it took whatever the phone's default was).
 *  Nothing chosen = the best Australian voice that works offline, from Google's speech app if the phone has it. */
final class Voices {
  static final String GOOGLE = "com.google.android.tts";
  static class Choice { String engine, voice, label; }

  private static SharedPreferences p(Context c) { return c.getSharedPreferences("voice", 0); }
  static String chosen(Context c) { return p(c).getString("voice", null); }
  static void save(Context c, Choice v) { p(c).edit().putString("engine", v.engine).putString("voice", v.voice).apply(); }

  /** The speech app to use; null = the phone's default. */
  static String engine(Context c) {
    if (chosen(c) != null) return p(c).getString("engine", null);
    try { c.getPackageManager().getPackageInfo(GOOGLE, 0); return GOOGLE; } catch (Exception e) { return null; }
  }

  /** Sets the voice. False if this speech app can't speak English at all here. */
  static boolean apply(Context c, TextToSpeech tts) {
    if (tts.setLanguage(new Locale("en", "AU")) < 0) return false;
    try {
      String want = chosen(c);
      if (want != null) for (Voice v : tts.getVoices()) if (v.getName().equals(want) && installed(v)) { tts.setVoice(v); return true; }
    } catch (Exception ignored) { }
    offline(tts);
    return true;
  }

  /** Moves to the best Australian voice that needs no signal. False if there is none to move to. */
  static boolean offline(TextToSpeech tts) {
    try {
      Voice now = tts.getVoice(), best = null;
      for (Voice v : tts.getVoices()) {
        if (!installed(v) || v.isNetworkConnectionRequired() || !"AU".equals(country(v))) continue;
        if (best == null || v.getQuality() > best.getQuality()) best = v;
      }
      if (best == null) return false;
      if (now == null || now.isNetworkConnectionRequired() || best.getQuality() > now.getQuality()) tts.setVoice(best);
      return true;
    } catch (Exception e) { return false; }
  }

  static boolean online(TextToSpeech tts) { try { Voice v = tts.getVoice(); return v != null && v.isNetworkConnectionRequired(); } catch (Exception e) { return false; } }
  static String name(TextToSpeech tts) { try { return tts.getVoice().getName(); } catch (Exception e) { return "default"; } }

  /** The English voices one speech app has on this phone, Australian first. */
  static List<Choice> list(TextToSpeech tts, String engine, String engineName) {
    List<Voice> all = new ArrayList<>();
    try { for (Voice v : tts.getVoices()) if (installed(v)) all.add(v); } catch (Exception ignored) { }
    // a new phone can speak before it lists any voice as downloaded; always offer the one it is using
    try { tts.setLanguage(new Locale("en", "AU")); Voice now = tts.getVoice(); if (all.isEmpty() && now != null && english(now)) all.add(now); } catch (Exception ignored) { }
    all.sort((a, b) -> { int r = rank(a) - rank(b); if (r == 0) r = Boolean.compare(a.isNetworkConnectionRequired(), b.isNetworkConnectionRequired()); return r != 0 ? r : a.getName().compareTo(b.getName()); });
    List<Choice> out = new ArrayList<>(); String last = ""; int n = 0;
    for (Voice v : all) {
      String who = accent(v); n = who.equals(last) ? n + 1 : 1; last = who;
      Choice c = new Choice(); c.engine = engine; c.voice = v.getName();
      c.label = who + " " + n + " (" + engineName + (v.isNetworkConnectionRequired() ? ", online)" : ")"); out.add(c);
    }
    return out;
  }

  private static boolean installed(Voice v) {
    return english(v) && (v.getFeatures() == null || !v.getFeatures().contains(TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED));
  }
  // Samsung's voices use three-letter codes (eng, AUS); Google's use two (en, AU)
  private static boolean english(Voice v) { String l = v.getLocale().getLanguage(); return l.equals("en") || l.equals("eng"); }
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
