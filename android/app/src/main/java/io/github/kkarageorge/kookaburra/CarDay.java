package io.github.kkarageorge.kookaburra;

import android.content.Context;
import android.content.SharedPreferences;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.Locale;
import org.json.JSONArray;
import org.json.JSONObject;

/** What kind of day it is for the car menu (2-Jan-2027): no work project on the list on a day off, and "Week ahead" only
 *  when the refresh has written one (Sunday night and the first workday). Kept on the phone so the menu never waits for signal. */
public final class CarDay {
  private static SharedPreferences prefs(Context c) { return c.getSharedPreferences("carDay", Context.MODE_PRIVATE); }

  /** Goes online. True if the menu may look different now. */
  static boolean fetch(Context c) throws Exception {
    return save(c, Api.doc(c, "kb-briefing", "today"), Api.doc(c, "kb-speech", "today"));
  }

  static boolean save(Context c, JSONObject briefing, JSONObject speech) {
    String today = LocalDate.now(Briefing.PERTH).toString();
    if (briefing == null || !today.equals(briefing.optString("date"))) return false; // not in yet: keep to the calendar
    String type = briefing.optString("dayType"); boolean week = hasWeek(speech, today);
    SharedPreferences p = prefs(c);
    if (today.equals(p.getString("date", "")) && type.equals(p.getString("type", "")) && week == p.getBoolean("week", false)) return false;
    p.edit().putString("date", today).putString("type", type).putBoolean("week", week).apply();
    return true;
  }

  public static boolean off(Context c) {
    LocalDate today = LocalDate.now(Briefing.PERTH); SharedPreferences p = prefs(c);
    return off(today.toString().equals(p.getString("date", "")) ? p.getString("type", "") : "", today);
  }

  static boolean week(Context c) {
    SharedPreferences p = prefs(c);
    return p.getBoolean("week", false) && LocalDate.now(Briefing.PERTH).toString().equals(p.getString("date", ""));
  }

  /** Before today's briefing is in, a weekend counts as a day off; only the refresh knows public holidays and leave. */
  static boolean off(String type, LocalDate today) {
    if (!type.isEmpty()) return type.equals("dayoff");
    return today.getDayOfWeek() == DayOfWeek.SATURDAY || today.getDayOfWeek() == DayOfWeek.SUNDAY;
  }

  static boolean hasWeek(JSONObject speech, String today) {
    if (speech == null || !today.equals(speech.optString("date"))) return false;
    JSONArray it = speech.optJSONArray("points");
    for (int i = 0; it != null && i < it.length(); i++) if (isWeek(it.optJSONObject(i))) return true;
    return false;
  }

  /** The point in the script that talks about the week ahead. */
  static boolean isWeek(JSONObject point) {
    return point != null && (point.optString("id").startsWith("week-ahead") || point.optString("title").toLowerCase(Locale.ROOT).contains("week ahead"));
  }
}
