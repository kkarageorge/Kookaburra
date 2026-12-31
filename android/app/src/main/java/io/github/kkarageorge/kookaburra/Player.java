package io.github.kkarageorge.kookaburra;

import android.app.Activity;
import android.content.ComponentName;
import android.os.Bundle;
import android.support.v4.media.MediaBrowserCompat;
import android.support.v4.media.MediaMetadataCompat;
import android.support.v4.media.session.MediaControllerCompat;
import android.support.v4.media.session.PlaybackStateCompat;
import java.util.function.Consumer;
import org.json.JSONException;
import org.json.JSONObject;

/** Lets the page play the spoken briefing on the phone (31-Dec, KK). It is another remote control for BriefingService, so the
 *  phone, the car and the lock screen always show the same thing. The page is told {state, title, n, of, error}. */
final class Player {
  private final Activity a;
  private final Consumer<String> page;
  private MediaBrowserCompat link;
  private MediaControllerCompat buttons;
  private String wanted, last = "";

  Player(Activity a, Consumer<String> page) { this.a = a; this.page = page; }

  void connect() {
    last = ""; // a page that has just loaded knows nothing yet
    if (link != null) { if (buttons != null) report(); return; }
    link = new MediaBrowserCompat(a, new ComponentName(a, BriefingService.class), new MediaBrowserCompat.ConnectionCallback() {
      @Override public void onConnected() {
        buttons = new MediaControllerCompat(a, link.getSessionToken());
        buttons.registerCallback(new MediaControllerCompat.Callback() {
          @Override public void onPlaybackStateChanged(PlaybackStateCompat s) { report(); }
          @Override public void onMetadataChanged(MediaMetadataCompat m) { report(); }
        });
        report();
        if (wanted != null) { String w = wanted; wanted = null; tell(w); }
      }
      @Override public void onConnectionSuspended() { drop(); }
      @Override public void onConnectionFailed() { drop(); if (wanted != null) { wanted = null; send("error", null, "Couldn't start the briefing. Try again."); } }
    }, null);
    link.connect();
  }
  private void drop() { buttons = null; link = null; }

  void tell(String what) {
    if (what == null) return;
    if (buttons == null) { wanted = what; connect(); return; }
    MediaControllerCompat.TransportControls t = buttons.getTransportControls();
    switch (what) {
      case "start": t.playFromMediaId(BriefingService.ALL, new Bundle()); break;
      case "play": t.play(); break;
      case "pause": t.pause(); break;
      case "next": t.skipToNext(); break;
      case "previous": t.skipToPrevious(); break;
      case "stop": t.stop(); break;
      default:
    }
  }

  /** A conversation with Claude uses the same service, but isn't the briefing: the page then shows no player. */
  private void report() {
    if (buttons == null) return;
    PlaybackStateCompat s = buttons.getPlaybackState(); MediaMetadataCompat m = buttons.getMetadata();
    boolean ours = m != null && BriefingService.BRIEFING.equals(m.getString(MediaMetadataCompat.METADATA_KEY_MEDIA_ID));
    int st = s == null || !ours ? PlaybackStateCompat.STATE_NONE : s.getState();
    String now = st == PlaybackStateCompat.STATE_PLAYING ? "playing" : st == PlaybackStateCompat.STATE_PAUSED ? "paused"
        : st == PlaybackStateCompat.STATE_BUFFERING ? "loading" : st == PlaybackStateCompat.STATE_ERROR ? "error" : "off";
    send(now, m, st == PlaybackStateCompat.STATE_ERROR && s.getErrorMessage() != null ? s.getErrorMessage().toString() : "");
  }

  private void send(String state, MediaMetadataCompat m, String error) {
    try {
      JSONObject j = new JSONObject().put("state", state).put("error", error);
      if (m != null) j.put("title", m.getString(MediaMetadataCompat.METADATA_KEY_TITLE)).put("n", m.getLong(MediaMetadataCompat.METADATA_KEY_TRACK_NUMBER)).put("of", m.getLong(MediaMetadataCompat.METADATA_KEY_NUM_TRACKS));
      String t = j.toString(); if (t.equals(last)) return;
      last = t; android.util.Log.i("KookaburraPlayer", state + " " + j.optLong("n") + "/" + j.optLong("of"));
      page.accept(t);
    } catch (JSONException ignored) { }
  }

  void close() { if (link != null) link.disconnect(); drop(); }
}
