package io.github.kkarageorge.kookaburra;

import android.app.AlarmManager;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Bundle;
import androidx.core.app.NotificationCompat;
import androidx.core.app.NotificationManagerCompat;
import androidx.core.app.Person;
import androidx.core.app.RemoteInput;
import androidx.core.graphics.drawable.IconCompat;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZonedDateTime;
import java.util.List;
import org.json.JSONObject;

/** The morning message. Shortly after the 5:45 AM briefing it posts one message-style notification. In the car,
 *  Android Auto reads it out and offers Reply: what you say goes to Claude the same way as the page's Tell Claude
 *  button (Supabase kb-inbox, which the main chat picks up). Nothing is posted if the briefing hasn't changed. */
public class Morning extends BroadcastReceiver {
  static final String TAG = "KookaburraMorning";
  static final String CHECK = "io.github.kkarageorge.kookaburra.CHECK", REPLY = "io.github.kkarageorge.kookaburra.REPLY",
      READ = "io.github.kkarageorge.kookaburra.READ", KEY_TEXT = "text", CHANNEL = "morning";
  static final int ID = 45;
  static final Person ME = new Person.Builder().setName("You").build();
  static final LocalTime FIRST = LocalTime.of(6, 0), LAST = LocalTime.of(9, 0);

  @Override public void onReceive(Context c, Intent i) {
    String a = i.getAction() == null ? "" : i.getAction();
    PendingResult r = goAsync();
    new Thread(() -> {
      try {
        if (a.equals(REPLY)) reply(c, i);
        else if (a.equals(READ)) NotificationManagerCompat.from(c).cancel(ID);
        else { check(c, false); }
      } catch (Exception e) { android.util.Log.w(TAG, "failed: " + e); }
      finally { if (!a.equals(REPLY) && !a.equals(READ)) schedule(c); r.finish(); }
    }).start();
  }

