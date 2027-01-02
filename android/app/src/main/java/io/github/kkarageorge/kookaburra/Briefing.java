package io.github.kkarageorge.kookaburra;

import android.content.Context;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.json.JSONArray;
import org.json.JSONObject;

/** Today's briefing as something a person would say, one point at a time (31-Dec, KK: "like its a person giving me a
 *  briefing, not a list of bullet points"). These points feed the voice briefing (VoiceBrief) and the morning message;
 *  the phone's own voice no longer reads them out (retired 2-Jan-2027).
 *  Claude writes the script with each refresh (kb-speech/today: {date, points:[{id, title, ids:[to-do ids], say}]}). Points whose
 *  to-dos are ticked, dismissed or gone since are left out, and to-dos added since are put in. Without a script for today the
 *  points are worded here instead. The household-finance card is never read out loud (passengers can hear it). */
final class Briefing {
  static final ZoneId PERTH = ZoneId.of("Australia/Perth");

  static final class Point {
    final String id, title, text;
    Point(String id, String title, String text) { this.id = id; this.title = title; this.text = text; }
  }

  String date = "", dayTitle = "", summary = "";
  boolean stale, scripted;
  final List<String> priorities = new ArrayList<>();
  int todoCount;
  final List<Point> points = new ArrayList<>();

  static Briefing load(Context c) throws Exception {
    JSONObject d = Api.doc(c, "kb-briefing", "today");
    JSONObject prio = Api.doc(c, "kb-priorities", "today");
    JSONObject done = Api.all(c, "kb-done");
    JSONObject stats = Api.all(c, "kb-stats");
    JSONObject speech = Api.doc(c, "kb-speech", "today");
    return build(d == null ? new JSONObject() : d, prio, done, stats, speech, LocalDate.now(PERTH), LocalTime.now(PERTH));
  }

