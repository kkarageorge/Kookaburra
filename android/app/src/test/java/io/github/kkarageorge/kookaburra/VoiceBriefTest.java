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
  }

  @Test public void saysSoWhenThereIsNothingYet() {
    Briefing b = new Briefing();
    String p = VoiceBrief.build(b, null, null, BriefingTest.DAY);
    assertTrue(p.contains("Nothing in today's briefing yet"));
    assertFalse(p.contains("What I've told you before"));
  }
}