  /** Next look: every 20 minutes between 6 and 9 AM Perth time until today's message is out, then 6 AM tomorrow. */
  static void schedule(Context c) {
    ZonedDateTime now = ZonedDateTime.now(Briefing.PERTH);
    boolean sentToday = LocalDate.now(Briefing.PERTH).toString().equals(prefs(c).getString("sent", ""));
    ZonedDateTime next = now.toLocalDate().atTime(FIRST).atZone(Briefing.PERTH);
    if (!sentToday && now.toLocalTime().isBefore(LAST)) next = now.isBefore(next) ? next : now.plusMinutes(20);
    else if (!now.isBefore(next)) next = next.plusDays(1);
    PendingIntent p = PendingIntent.getBroadcast(c, 1, new Intent(CHECK).setClass(c, Morning.class), PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
    c.getSystemService(AlarmManager.class).setWindow(AlarmManager.RTC_WAKEUP, next.toInstant().toEpochMilli(), 10 * 60 * 1000, p);
    android.util.Log.i(TAG, "next look " + next);
  }

  /** Posts today's message if the briefing is today's and it hasn't gone out yet (or always, when forced). */
  static String check(Context c, boolean force) throws Exception {
    String today = LocalDate.now(Briefing.PERTH).toString();
    if (!force && today.equals(prefs(c).getString("sent", ""))) return "already sent";
    Briefing b;
    try { b = Briefing.load(c); }
    catch (Api.SignedOut e) {
      if (!today.equals(prefs(c).getString("warned", ""))) { prefs(c).edit().putString("warned", today).apply(); post(c, null, List.of(e.getMessage())); }
      return "signed out";
    }
    if (b.stale && !force) return "briefing not in yet";
    post(c, b, b.message());
    prefs(c).edit().putString("sent", today).apply();
    CarDay.fetch(c); // the car menu is right for today before the drive starts
    return "posted";
  }

  static void post(Context c, Briefing b, List<String> texts) { post(c, b, texts, null, null); }

  static void post(Context c, Briefing b, List<String> texts, String yourReply, String after) {
    NotificationManager nm = c.getSystemService(NotificationManager.class);
    nm.createNotificationChannel(new NotificationChannel(CHANNEL, "Morning briefing", NotificationManager.IMPORTANCE_DEFAULT));
    Person bird = new Person.Builder().setName("Kookaburra").setKey("kookaburra").setBot(true)
        .setIcon(IconCompat.createWithResource(c, R.mipmap.ic_launcher)).build();
    NotificationCompat.MessagingStyle style = new NotificationCompat.MessagingStyle(ME);
    long t = System.currentTimeMillis() - texts.size();
    for (String s : texts) style.addMessage(s, t++, bird);
    if (yourReply != null) style.addMessage(yourReply, System.currentTimeMillis() - 1, ME);
    if (after != null) style.addMessage(after, System.currentTimeMillis(), bird);
    String date = b == null ? "" : b.date;
    Intent ri = new Intent(REPLY).setClass(c, Morning.class).putExtra("date", date);
    PendingIntent rp = PendingIntent.getBroadcast(c, 2, ri, PendingIntent.FLAG_MUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
    NotificationCompat.Action reply = new NotificationCompat.Action.Builder(R.drawable.ic_stat_kookaburra, "Tell Claude", rp)
        .addRemoteInput(new RemoteInput.Builder(KEY_TEXT).setLabel("Tell Claude what to do").build())
        .setSemanticAction(NotificationCompat.Action.SEMANTIC_ACTION_REPLY).setShowsUserInterface(false).build();
    PendingIntent mp = PendingIntent.getBroadcast(c, 3, new Intent(READ).setClass(c, Morning.class), PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
    NotificationCompat.Action read = new NotificationCompat.Action.Builder(R.drawable.ic_stat_kookaburra, "Mark as read", mp)
        .setSemanticAction(NotificationCompat.Action.SEMANTIC_ACTION_MARK_AS_READ).setShowsUserInterface(false).build();
    NotificationCompat.Builder n = new NotificationCompat.Builder(c, CHANNEL).setSmallIcon(R.drawable.ic_stat_kookaburra)
        .setStyle(style).setCategory(NotificationCompat.CATEGORY_MESSAGE).setOnlyAlertOnce(yourReply != null)
        .setContentIntent(PendingIntent.getActivity(c, 0, new Intent(c, MainActivity.class), PendingIntent.FLAG_IMMUTABLE))
        .setAutoCancel(true).addAction(reply).addInvisibleAction(read);
    if (yourReply != null) n.setSilent(true);
    try { NotificationManagerCompat.from(c).notify(ID, n.build()); } catch (SecurityException e) { android.util.Log.w(TAG, "notifications are off for Kookaburra"); }
  }

  /** A spoken (or typed) reply: saved for Claude, then shown in the conversation so the car knows it went. */
  static void reply(Context c, Intent i) throws Exception {
    Bundle in = RemoteInput.getResultsFromIntent(i);
    CharSequence said = in == null ? null : in.getCharSequence(KEY_TEXT);
    if (said == null || said.toString().trim().isEmpty()) return;
    String text = said.toString().trim(), now = java.time.Instant.now().toString();
    String date = i.getStringExtra("date"); if (date == null || date.isEmpty()) date = LocalDate.now(Briefing.PERTH).toString();
    long ms = System.currentTimeMillis();
    String status;
    try {
      Api.put(c, "kb-inbox", ms + "-car", new JSONObject().put("status", "new").put("at", now).put("date", date)
          .put("section", "Car").put("item_id", "car-" + ms).put("item", "Voice reply from the car").put("detail", "")
          .put("instruction", text).put("text", "From the car, replying to the Kookaburra morning message: " + text));
      status = "Sent to Claude.";
    } catch (Exception e) {
      status = e instanceof Api.SignedOut ? e.getMessage() : "That didn't send. Try again when the phone has signal.";
    }
    Briefing b = null; try { b = Briefing.load(c); } catch (Exception ignored) { }
    List<String> msgs = new java.util.ArrayList<>(b == null ? List.of("Your briefing.") : b.message());
    post(c, b, msgs, text, status);
  }
  private static SharedPreferences prefs(Context c) { return c.getSharedPreferences("morning", Context.MODE_PRIVATE); }
}
