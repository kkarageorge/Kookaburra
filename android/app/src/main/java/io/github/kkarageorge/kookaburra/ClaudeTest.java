package io.github.kkarageorge.kookaburra;

import android.app.Activity;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.Bundle;
import android.support.v4.media.MediaBrowserCompat;
import android.support.v4.media.MediaMetadataCompat;
import android.support.v4.media.session.MediaControllerCompat;
import android.support.v4.media.session.PlaybackStateCompat;
import android.util.Log;
import java.util.List;

/** Test copies only (MainActivity checks): plays the part of the car screen for the emulator check, which sends the steps
 *  as broadcasts. It uses the car menu exactly as Android Auto does. */
final class ClaudeTest {
  static final String T = "KookaburraTest";
  private static MediaBrowserCompat car;
  private static MediaControllerCompat buttons;

  static void start(Activity a) {
    Context c = a.getApplicationContext();
    if (car != null) return;
    car = new MediaBrowserCompat(c, new ComponentName(c, BriefingService.class), new MediaBrowserCompat.ConnectionCallback() {
      @Override public void onConnected() {
        buttons = new MediaControllerCompat(c, car.getSessionToken());
        buttons.registerCallback(new MediaControllerCompat.Callback() {
          @Override public void onPlaybackStateChanged(PlaybackStateCompat s) {
            MediaMetadataCompat m = buttons.getMetadata();
            Log.i(T, "CAR state=" + s.getState() + " title=" + (m == null ? "" : m.getString(MediaMetadataCompat.METADATA_KEY_TITLE)) + " error=" + s.getErrorMessage() + " sub=" + (m == null ? "" : m.getString(MediaMetadataCompat.METADATA_KEY_ARTIST)));
          }
        });
        for (String tab : new String[]{car.getRoot(), BriefingService.TAB_CLAUDE, BriefingService.TAB_BRIEFING}) car.subscribe(tab, new MediaBrowserCompat.SubscriptionCallback() {
          @Override public void onChildrenLoaded(String parent, List<MediaBrowserCompat.MediaItem> items) {
            StringBuilder b = new StringBuilder();
            for (MediaBrowserCompat.MediaItem i : items) b.append(" [").append(i.getMediaId()).append("]");
            StringBuilder w = new StringBuilder(); // what the rows say
            for (MediaBrowserCompat.MediaItem i : items) {
              Bundle x = i.getDescription().getExtras();
              w.append(" | ").append(i.getDescription().getTitle()).append(" / ").append(i.getDescription().getSubtitle()).append(" / ").append(x == null ? null : x.getString(BriefingService.GROUP));
            }
            Log.i(T, "CAR rows " + parent + w);
            Log.i(T, "CAR menu " + parent + b);
          }
        });
        Log.i(T, "CAR connected");
      }
    }, null);
    c.registerReceiver(new BroadcastReceiver() {
      @Override public void onReceive(Context x, Intent i) {
        String d = String.valueOf(i.getStringExtra("do"));
        Log.i(T, "STEP " + d);
        MediaControllerCompat.TransportControls t = buttons.getTransportControls();
        if (d.equals("play")) t.play();
        else if (d.equals("pause")) t.pause();
        else if (d.startsWith("say:")) t.playFromSearch(d.substring(4).replace('_', ' '), new Bundle());
        else if (d.startsWith("watch:")) { // watch:start, or watch:say:testing:the_words
          String[] w = d.substring(6).split(":", 2);
          String data = w.length < 2 ? "" : w[1].contains(":") ? w[1].split(":")[0] + "\n" + w[1].split(":")[1].replace('_', ' ') : w[1];
          personal.cartalk.WatchLink.INSTANCE.asked(c, "/talk/" + w[0], data, (path, words) -> {
            Log.i(T, "WATCH " + (path.equals("/talk/state") ? "" : path.substring(6) + " ") + words.replace('\n', '|'));
            return kotlin.Unit.INSTANCE;
          });
        }
        else if (d.equals("drive")) BriefingService.testNewDrive();
        else if (d.equals("workday")) { // whatever day the check runs on
          try { CarDay.save(c, new org.json.JSONObject().put("date", java.time.LocalDate.now(Briefing.PERTH).toString()).put("dayType", "workday"), null); }
          catch (Exception e) { Log.e(T, "workday " + e); }
        }
        else if (d.equals("week")) { // a day off with a week ahead in it, as on the Sunday night before work
          try {
            String today = java.time.LocalDate.now(Briefing.PERTH).toString();
            CarDay.save(c, new org.json.JSONObject().put("date", today).put("dayType", "dayoff"),
                new org.json.JSONObject("{\"date\":\"" + today + "\",\"points\":[{\"id\":\"week-ahead\",\"title\":\"Week ahead\",\"say\":\"x\"}]}"));
            BriefingService.claudePinsChanged();
          } catch (Exception e) { Log.e(T, "week " + e); }
        }
        else if (d.equals("setup")) a.startActivity(new Intent(a, personal.cartalk.ClaudeSetup.class));
        else if (d.equals("pin")) {
          try { Pins.use(c, new org.json.JSONObject("{\"number\":1,\"items\":[{\"name\":\"Test Project\",\"link\":\"https://claude.ai/code/project/chan_TestProject1\",\"icon\":\"ghost\",\"label\":\"Testing\",\"work\":true},{\"name\":\"Not a project\",\"link\":\"https://example.com/x\"}]}")); }
          catch (Exception e) { Log.e(T, "pins " + e); }
        } else t.playFromMediaId(d, new Bundle());
      }
    }, new IntentFilter("kookaburra.TEST"), Context.RECEIVER_EXPORTED);
    car.connect();
  }
}
