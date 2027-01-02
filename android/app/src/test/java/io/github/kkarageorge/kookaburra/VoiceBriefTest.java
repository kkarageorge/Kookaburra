package io.github.kkarageorge.kookaburra;

import static org.junit.Assert.*;

import org.junit.Test;

/** Made-up data only. */
public class VoiceBriefTest {
  static final String SCRIPT = "{'date':'2026-03-05','points':[{'id':'open','title':'Your day','ids':[],'say':'Pretty quiet one today.'},"
      + "{'id':'form','title':'The form','ids':['w1'],'say':'Someone is waiting on that form.','more':'It is the club sign-up form, due Monday, and it needs two signatures.'}]}";

  @Test public void holdsTheTopicsTheirDetailAndWhatHeSaidBefore() {
    Briefing b = BriefingTest.build("{}", "{}", SCRIPT, 7);
    String p = VoiceBrief.build(b, BriefingTest.j(SCRIPT), BriefingTest.j("{'notes':[{'text':'On Mondays, keep the weekend short.'}]}"), BriefingTest.DAY);
    assertTrue(p.startsWith("This is my Kookaburra briefing for Thursday 5 March."));
    assertTrue(p.contains("1. Your day: Good morning. Pretty quiet one today.\n"));
    assertTrue(p.contains("2. The form: Someone is waiting on that form.\n   More if asked: It is the club sign-up form, due Monday, and it needs two signatures.\n"));
    assertTrue(p.contains("- On Mondays, keep the weekend short.\n"));
    assertFalse(p.contains("That's everything for now"));
    assertTrue(p.endsWith("you start with topic 1."));
    assertTrue(p.contains("carry on from where we stopped"));
  }

  @Test public void saysSoWhenThereIsNothingYet() {
    Briefing b = new Briefing();
    String p = VoiceBrief.build(b, null, null, BriefingTest.DAY);
    assertTrue(p.contains("Nothing in today's briefing yet"));
    assertFalse(p.contains("What I've told you before"));
  }

  @Test public void theWeekAheadGoesDayByDay() {
    String d = "{'dayType':'eve','week':[{'cal':'lor','day':'Mon 9 Mar','time':'9 AM','title':'Site meeting'},{'cal':'family','day':'Mon 9 Mar','title':'Bin day'},{'cal':'family','day':'Sat 14 Mar','time':'6 PM','title':'Basketball','where':'Stadium'}]}";
    String sp = "{'date':'2026-03-05','points':[{'id':'x','title':'Other','say':'Not this one.'},{'id':'week-ahead','title':'Week ahead','say':'Monday is the busy one.','more':'The site meeting needs the report.'}]}";
    String p = VoiceBrief.buildWeek(BriefingTest.j(d), BriefingTest.j(sp), null, BriefingTest.DAY);
    assertTrue(p, p.startsWith("This is the week ahead from my Kookaburra briefing."));
    assertTrue(p, p.contains("1. The week in short: Monday is the busy one.\n   More if asked: The site meeting needs the report.\n"));
    assertTrue(p, p.contains("2. Monday the 9th of March: Site meeting at 9 AM; Bin day.\n3. Saturday the 14th of March: Basketball at 6 PM (Stadium).\n"));
    assertFalse(p, p.contains("Not this one"));
    assertFalse(VoiceBrief.buildWeek(BriefingTest.j(d.replace("eve", "dayoff")), null, null, BriefingTest.DAY).contains("Site meeting"));
    assertTrue(VoiceBrief.buildWeek(null, null, null, BriefingTest.DAY).contains("Nothing in the week ahead yet"));
  }

  @Test public void knowsADayOffAndAWeekAhead() {
    java.time.LocalDate sat = java.time.LocalDate.of(2026, 3, 7);
    assertTrue(CarDay.off("dayoff", BriefingTest.DAY));
    assertTrue(CarDay.off("", sat));
    assertFalse(CarDay.off("", BriefingTest.DAY));
    assertFalse(CarDay.off("eve", sat));
    String sp = "{'date':'2026-03-08','points':[{'id':'a','title':'Your week ahead'}]}";
    assertTrue(CarDay.hasWeek(BriefingTest.j(sp), "2026-03-08"));
    assertFalse(CarDay.hasWeek(BriefingTest.j(sp), "2026-03-09"));
    assertFalse(CarDay.hasWeek(BriefingTest.j(SCRIPT), "2026-03-05"));
  }
}
