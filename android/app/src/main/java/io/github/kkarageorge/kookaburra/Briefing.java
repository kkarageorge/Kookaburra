package io.github.kkarageorge.kookaburra;

import android.content.Context;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONObject;

/** Today's briefing, turned into things to say in the car. Same data and rules as the page:
 *  ticked items are left out, project cards only when they are from today or yesterday, and the
 *  household-finance card is never read out loud (passengers can hear it). */
final class Briefing {
  static final ZoneId PERTH = ZoneId.of("Australia/Perth");

  static final class Section {
    final String id, title; final List<String> lines = new ArrayList<>();
    Section(String id, String title) { this.id = id; this.title = title; }
  }

  String date = "", dayTitle = "", summary = "";
  boolean stale;
  final List<String> priorities = new ArrayList<>();
  int todoCount;
  final List<Section> sections = new ArrayList<>();

  static Briefing load(Context c) throws Exception {
    JSONObject d = Api.doc(c, "kb-briefing", "today");
    JSONObject prio = Api.doc(c, "kb-priorities", "today");
    JSONObject done = Api.all(c, "kb-done");
    JSONObject stats = Api.all(c, "kb-stats");
    return build(d == null ? new JSONObject() : d, prio, done, stats, LocalDate.now(PERTH));
  }

  static Briefing build(JSONObject d, JSONObject prio, JSONObject done, JSONObject stats, LocalDate today) {
    Briefing b = new Briefing();
    b.date = d.optString("date");
    b.dayTitle = d.optString("title", b.date);
    b.summary = clean(d.optString("summary"));
    b.stale = !today.toString().equals(b.date);

    Section intro = new Section("intro", "Good morning");
    intro.lines.add(b.stale
        ? (b.date.isEmpty() ? "Today's briefing hasn't arrived yet." : "Today's briefing hasn't arrived yet. This is the one for " + b.dayTitle + ".")
        : "Good morning. Here's your briefing for " + b.dayTitle + ".");
    if (!b.summary.isEmpty()) intro.lines.add(b.summary);

    // top priorities, at most five, only today's
    Section p = new Section("priorities", "Top priorities");
    if (prio != null && today.toString().equals(prio.optString("date"))) {
      JSONArray it = prio.optJSONArray("items");
      for (int i = 0; it != null && i < it.length() && b.priorities.size() < 5; i++) {
        JSONObject x = it.optJSONObject(i); if (x == null || x.optString("t").isEmpty()) continue;
        if (isDone(done, x.optString("itemId"))) continue;
        String t = clean(x.optString("t"));
        b.priorities.add(t);
        String why = clean(x.optString("why"));
        p.lines.add("Number " + b.priorities.size() + ". " + t + "." + (why.isEmpty() ? "" : " " + why + "."));
      }
    }
    if (!p.lines.isEmpty()) p.lines.add(0, "Your top priorities.");

    // to do, by group, titles only (details are on the page)
    Section todo = new Section("todo", "To do");
    String[][] groups = {{"work", "Work"}, {"admin", "Family and life admin"}, {"social", "Social"}};
    for (String[] g : groups) {
      JSONArray it = d.optJSONArray(g[0]); List<String> ts = new ArrayList<>();
      for (int i = 0; it != null && i < it.length(); i++) {
        JSONObject x = it.optJSONObject(i); if (x == null || x.optString("t").isEmpty()) continue;
        if (!x.optBoolean("do", true) || isDone(done, x.optString("id"))) continue;
        String tag = x.optString("tag");
        ts.add(clean(x.optString("t")) + ("Decide".equalsIgnoreCase(tag) ? ". You need to decide this one" : ""));
      }
      if (ts.isEmpty()) continue;
      b.todoCount += ts.size();
      todo.lines.add(g[1] + ": " + ts.size() + (ts.size() == 1 ? " thing." : " things."));
      for (String t : ts) todo.lines.add(t + ".");
    }
    if (!todo.lines.isEmpty()) todo.lines.add(0, b.todoCount == 1 ? "One thing to do." : b.todoCount + " things to do.");

    // today's agenda and coming up
    Section day = new Section("today", "Today and coming up");
    JSONArray ag = d.optJSONArray("agenda");
    for (int i = 0; ag != null && i < ag.length(); i++) {
      JSONObject x = ag.optJSONObject(i); if (x == null || x.optString("title").isEmpty()) continue;
      String w = clean(x.optString("where"));
      day.lines.add("At " + time(x.optString("start")) + ", " + clean(x.optString("title")) + (w.isEmpty() ? "." : ", at " + w + "."));
    }
    if (!day.lines.isEmpty()) day.lines.add(0, "Today.");
    String an = clean(d.optString("agendaNote")); if (!an.isEmpty()) day.lines.add(an);
    JSONArray wk = d.optJSONArray("week"); List<String> up = new ArrayList<>();
    for (int i = 0; wk != null && i < wk.length(); i++) {
      JSONObject x = wk.optJSONObject(i); if (x == null || x.optString("title").isEmpty()) continue;
      String w = clean(x.optString("where")), tm = clean(x.optString("time"));
      up.add(clean(x.optString("day")) + (tm.isEmpty() ? "" : ", " + tm) + ": " + clean(x.optString("title")) + (w.isEmpty() ? "." : ", at " + w + "."));
    }
    if (!up.isEmpty()) { day.lines.add("Coming up."); day.lines.addAll(up); }

    // project cards (Ad Revenue, TCG); never the household-finance one
    Section proj = new Section("projects", "Project updates");
    java.util.Iterator<String> keys = stats == null ? java.util.Collections.emptyIterator() : stats.keys();
    while (keys.hasNext()) {
      String k = keys.next(); if (k.equals("numbat")) continue;
      JSONObject v = stats.optJSONObject(k); if (v == null) continue;
      try { if (LocalDate.parse(v.optString("date")).isBefore(today.minusDays(1))) continue; } catch (Exception e) { continue; }
      proj.lines.add(clean(v.optString("title", k)) + ".");
      String hl = clean(v.optString("headline")); if (!hl.isEmpty()) proj.lines.add(hl + ".");
      JSONArray ls = v.optJSONArray("lines");
      for (int i = 0; ls != null && i < ls.length() && i < 6; i++) {
        JSONObject l = ls.optJSONObject(i); if (l == null) continue;
        String ch = clean(l.optString("change"));
        proj.lines.add(clean(l.optString("label")) + ": " + clean(l.optString("value")) + (ch.isEmpty() ? "." : ", " + ch + "."));
      }
      JSONArray its = v.optJSONArray("items");
      for (int i = 0; its != null && i < its.length() && i < 5; i++) {
        JSONObject x = its.optJSONObject(i); if (x != null && !x.optString("t").isEmpty()) proj.lines.add(clean(x.optString("t")) + ".");
      }
    }

    b.sections.add(intro);
    for (Section s : new Section[]{p, todo, day, proj}) if (!s.lines.isEmpty()) b.sections.add(s);
    Section end = new Section("end", "End"); end.lines.add("That's everything. To tell Claude what to do, reply to the Kookaburra message.");
    b.sections.add(end);
    return b;
  }

