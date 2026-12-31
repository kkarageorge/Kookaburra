package io.github.kkarageorge.talk;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Finds the YouTube video in whatever was pasted or shared. Plain Java, so test/LinksTest.java can run without a phone. */
final class Links {
  final String id; final int start; // seconds
  private Links(String id, int start) { this.id = id; this.start = start; }

  private static final Pattern LINK = Pattern.compile(
      "(?i)(?:https?://)?(?<![\\w.-])(?:(?:www\\.|m\\.|music\\.)?youtube\\.com|(?:www\\.)?youtube-nocookie\\.com|youtu\\.be)/[^\\s<>\"]+");
  private static final Pattern PATH = Pattern.compile("(?i)(?:youtu\\.be/|/(?:shorts|live|embed|v)/)([A-Za-z0-9_-]{11})(?![A-Za-z0-9_-])");
  private static final Pattern QUERY = Pattern.compile("[?&]v=([A-Za-z0-9_-]{11})(?![A-Za-z0-9_-])");
  private static final Pattern TIME = Pattern.compile("[?&#](?:t|start)=(?:(\\d+)h)?(?:(\\d+)m)?(?:(\\d+)s?)?(?=$|[&#])");

  /** Null when there is no YouTube video in the text. */
  static Links find(String text) {
    if (text == null) return null;
    Matcher m = LINK.matcher(text);
    while (m.find()) {
      String u = m.group();
      Matcher v = QUERY.matcher(u);
      if (!v.find()) { v = PATH.matcher(u); if (!v.find()) continue; }
      Matcher t = TIME.matcher(u);
      int s = 0;
      if (t.find()) try { s = Math.addExact(Math.addExact(Math.multiplyExact(num(t.group(1)), 3600), Math.multiplyExact(num(t.group(2)), 60)), num(t.group(3))); } catch (ArithmeticException | NumberFormatException e) { s = 0; }
      return new Links(v.group(1), s);
    }
    return null;
  }
  private static int num(String s) { return s == null ? 0 : Integer.parseInt(s); }
}
