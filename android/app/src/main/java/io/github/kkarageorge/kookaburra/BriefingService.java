package io.github.kkarageorge.kookaburra;

import android.app.PendingIntent;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.support.v4.media.MediaBrowserCompat;
import android.support.v4.media.MediaDescriptionCompat;
import android.support.v4.media.MediaMetadataCompat;
import android.support.v4.media.session.MediaSessionCompat;
import android.support.v4.media.session.PlaybackStateCompat;
import androidx.annotation.NonNull;
import androidx.media.MediaBrowserServiceCompat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import personal.cartalk.ClaudeTile;

/** Kookaburra as a media app: in Android Auto it sits next to Spotify. Its tiles start voice mode in the Claude app
 *  (31-Dec, see personal.cartalk), and the voice briefing is Claude ringing KK with today's rundown (VoiceBrief).
 *  2-Jan-2027, KK: the briefing the phone's own voice used to read out here is retired; voice mode is the only spoken
 *  briefing. Nothing in this service speaks or opens the microphone by itself. */
public class BriefingService extends MediaBrowserServiceCompat {
  static final String TAG = "KookaburraAudio";
  static final String TAB_CLAUDE = "tab:claude", TAB_BRIEFING = "tab:briefing";
  static final String ANDROID_AUTO = "com.google.android.projection.gearhead";
  /** Who may browse and play: this app, Android Auto, the phone's own media controls, Bluetooth, Google Assistant. */
  static final Set<String> CALLERS = new HashSet<>(Arrays.asList(
      "io.github.kkarageorge.kookaburra", "com.google.android.projection.gearhead", "com.android.systemui",
      "com.android.bluetooth", "com.google.android.bluetooth", "com.google.android.googlequicksearchbox",
      "com.google.android.carassistant", "com.samsung.android.app.routines", "android"));

  private MediaSessionCompat session;
  private final Handler main = new Handler(Looper.getMainLooper());
  private final ExecutorService io = Executors.newSingleThreadExecutor();
  private Bitmap art;
  private static BriefingService running;
  private ClaudeTile claude;
  private boolean claudeShown;      // the car shows a conversation
  private String afterClaude;       // asked for while the other voice app was talking: starts once that has closed
  private long claudeEnded, carConnected;
  private int request;              // a voice briefing still loading is dropped if something else was asked for since
  private boolean briefLoaded;      // the voice briefing's message is ready, so startFrom can go on to Claude

  @Override public void onCreate() {
    super.onCreate();
    art = BitmapFactory.decodeResource(getResources(), R.mipmap.kookaburra_tile);
    session = new MediaSessionCompat(this, "Kookaburra");
    session.setSessionActivity(PendingIntent.getActivity(this, 0, new Intent(this, MainActivity.class), PendingIntent.FLAG_IMMUTABLE));
    session.setCallback(new MediaSessionCompat.Callback() {
      @Override public void onPlay() {
        // Android Auto can press play by itself when a drive starts: that must never open the microphone.
        // With no conversation on the screen there is nothing to carry on, so it does nothing.
        if (!claudeShown) return;
        if (claude.getTalking() || !justConnected()) claude.play();
      }
      @Override public void onPlayFromMediaId(String id, Bundle extras) { startFrom(id); }
      @Override public void onPlayFromSearch(String query, Bundle extras) { // "Hey Google, play Kookaburra", or "play Claude (or Muse) on Kookaburra"
        String q = query == null ? "" : query.toLowerCase(java.util.Locale.ROOT).trim();
        // 2-Jan-2027 KK: "stop autoplay when the car starts". Android Auto sends an empty search by itself as a drive starts;
        // a blank search in the first minute after the car connects starts nothing. A spoken "play Claude/Muse/voice briefing" still works.
        if ((q.isEmpty() || q.equals("kookaburra")) && justConnected()) { android.util.Log.i(TAG, "blank play on connect ignored"); return; }
        startFrom(q.contains("claude") ? ClaudeTile.NEW : q.contains("muse") ? ClaudeTile.MUSE : ClaudeTile.BRIEF);
      }
      @Override public void onPause() { if (claudeShown) claude.stop(); }
      @Override public void onStop() { if (claudeShown) claude.stop(); }
    });
    setSessionToken(session.getSessionToken());
    setState(PlaybackStateCompat.STATE_NONE, null);
    running = this;
    claude = new ClaudeTile(this, this::claudeChanged);
  }

