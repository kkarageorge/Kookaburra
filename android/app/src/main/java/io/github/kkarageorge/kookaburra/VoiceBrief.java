package io.github.kkarageorge.kookaburra;

import android.content.Context;
import java.time.LocalDate;
import java.time.format.TextStyle;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import org.json.JSONArray;
import org.json.JSONObject;

/** The voice briefing (2-Jan-2027, KK): the message typed into a new Claude chat before voice mode starts, so Claude
 *  can ring him with the rundown on the drive to work, one topic at a time, and wait for "yep, next". It holds the same
 *  points as the morning message (Briefing, so the same privacy rules), the "more" layer for each one so a drill-down needs no
 *  looking up, and what he has said before about the briefing (kb-speech/prefs), which Claude adds to as it learns. */
final class VoiceBrief {
  private VoiceBrief() {}

  static String load(Context c) throws Exception {
    Briefing b = Briefing.load(c);
    JSONObject speech = Api.doc(c, "kb-speech", "today");
    JSONObject prefs = Api.doc(c, "kb-speech", "prefs");
    return build(b, speech, prefs, LocalDate.now(Briefing.PERTH));
  }

  /** The week ahead on its own (Sunday night and the first workday), told the same way. */
  static String loadWeek(Context c) throws Exception {
    return buildWeek(Api.doc(c, "kb-briefing", "today"), Api.doc(c, "kb-speech", "today"), Api.doc(c, "kb-speech", "prefs"), LocalDate.now(Briefing.PERTH));
  }

  static String buildWeek(JSONObject d, JSONObject speech, JSONObject prefs, LocalDate today) {
    Briefing b = new Briefing();
    if (speech != null && today.toString().equals(speech.optString("date"))) {
      JSONArray sp = speech.optJSONArray("points");
      for (int i = 0; sp != null && i < sp.length(); i++) {
        JSONObject x = sp.optJSONObject(i);
        if (CarDay.isWeek(x) && !x.optString("say").trim().isEmpty()) b.points.add(new Briefing.Point(x.optString("id"), "The week in short", stop(Briefing.clean(x.optString("say")))));
      }
    }
    boolean off = d != null && "dayoff".equals(d.optString("dayType"));
    JSONArray wk = d == null ? null : d.optJSONArray("week"); Map<String, StringBuilder> days = new java.util.LinkedHashMap<>();
    for (int i = 0; wk != null && i < wk.length(); i++) {
      JSONObject x = wk.optJSONObject(i); if (x == null || x.optString("title").isEmpty()) continue;
      if (off && ("lor".equals(x.optString("cal")) || "petrelis".equals(x.optString("cal")))) continue;
      String day = Briefing.clean(x.optString("day")), at = Briefing.clean(x.optString("time")), where = Briefing.clean(x.optString("where"));
      StringBuilder s = days.computeIfAbsent(day, k -> new StringBuilder());
      s.append(s.length() == 0 ? "" : "; ").append(Briefing.clean(x.optString("title"))).append(at.isEmpty() ? "" : " at " + at).append(where.isEmpty() ? "" : " (" + where + ")");
    }
    for (Map.Entry<String, StringBuilder> e : days.entrySet()) b.points.add(new Briefing.Point("day", e.getKey(), stop(e.getValue().toString())));
    return build(b, speech, prefs, today, true);
  }

  private static String stop(String s) { return s.matches(".*[.?!]") ? s : s + "."; }

  static String build(Briefing b, JSONObject speech, JSONObject prefs, LocalDate today) { return build(b, speech, prefs, today, false); }