  static Briefing build(JSONObject d, JSONObject prio, JSONObject done, JSONObject stats, JSONObject speech, LocalDate today, LocalTime now) {
    Briefing b = new Briefing();
    b.date = d.optString("date");
    b.dayTitle = d.optString("title", b.date);
    b.summary = clean(d.optString("summary"));
    b.stale = !today.toString().equals(b.date);
    String hello = now.getHour() < 12 ? "Good morning. " : now.getHour() < 17 ? "Good afternoon. " : "Good evening. ";

    // what still needs him: the top priorities (at most five, only today's), then the to-dos that aren't already one of them
    Map<String, String[]> open = new LinkedHashMap<>(); // id -> title, words
    List<String> prioWords = new ArrayList<>(), prioIds = new ArrayList<>();
    Set<String> same = new LinkedHashSet<>();
    if (prio != null && today.toString().equals(prio.optString("date"))) {
      JSONArray it = prio.optJSONArray("items");
      for (int i = 0; it != null && i < it.length() && b.priorities.size() < 5; i++) {
        JSONObject x = it.optJSONObject(i); if (x == null || x.optString("t").isEmpty()) continue;
        String id = x.optString("itemId"); if (hidden(done, id, today)) continue;
        String t = clean(x.optString("t")), why = clean(x.optString("why"));
        b.priorities.add(t);
        prioWords.add(small(t) + "." + (why.isEmpty() ? "" : " " + why + "."));
        prioIds.add(id);
        open.put(id.isEmpty() ? "prio-" + i : id, new String[]{t, null});
        same.add(id);
        JSONArray sa = x.optJSONArray("sameAs"); for (int k = 0; sa != null && k < sa.length(); k++) same.add(sa.optString(k));
      }
    }
    // 2-Jan-2027 KK: on a day off (weekend, WA public holiday, leave) no LOR or Petrelis work is spoken at all
    boolean dayOff = "dayoff".equals(d.optString("dayType"));
    String[][] groups = {{"work", "For work, "}, {"admin", "At home, "}, {"social", "On the social side, "}};
    List<List<String>> todoIds = new ArrayList<>();
    for (String[] g : groups) {
      List<String> ids = new ArrayList<>(); todoIds.add(ids);
      if (dayOff && g[0].equals("work")) continue;
      JSONArray it = d.optJSONArray(g[0]);
      for (int i = 0; it != null && i < it.length(); i++) {
        JSONObject x = it.optJSONObject(i); if (x == null || x.optString("t").isEmpty()) continue;
        String id = x.optString("id");
        if (!x.optBoolean("do", true) || hidden(done, id, today)) continue;
        b.todoCount++;
        if (!id.isEmpty() && same.contains(id)) continue;
        String t = clean(x.optString("t")), key = id.isEmpty() ? g[0] + "-" + i : id;
        open.put(key, new String[]{t, small(t) + ("Decide".equalsIgnoreCase(x.optString("tag")) ? ". That one's your call" : "") + "."});
        ids.add(key);
      }
    }

    JSONArray script = !b.stale && speech != null && today.toString().equals(speech.optString("date")) ? speech.optJSONArray("points") : null;
    if (script != null) {
      Set<String> told = new LinkedHashSet<>();
      for (int i = 0; i < script.length(); i++) {
        JSONObject x = script.optJSONObject(i); if (x == null) continue;
        String say = clean(x.optString("say")); if (say.isEmpty()) continue;
        JSONArray ids = x.optJSONArray("ids"); boolean any = ids == null || ids.length() == 0;
        for (int k = 0; ids != null && k < ids.length(); k++) { told.add(ids.optString(k)); if (open.containsKey(ids.optString(k)) || (same.contains(ids.optString(k)) && !hidden(done, ids.optString(k), today))) any = true; }
        if (!any) continue; // everything in it has been dealt with since it was written
        b.points.add(new Point(x.optString("id", "s" + i), title(x.optString("title"), "Briefing"), say.matches(".*[.?!]") ? say : say + "."));
      }
      if (!b.points.isEmpty()) {
        b.scripted = true;
        Point first = b.points.get(0);
        b.points.set(0, new Point(first.id, first.title, hello + first.text));
        int extra = 0;
        for (Map.Entry<String, String[]> e : open.entrySet()) {
          if (told.contains(e.getKey()) || e.getKey().startsWith("prio-") || e.getValue()[1] == null) continue;
          b.points.add(new Point(e.getKey(), e.getValue()[0], (extra++ == 0 ? "Something new since I put this together: " : "And another new one: ") + e.getValue()[1]));
        }
        b.points.add(new Point("end", "All Done", END));
        return b;
      }
    }

    // no script for today: word it here
    b.points.add(new Point("intro", b.stale ? "Older Briefing" : "Your Day", hello + (b.stale
        ? "Today's briefing hasn't come through yet" + (b.date.isEmpty() ? "." : ", so this is the one from " + clean(b.dayTitle) + ".") : "Here's how your day looks.")
        + (b.summary.isEmpty() ? "" : " " + b.summary + ".")));
    int n = prioWords.size();
    for (int i = 0; i < n; i++) {
      String lead = i == 0 ? (n == 1 ? "There's one thing that really matters today: " : "The most important thing is to ") : i == n - 1 ? "And last of the big ones, " : i == 1 ? "After that, " : "Then ";
      b.points.add(new Point("prio" + i, b.priorities.get(i), lead + prioWords.get(i)));
    }
    boolean started = false;
    for (int g = 0; g < groups.length; g++) {
      List<String> ids = todoIds.get(g);
      for (int i = 0; i < ids.size(); i++) {
        String[] x = open.get(ids.get(i));
        String lead = i == 0 ? groups[g][1] + (started || n > 0 ? "you've also got to " : "you've got to ") : i == ids.size() - 1 ? "And you need to " : "You also need to ";
        b.points.add(new Point(ids.get(i), x[0], lead + x[1])); started = true;
      }
    }

    JSONArray ag = d.optJSONArray("agenda"); int seen = 0;
    for (int i = 0; ag != null && i < ag.length(); i++) {
      JSONObject x = ag.optJSONObject(i); if (x == null || x.optString("title").isEmpty()) continue;
      if (dayOff && ("lor".equals(x.optString("cal")) || "petrelis".equals(x.optString("cal")))) continue;
      String w = clean(x.optString("where")), t = clean(x.optString("title"));
      b.points.add(new Point("agenda" + i, t, (seen++ == 0 ? "On the calendar today, you've got " : "Then there's ") + t + " at " + time(x.optString("start")) + (w.isEmpty() ? "." : ", at " + w + ".")));
    }
    String an = clean(d.optString("agendaNote")); if (!an.isEmpty()) b.points.add(new Point("agendaNote", "Today", an + "."));
    JSONArray wk = d.optJSONArray("week"); StringBuilder up = new StringBuilder(); int ups = 0;
    for (int i = 0; wk != null && i < wk.length(); i++) {
      JSONObject x = wk.optJSONObject(i); if (x == null || x.optString("title").isEmpty()) continue;
      if (dayOff && ("lor".equals(x.optString("cal")) || "petrelis".equals(x.optString("cal")))) continue;
      String w = clean(x.optString("where")), tm = clean(x.optString("time"));
      up.append(ups++ == 0 ? "Looking further ahead, on " : " Then on ").append(clean(x.optString("day"))).append(" it's ").append(clean(x.optString("title")))
          .append(tm.isEmpty() ? "" : " at " + tm).append(w.isEmpty() ? "." : ", at " + w + ".");
    }
    if (ups > 0) b.points.add(new Point("week", "Coming Up", up.toString()));

    // project cards: just the headline of each; never the household-finance one
    String[] order = {"lor", "petrelis", "adrev", "tcg"}; Set<String> keys = new LinkedHashSet<>(java.util.Arrays.asList(order));
    if (stats != null) for (java.util.Iterator<String> it = stats.keys(); it.hasNext(); ) keys.add(it.next());
    for (String k : keys) {
      if (dayOff && (k.equals("lor") || k.equals("petrelis"))) continue;
      JSONObject v = k.equals("numbat") || stats == null ? null : stats.optJSONObject(k); if (v == null) continue;
      try { if (LocalDate.parse(v.optString("date")).isBefore(today.minusDays(1))) continue; } catch (Exception e) { continue; }
      String hl = clean(v.optString("headline")), t = clean(v.optString("title", k)); if (hl.isEmpty()) continue;
      b.points.add(new Point("card-" + k, t, "On " + t + ": " + hl + "."));
    }
    b.points.add(new Point("end", "All Done", END));
    return b;
  }
  private static final String END = "That's everything for now.";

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