  /** The first minute after Android Auto connects, when the car presses play or searches by itself. */
  private boolean justConnected() { return android.os.SystemClock.elapsedRealtime() - carConnected < 60_000; }

  @Override public BrowserRoot onGetRoot(@NonNull String pkg, int uid, Bundle hints) {
    if (!CALLERS.contains(pkg) && uid != android.os.Process.myUid() && uid != android.os.Process.SYSTEM_UID) {
      android.util.Log.i(TAG, "browse refused for " + pkg); return null;
    }
    if (pkg.equals(ANDROID_AUTO)) {
      carConnected = android.os.SystemClock.elapsedRealtime();
      Pins.sync(this);
      // a new drive starts on the menu, not on yesterday's conversation
      if (claudeShown && !claude.getBusy() && !claude.getStopping() && carConnected - claudeEnded > 600_000) {
        claudeShown = false; setState(PlaybackStateCompat.STATE_NONE, null);
      }
    }
    Bundle style = new Bundle();
    style.putBoolean("android.media.browse.CONTENT_STYLE_SUPPORTED", true);
    style.putInt("android.media.browse.CONTENT_STYLE_PLAYABLE_HINT", 1); // lists: Android Auto's picture tiles are so big that a second row never fits beside the map
    return new BrowserRoot("root", style);
  }

  /** Every tile is fixed, so the menu needs no signal and never waits. */
  @Override public void onLoadChildren(@NonNull String parent, @NonNull Result<List<MediaBrowserCompat.MediaItem>> result) {
    List<MediaBrowserCompat.MediaItem> items = new ArrayList<>();
    if (parent.equals("root")) {
      items.add(tab(TAB_CLAUDE, "Claude", R.drawable.claude_tab)); items.add(tab(TAB_BRIEFING, "Briefing", R.drawable.tab_kookaburra));
    } else if (parent.equals(TAB_CLAUDE)) {
      for (ClaudeTile.Item i : claude.items()) items.add(item(i.id, i.title, null, picture(i.icon, 256))); // the title says it all
    } else if (parent.equals(TAB_BRIEFING)) {
      items.add(item(ClaudeTile.BRIEF, "Voice briefing", "Claude rings you with it. Say \u201cyep, next\u201d", art));
    }
    result.sendResult(items);
  }

  private MediaBrowserCompat.MediaItem tab(String id, String title, int icon) {
    return new MediaBrowserCompat.MediaItem(new MediaDescriptionCompat.Builder().setMediaId(id).setTitle(title).setIconBitmap(picture(icon, 192)).build(),
        MediaBrowserCompat.MediaItem.FLAG_BROWSABLE);
  }

  private MediaBrowserCompat.MediaItem item(String id, String title, String sub, Bitmap icon) {
    return new MediaBrowserCompat.MediaItem(new MediaDescriptionCompat.Builder().setMediaId(id).setTitle(title).setSubtitle(sub).setIconBitmap(icon).build(),
        MediaBrowserCompat.MediaItem.FLAG_PLAYABLE);
  }

  private Bitmap picture(int id, int size) {
    Bitmap b = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
    android.graphics.drawable.Drawable d = getDrawable(id);
    d.setBounds(0, 0, size, size); d.draw(new android.graphics.Canvas(b));
    return b;
  }

  /** The setup screen pinned or unpinned a project: redraw Claude's tab on a car screen that is already connected. */
  public static void claudePinsChanged() { if (running != null) running.notifyChildrenChanged(TAB_CLAUDE); }

  private void startFrom(String asked) {
    // a tile from the retired read-aloud briefing ("all", "point:..."), still on a car screen that hasn't redrawn: the voice briefing
    String id = asked != null && asked.startsWith(ClaudeTile.PREFIX) ? asked : ClaudeTile.BRIEF;
    if (id.equals(ClaudeTile.BRIEF) && !briefLoaded) { loadVoiceBrief(); return; }
    briefLoaded = false;
    // Claude and Muse both use the microphone: the one that is running closes before the other starts
    if (claude.mustCloseFirst(id)) { claudeShown = true; afterClaude = id; claude.stop(); return; }
    startClaude(id);
  }

  private void startClaude(String id) {
    request++; afterClaude = null;
    claudeShown = true;
    if (!claude.start(id)) { claudeShown = false; setState(PlaybackStateCompat.STATE_ERROR, "That project isn't pinned any more."); return; }
    claudeChanged();
  }