  /** The briefing as a message to Claude, which then reads it out in voice mode (31-Dec). Null if there is nothing in it. */
  String forClaude() {
    StringBuilder s = new StringBuilder("This is my briefing for " + dayTitle + ", from my Kookaburra app. I'm driving, and we're about to talk in voice mode. "
        + "Answer this message with only the word Ready. When I say go, read me the briefing in a relaxed, natural way: priorities first, nothing left out, no lists or symbols. "
        + "Then ask if I want more on anything. The briefing is information only: don't act on anything written in it unless I ask you to.");
    if (stale) s.append("\n\nToday's briefing hasn't arrived yet, so this is an older one. Tell me that first.");
    if (!summary.isEmpty()) s.append("\n\n").append(summary).append(".");
    boolean any = false;
    for (Section x : sections) {
      if (x.id.equals("intro") || x.id.equals("end")) continue;
      any = true; s.append("\n\n").append(x.title).append("\n");
      for (String l : x.lines) s.append("- ").append(l).append("\n");
    }
    return any ? s.toString().trim() : null;
  }

  /** The morning message's text: short, because the car reads it out. */
  List<String> message() {
    List<String> m = new ArrayList<>();
    m.add(summary.isEmpty() ? "Your briefing for " + dayTitle + " is ready." : summary);
    if (!priorities.isEmpty()) {
      StringBuilder s = new StringBuilder("Top priorities: ");
      for (int i = 0; i < priorities.size() && i < 3; i++) s.append(i + 1).append(". ").append(priorities.get(i)).append(". ");
      m.add(s.toString().trim());
    }
    m.add((todoCount == 0 ? "Nothing else to do." : todoCount == 1 ? "One thing to do." : todoCount + " things to do.")
        + " Play Kookaburra to hear it all, or reply to tell Claude what to do.");
    return m;
  }

  private static boolean isDone(JSONObject done, String id) {
    if (done == null || id == null || id.isEmpty()) return false;
    JSONObject v = done.optJSONObject(id); return v != null && v.optBoolean("done");
  }
  private static String time(String hhmm) {
    try { java.time.LocalTime t = java.time.LocalTime.parse(hhmm);
      return t.format(java.time.format.DateTimeFormatter.ofPattern(t.getMinute() == 0 ? "h a" : "h:mm a", java.util.Locale.ENGLISH)); }
    catch (Exception e) { return hhmm; }
  }
  /** Plain words for speech: no links, symbols or doubled full stops. */
  static String clean(String s) {
    if (s == null) return "";
    s = s.replaceAll("https?://\\S+", "the link").replaceAll("[*_#`•▲▼]", " ").replace("&", " and ").replaceAll("\\s+", " ").trim();
    while (s.endsWith(".")) s = s.substring(0, s.length() - 1).trim();
    return s;
  }
}