  /** Ticked, dismissed, or snoozed to a later day: the same rule as the page. */
  private static boolean hidden(JSONObject done, String id, LocalDate today) {
    if (done == null || id == null || id.isEmpty()) return false;
    JSONObject v = done.optJSONObject(id); if (v == null) return false;
    return v.optBoolean("done") || v.optBoolean("dismissed") || v.optString("snooze").compareTo(today.toString()) > 0;
  }
  private static String title(String s, String other) { s = clean(s); return s.isEmpty() ? other : s; }
  private static String time(String hhmm) {
    try { LocalTime t = LocalTime.parse(hhmm);
      return t.format(java.time.format.DateTimeFormatter.ofPattern(t.getMinute() == 0 ? "h a" : "h:mm a", Locale.ENGLISH)); }
    catch (Exception e) { return hhmm; }
  }
  /** A to-do's first word in the middle of a sentence: "Pay the bill" becomes "pay the bill"; "BMW" and "eBay" stay. */
  private static String small(String s) {
    return s.length() > 1 && Character.isUpperCase(s.charAt(0)) && Character.isLowerCase(s.charAt(1)) ? Character.toLowerCase(s.charAt(0)) + s.substring(1) : s;
  }

  private static final String[][] DAYS = {{"Mon", "Monday"}, {"Tue", "Tuesday"}, {"Wed", "Wednesday"}, {"Thu", "Thursday"}, {"Fri", "Friday"}, {"Sat", "Saturday"}, {"Sun", "Sunday"}};
  private static final String[] MONTHS = {"January", "February", "March", "April", "May", "June", "July", "August", "September", "October", "November", "December"};
  private static final java.util.regex.Pattern DATE = java.util.regex.Pattern.compile("\\b(\\d{1,2}) (Jan|Feb|Mar|Apr|May|Jun|Jul|Aug|Sep|Oct|Nov|Dec)[a-z]*\\b");
  /** Plain words for speech: no links or symbols, "Mon 4 Jan" as "Monday the 4th of January", no full stop at the end. */
  static String clean(String s) {
    if (s == null) return "";
    s = s.replaceAll("https?://\\S+", "the link").replaceAll("[*_#`•▲▼]", " ").replace("&", " and ").replace(" · ", ", ").replaceAll("\\s+", " ").trim();
    for (String[] d : DAYS) s = s.replaceAll("\\b" + d[0] + "\\b", d[1]);
    java.util.regex.Matcher m = DATE.matcher(s); StringBuffer o = new StringBuffer();
    while (m.find()) {
      int n = Integer.parseInt(m.group(1)); String mon = m.group(2);
      for (String full : MONTHS) if (full.startsWith(mon)) mon = full;
      String th = n % 10 == 1 && n != 11 ? "st" : n % 10 == 2 && n != 12 ? "nd" : n % 10 == 3 && n != 13 ? "rd" : "th";
      m.appendReplacement(o, "the " + n + th + " of " + mon);
    }
    s = m.appendTail(o).toString().replace("the the ", "the ");
    while (s.endsWith(".")) s = s.substring(0, s.length() - 1).trim();
    return s;
  }
}
