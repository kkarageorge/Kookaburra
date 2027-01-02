package io.github.kkarageorge.kookaburra;

import static org.junit.Assert.*;

import java.time.LocalDate;
import java.time.LocalTime;
import org.json.JSONObject;
import org.junit.Test;

/** Made-up data only. */
public class BriefingTest {
  static final LocalDate DAY = LocalDate.of(2026, 3, 5);
  static final String BRIEF = "{'date':'2026-03-05','title':'Thursday 5 March','summary':'Quiet day.','work':[{'id':'w1','do':true,'t':'Send the form by Mon 9 Mar'}],"
      + "'admin':[{'id':'a1','do':true,'t':'Pay the bill'},{'id':'a2','do':true,'t':'BMW service: book it'}],'social':[],'agenda':[{'start':'09:30','title':'Coffee','where':'Cafe'}],"
      + "'week':[{'day':'Sat 7 Mar','time':'6 PM','title':'Basketball'}]}";
  static final String SCRIPT = "{'date':'2026-03-05','points':[{'id':'open','title':'Your day','ids':[],'say':'Pretty quiet one today.'},"
      + "{'id':'form','title':'The form','ids':['w1'],'say':'Someone is waiting on that form. Shall we get it done?'},{'id':'home','title':'Home','ids':['a1','a2'],'say':'Two small things at home.'}]}";

  static JSONObject j(String s) { try { return new JSONObject(s.replace('\'', '"')); } catch (Exception e) { throw new AssertionError(e); } }
  static Briefing build(String done, String stats, String speech, int hour) {
    return Briefing.build(j(BRIEF), null, j(done), j(stats), speech == null ? null : j(speech), DAY, LocalTime.of(hour, 0));
  }
  static String all(Briefing b) { StringBuilder s = new StringBuilder(); for (Briefing.Point p : b.points) s.append('[').append(p.id).append("] ").append(p.text).append('\n'); return s.toString(); }

  @Test public void dayOffSaysNothingAboutWork() {
    String brief = BRIEF.replace("'summary'", "'dayType':'dayoff','summary'").replace("'week':[", "'week':[{'day':'Mon 9 Mar','time':'9 AM','title':'Site meeting','cal':'lor'},").replace("'agenda':[", "'agenda':[{'start':'10:00','title':'Site call','cal':'petrelis'},");
    String stats = "{'lor':{'date':'2026-03-05','title':'Work','headline':'Site report due'},'adrev':{'date':'2026-03-05','title':'Ad Revenue','headline':'Views are up'}}";
    String off = all(Briefing.build(j(brief), null, j("{}"), j(stats), null, DAY, LocalTime.of(7, 0)));
    assertFalse(off, off.contains("form") || off.contains("Site") || off.contains("[card-lor]"));
    assertTrue(off, off.contains("pay the bill") && off.contains("Basketball") && off.contains("[card-adrev]"));
    String on = all(Briefing.build(j(BRIEF.replace("'week':[", "'week':[{'day':'Mon 9 Mar','time':'9 AM','title':'Site meeting','cal':'lor'},")), null, j("{}"), j(stats), null, DAY, LocalTime.of(7, 0)));
    assertTrue(on, on.contains("form") && on.contains("Site meeting") && on.contains("[card-lor]"));
  }
  @Test public void readsClaudesScript() {
    Briefing b = build("{}", "{}", SCRIPT, 7);
    assertTrue(b.scripted);
    assertEquals("[open] Good morning. Pretty quiet one today.\n[form] Someone is waiting on that form. Shall we get it done?\n[home] Two small things at home.\n[end] That's everything for now.\n", all(b));
  }
  @Test public void leavesOutWhatIsTickedDismissedOrSnoozed() {
    assertFalse(all(build("{'w1':{'done':true}}", "{}", SCRIPT, 7)).contains("[form]"));
    assertFalse(all(build("{'w1':{'done':false,'dismissed':true}}", "{}", SCRIPT, 7)).contains("[form]"));
    assertFalse(all(build("{'w1':{'snooze':'2026-03-06'}}", "{}", null, 7)).contains("form"));
    assertTrue(all(build("{'w1':{'snooze':'2026-03-05'}}", "{}", SCRIPT, 7)).contains("[form]"));
    assertTrue(all(build("{'a1':{'done':true}}", "{}", SCRIPT, 7)).contains("[home]"));
  }
  @Test public void addsWhatIsNewSinceTheScript() {
    String s = all(build("{}", "{}", SCRIPT.replace("'a1','a2'", "'a1'"), 13));
    assertTrue(s, s.startsWith("[open] Good afternoon."));
    assertTrue(s, s.contains("[a2] Something new since I put this together: BMW service: book it."));
  }
  @Test public void yesterdaysScriptIsNotUsed() {
    assertFalse(build("{}", "{}", SCRIPT.replace("2026-03-05", "2026-03-04"), 7).scripted);
  }
  @Test public void wordsItItselfWithoutAScript() {
    String s = all(build("{}", "{'numbat':{'date':'2026-03-05','title':'household','headline':'secret'},'adrev':{'date':'2026-03-05','title':'Ad Revenue','headline':'Views are up'},'old':{'date':'2026-01-01','title':'Old','headline':'x'}}", null, 18));
    assertEquals("[intro] Good evening. Here's how your day looks. Quiet day.\n"
        + "[w1] For work, you've got to send the form by Monday the 9th of March.\n"
        + "[a1] At home, you've also got to pay the bill.\n"
        + "[a2] And you need to BMW service: book it.\n"
        + "[agenda0] On the calendar today, you've got Coffee at 9:30 am, at Cafe.\n"
        + "[week] Looking further ahead, on Saturday the 7th of March it's Basketball at 6 PM.\n"
        + "[card-adrev] On Ad Revenue: Views are up.\n"
        + "[end] That's everything for now.\n", s.replace("AM", "am"));
  }
}