  private static String build(Briefing b, JSONObject speech, JSONObject prefs, LocalDate today, boolean week) {
    Map<String, String> more = new HashMap<>();
    JSONArray sp = speech == null ? null : speech.optJSONArray("points");
    for (int i = 0; sp != null && i < sp.length(); i++) {
      JSONObject x = sp.optJSONObject(i);
      if (x != null && !x.optString("more").trim().isEmpty()) more.put(x.optString("id"), stop(Briefing.clean(x.optString("more"))));
    }
    String day = today.getDayOfWeek().getDisplayName(TextStyle.FULL, Locale.ENGLISH);
    StringBuilder s = new StringBuilder();
    s.append(week ? "This is the week ahead from my Kookaburra briefing. Only the week ahead, not today's to-dos. Today is " : "This is my Kookaburra briefing for ").append(day).append(' ').append(today.getDayOfMonth()).append(' ')
        .append(today.getMonth().getDisplayName(TextStyle.FULL, Locale.ENGLISH)).append(". I'll hear it in voice mode while I drive to work, ")
        .append("so talk like a colleague giving me a quick call with the rundown, not like a list.\n\n")
        .append("How it works:\n")
        .append("- Go one topic at a time, in the order below. A few natural sentences each, then stop and wait for me.\n")
        .append("- \"Yep\", \"next\", \"OK\", \"skip\" or \"got it\" means go straight to the next topic, with no recap. If I talk over you, stop and do what I said.\n")
        .append("- If I ask for more, or ask a question, answer from the \"More if asked\" notes first, so it's quick. Only look things up if the notes don't cover it. Then wait for my next.\n")
        .append("- \"Back\" or \"again\" means the previous topic or the same one again. \"That's enough\", \"stop\" or \"done\" means wrap up in one line.\n")
        .append("- I may pause you: voice mode closes and opens again later in this same chat. Whatever I say first after that, even just \"hi\", carry on from where we stopped: ")
        .append("if you were cut off in the middle of a topic, finish that one briefly, otherwise go to the next. Don't start over, and don't ask where we were.\n")
        .append("- I'm driving: nothing for me to read or look at, no long lists, at most two numbers in a go, and no links.\n")
        .append("- Others may be in the car: never say household money figures, account balances, Petrelis financials, or anything about health or relationships.\n");
    JSONArray notes = prefs == null ? null : prefs.optJSONArray("notes");
    StringBuilder told = new StringBuilder();
    for (int i = 0; notes != null && i < notes.length(); i++) {
      JSONObject n = notes.optJSONObject(i); if (n == null) continue;
      String t = Briefing.clean(n.optString("text")); if (t.isEmpty()) continue;
      told.append("- ").append(stop(t)).append('\n');
    }
    if (told.length() > 0) s.append("\nWhat I've told you before about this briefing (it's ").append(day).append(" today, so use the ones for today):\n").append(told);
    s.append("\nLearning: if I say what I want more or less of, say \"noted\" and keep going. At the end, save each one as a short line, with the weekday if it's about a day, ")
        .append("using the Supabase connector on project kigbyxxmhxxfdqqacrfc:\n")
        .append("update platypus_docs set data = jsonb_set(coalesce(data,'{}'::jsonb), '{notes}', coalesce(data->'notes','[]'::jsonb) || jsonb_build_array(jsonb_build_object('at', now()::text, 'text', '<what I want>'))), version = version + 1, updated_at = now() where collection = 'kb-speech' and id = 'prefs';\n")
        .append("If you can't save it, tell me, and I'll say it to Kookaburra later.\n");
    s.append("\nTopics:\n");
    int n = 0;
    for (Briefing.Point p : b.points) {
      if ("end".equals(p.id)) continue;
      s.append(++n).append(". ").append(p.title).append(": ").append(p.text).append('\n');
      String m = more.get(p.id);
      if (m != null) s.append("   More if asked: ").append(m).append('\n');
    }
    if (n == 0) s.append("(Nothing in " + (week ? "the week ahead" : "today's briefing") + " yet. Tell me that, and ask if there's anything I want to talk through.)\n");
    if (b.stale) s.append("\nThis briefing is from ").append(b.dayTitle).append(", not today. Say so first.\n");
    s.append("\nReply to this message with just the word: Ready. Then I'll switch on voice mode and say morning, and you start with topic 1.");
    return s.toString();
  }
}
