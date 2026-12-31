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
        for (String tab : new String[]{car.getRoot(), BriefingService.TAB_CLAUDE, BriefingService.TAB_MORE}) car.subscribe(tab, new MediaBrowserCompat.SubscriptionCallback() {
          @Override public void onChildrenLoaded(String parent, List<MediaBrowserCompat.MediaItem> items) {
            StringBuilder b = new StringBuilder();
            for (MediaBrowserCompat.MediaItem i : items) b.append(" [").append(i.getMediaId()).append("]");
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
        else if (d.equals("next")) t.skipToNext();
        else if (d.equals("previous")) t.skipToPrevious();
        else if (d.equals("sample")) VoicePicker.sampleTest(a);
        else if (d.equals("setup")) a.startActivity(new Intent(a, personal.cartalk.ClaudeSetup.class));
        else if (d.equals("voice")) VoicePicker.show(a);
        else if (d.equals("usevoice")) VoicePicker.use(a, VoicePicker.last.get(VoicePicker.last.size() - 1));
        else if (d.equals("say")) BriefingService.sayTest();
        else if (d.equals("sayapp")) { MainActivity.playerTest(); BriefingService.sayTest(); }
        else if (d.equals("pin")) {
          try { Pins.use(c, new org.json.JSONObject("{\"number\":1,\"items\":[{\"name\":\"Test Project\",\"link\":\"https://claude.ai/code/project/chan_TestProject1\",\"icon\":\"ghost\"},{\"name\":\"Not a project\",\"link\":\"https://example.com/x\"}]}")); }
          catch (Exception e) { Log.e(T, "pins " + e); }
        } else t.playFromMediaId(d, new Bundle());
      }
    }, new IntentFilter("kookaburra.TEST"), Context.RECEIVER_EXPORTED);
    car.connect();
  }
}