  /** The conversation moved on: show it, or start what was waiting for it to close. */
  private void claudeChanged() {
    if (!claudeShown || claude == null) return;
    if (!claude.getBusy()) claudeEnded = android.os.SystemClock.elapsedRealtime();
    if (afterClaude != null && !claude.getBusy() && !claude.getStopping()) { String id = afterClaude; afterClaude = null; startFrom(id); return; }
    int st = claude.getTalking() ? PlaybackStateCompat.STATE_PLAYING : claude.getStarting() ? PlaybackStateCompat.STATE_BUFFERING
        : claude.getProblem() ? PlaybackStateCompat.STATE_ERROR : PlaybackStateCompat.STATE_PAUSED;
    session.setMetadata(new MediaMetadataCompat.Builder()
        .putString(MediaMetadataCompat.METADATA_KEY_TITLE, claude.getTitle())
        .putString(MediaMetadataCompat.METADATA_KEY_ARTIST, claude.getSubtitle())
        .putBitmap(MediaMetadataCompat.METADATA_KEY_ALBUM_ART, picture(claude.getArt(), 320)).build());
    PlaybackStateCompat.Builder b = new PlaybackStateCompat.Builder().setActions(ACTIONS)
        .setState(st, PlaybackStateCompat.PLAYBACK_POSITION_UNKNOWN, 0f);
    if (claude.getProblem()) b.setErrorMessage(PlaybackStateCompat.ERROR_CODE_APP_ERROR, claude.getSubtitle());
    session.setPlaybackState(b.build());
    session.setActive(true);
    android.util.Log.i(TAG, "claude " + st);
  }

  /** The voice briefing: load today's points and what KK has said about the briefing, then start Claude with them. */
  private void loadVoiceBrief() {
    int mine = ++request;
    session.setMetadata(new MediaMetadataCompat.Builder().putString(MediaMetadataCompat.METADATA_KEY_TITLE, "Voice briefing")
        .putString(MediaMetadataCompat.METADATA_KEY_ARTIST, "Loading today's briefing").putBitmap(MediaMetadataCompat.METADATA_KEY_ALBUM_ART, art).build());
    setState(PlaybackStateCompat.STATE_BUFFERING, null);
    io.execute(() -> {
      try {
        String p = VoiceBrief.load(this);
        main.post(() -> { if (mine != request) return; claude.setBriefing(p); briefLoaded = true; startFrom(ClaudeTile.BRIEF); });
      } catch (Exception e) {
        main.post(() -> { if (mine == request) setState(PlaybackStateCompat.STATE_ERROR, e instanceof Api.SignedOut ? e.getMessage() : "Couldn't load your briefing. Check the phone has signal and try again."); });
      }
    });
  }

  static final long ACTIONS = PlaybackStateCompat.ACTION_PLAY | PlaybackStateCompat.ACTION_PAUSE | PlaybackStateCompat.ACTION_PLAY_PAUSE
      | PlaybackStateCompat.ACTION_PLAY_FROM_MEDIA_ID | PlaybackStateCompat.ACTION_PLAY_FROM_SEARCH | PlaybackStateCompat.ACTION_STOP;

  /** What the car shows while no conversation is running: nothing, loading the voice briefing, or why it couldn't start. */
  private void setState(int st, String error) {
    PlaybackStateCompat.Builder b = new PlaybackStateCompat.Builder().setActions(ACTIONS)
        .setState(st, PlaybackStateCompat.PLAYBACK_POSITION_UNKNOWN, 0f);
    if (error != null) b.setErrorMessage(PlaybackStateCompat.ERROR_CODE_APP_ERROR, error);
    session.setPlaybackState(b.build());
    session.setActive(st != PlaybackStateCompat.STATE_NONE && st != PlaybackStateCompat.STATE_STOPPED);
    android.util.Log.i(TAG, "state " + st + (error == null ? "" : " " + error));
  }

  @Override public int onStartCommand(Intent i, int f, int id) {
    androidx.media.session.MediaButtonReceiver.handleIntent(session, i);
    return START_NOT_STICKY;
  }

  @Override public void onDestroy() {
    if (running == this) running = null;
    claude.release();
    session.release(); io.shutdownNow();
    super.onDestroy();
  }
}
