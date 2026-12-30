package io.github.kkarageorge.talk;

import android.app.PendingIntent;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Bundle;
import android.support.v4.media.MediaBrowserCompat;
import android.support.v4.media.MediaDescriptionCompat;
import android.support.v4.media.MediaMetadataCompat;
import android.support.v4.media.session.MediaSessionCompat;
import android.support.v4.media.session.PlaybackStateCompat;
import androidx.annotation.NonNull;
import androidx.media.MediaBrowserServiceCompat;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** The app's place in Android Auto, next to the music apps: one item, "Talk to Claude", which starts the call.
 *  Android Auto then puts its own call screen on top. */
public class CarService extends MediaBrowserServiceCompat {
  static final String TAG = "TalkCar", TALK = "talk";
  static boolean test; // emulator check only
  /** Who may browse and play: this app, Android Auto, the phone's own media controls, Bluetooth, Google Assistant. */
  static final Set<String> CALLERS = new HashSet<>(Arrays.asList(
      "io.github.kkarageorge.talk", "com.google.android.projection.gearhead", "com.android.systemui",
      "com.android.bluetooth", "com.google.android.bluetooth", "com.google.android.googlequicksearchbox",
      "com.google.android.carassistant", "com.samsung.android.app.routines", "android"));

  private MediaSessionCompat session;
  private Bitmap art;

  @Override public void onCreate() {
    super.onCreate();
    art = BitmapFactory.decodeResource(getResources(), R.mipmap.ic_launcher);
    session = new MediaSessionCompat(this, "Talk");
    session.setSessionActivity(PendingIntent.getActivity(this, 0, new Intent(this, MainActivity.class).putExtra("look", true), PendingIntent.FLAG_IMMUTABLE));
    session.setCallback(new MediaSessionCompat.Callback() {
      @Override public void onPlay() { talk(); }
      @Override public void onPlayFromMediaId(String id, Bundle extras) { talk(); }
      @Override public void onPlayFromSearch(String query, Bundle extras) { talk(); } // "Hey Google, play Cockatoo"
      @Override public void onStop() { state(PlaybackStateCompat.STATE_STOPPED, null); }
    });
    setSessionToken(session.getSessionToken());
    session.setMetadata(new MediaMetadataCompat.Builder().putString(MediaMetadataCompat.METADATA_KEY_TITLE, "Talk to Claude")
        .putString(MediaMetadataCompat.METADATA_KEY_ARTIST, "Press play to call").putBitmap(MediaMetadataCompat.METADATA_KEY_ALBUM_ART, art).build());
    state(PlaybackStateCompat.STATE_NONE, null);
  }

  @Override public BrowserRoot onGetRoot(@NonNull String pkg, int uid, Bundle hints) {
    if (!CALLERS.contains(pkg) && uid != android.os.Process.myUid() && uid != android.os.Process.SYSTEM_UID) {
      android.util.Log.i(TAG, "browse refused for " + pkg); return null;
    }
    return new BrowserRoot("root", null);
  }

  @Override public void onLoadChildren(@NonNull String parent, @NonNull Result<List<MediaBrowserCompat.MediaItem>> result) {
    String p = TalkService.problem(this);
    result.sendResult(Collections.singletonList(new MediaBrowserCompat.MediaItem(new MediaDescriptionCompat.Builder().setMediaId(TALK)
        .setTitle("Talk to Claude").setSubtitle(p == null ? "Hands-free, like a phone call" : p).setIconBitmap(art).build(), MediaBrowserCompat.MediaItem.FLAG_PLAYABLE)));
  }

  private void talk() {
    String problem = TalkService.start(this);
    state(problem == null ? PlaybackStateCompat.STATE_PAUSED : PlaybackStateCompat.STATE_ERROR, problem);
  }

  private void state(int st, String error) {
    PlaybackStateCompat.Builder b = new PlaybackStateCompat.Builder()
        .setActions(PlaybackStateCompat.ACTION_PLAY | PlaybackStateCompat.ACTION_PLAY_PAUSE | PlaybackStateCompat.ACTION_PLAY_FROM_MEDIA_ID
            | PlaybackStateCompat.ACTION_PLAY_FROM_SEARCH | PlaybackStateCompat.ACTION_STOP)
        .setState(st, PlaybackStateCompat.PLAYBACK_POSITION_UNKNOWN, 1f);
    if (error != null) b.setErrorMessage(PlaybackStateCompat.ERROR_CODE_APP_ERROR, error);
    session.setPlaybackState(b.build());
    session.setActive(st != PlaybackStateCompat.STATE_NONE && st != PlaybackStateCompat.STATE_STOPPED);
    android.util.Log.i(TAG, "state " + st + (error == null ? "" : " " + error));
  }

  @Override public int onStartCommand(Intent i, int f, int id) {
    if (test) { test = false; state(PlaybackStateCompat.STATE_PAUSED, null); TalkTest.beHeard(); }
    androidx.media.session.MediaButtonReceiver.handleIntent(session, i);
    return START_NOT_STICKY;
  }

  @Override public void onDestroy() { session.release(); super.onDestroy(); }
}
