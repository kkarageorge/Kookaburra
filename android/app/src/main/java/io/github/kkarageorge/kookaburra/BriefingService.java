package io.github.kkarageorge.kookaburra;

import android.app.NotificationChannel;
import android.app.NotificationManager;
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
import androidx.core.app.NotificationCompat;
import androidx.core.app.NotificationManagerCompat;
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
  static final String GROUP = "android.media.browse.CONTENT_STYLE_GROUP_TITLE_HINT"; // Android Auto's name for a heading in a list
  static final String HELPER_OFF = "Helper is off, fix when parked";
  static final int HELPER_NOTE = 46;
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
  private String afterClaude;       // asked for while something else was running: starts once that has closed
  private long claudeEnded, carConnected, stateSince;
  private int request;              // a briefing still loading is dropped if something else was asked for since
  private String loading;           // the briefing (or week ahead) that is being fetched, before Claude is opened
  private String again;             // what play starts when nothing has reached Claude: a briefing that was stopped or didn't load

  @Override public void onCreate() {
    super.onCreate();
    art = BitmapFactory.decodeResource(getResources(), R.mipmap.kookaburra_tile);
    session = new MediaSessionCompat(this, "Kookaburra");
    session.setSessionActivity(PendingIntent.getActivity(this, 0, new Intent(this, MainActivity.class), PendingIntent.FLAG_IMMUTABLE));
    session.setCallback(new MediaSessionCompat.Callback() {
      @Override public void onPlay() {
        // Android Auto can press play by itself when a drive starts: that must never open the microphone.
        // With no conversation on the screen there is nothing to carry on, unless a briefing was stopped or failed while loading.
        if (loading != null) return;
        if (!claudeShown) { if (again != null && !justConnected()) startFrom(again); return; }
        if (claude.getTalking() || !justConnected()) claude.play();
      }
      @Override public void onPlayFromMediaId(String id, Bundle extras) { startFrom(id); }
      @Override public void onPlayFromSearch(String query, Bundle extras) { // "Hey Google, play Kookaburra", or "play Claude (or Muse) on Kookaburra"
        String q = query == null ? "" : query.toLowerCase(java.util.Locale.ROOT).trim();
        // 2-Jan-2027 KK: "stop autoplay when the car starts". Android Auto sends an empty search by itself as a drive starts;
        // a blank search in the first minute after the car connects starts nothing. A spoken "play Claude/Muse/voice briefing" still works.
        if ((q.isEmpty() || q.equals("kookaburra")) && justConnected()) { android.util.Log.i(TAG, "blank play on connect ignored"); return; }
        String project = claude.projectSaid(q);
        startFrom(project != null ? project : q.contains("week ahead") ? ClaudeTile.WEEK : q.contains("carry on") || q.contains("keep talking") ? ClaudeTile.CURRENT
            : q.contains("claude") ? ClaudeTile.NEW : q.contains("muse") ? ClaudeTile.MUSE : ClaudeTile.BRIEF);
      }
      @Override public void onPause() { halt(); }
      @Override public void onStop() { halt(); }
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
      newDrive(carConnected);
      // the helper takes a moment to start with the app, so look again before saying it's off
      main.removeCallbacks(helperCheck); main.postDelayed(helperCheck, 20_000);
    }
    Bundle style = new Bundle();
    style.putBoolean("android.media.browse.CONTENT_STYLE_SUPPORTED", true);
    style.putInt("android.media.browse.CONTENT_STYLE_PLAYABLE_HINT", 1); // lists: Android Auto's picture tiles are so big that a second row never fits beside the map
    return new BrowserRoot("root", style);
  }

  /** A new drive starts on the menu: not on yesterday's conversation, and not on an error from the last drive. */
  private void newDrive(long now) {
    if (loading != null || claude.getBusy() || claude.getStopping()) return;
    boolean old = claudeShown && !claude.getProblem() ? now - claudeEnded > 600_000 : now - stateSince > 60_000;
    if (!old) return;
    claudeShown = false; again = null; setState(PlaybackStateCompat.STATE_NONE, null);
  }

  /** Test copies only: the car connects eleven minutes from now. */
  static void testNewDrive() { if (running != null) running.newDrive(android.os.SystemClock.elapsedRealtime() + 660_000); }

  private final Runnable helperCheck = () -> { if (!claude.getHelperOn()) { claudePinsChanged(); tellHelperOff(); } };

  /** Quiet, and on the phone only: Android Auto shows no notification that isn't a message. */
  private void tellHelperOff() {
    NotificationManager nm = getSystemService(NotificationManager.class);
    nm.createNotificationChannel(new NotificationChannel("helper", "Claude in the car needs fixing", NotificationManager.IMPORTANCE_LOW));
    PendingIntent open = PendingIntent.getActivity(this, 4, new Intent(this, personal.cartalk.ClaudeSetup.class), PendingIntent.FLAG_IMMUTABLE);
    try {
      NotificationManagerCompat.from(this).notify(HELPER_NOTE, new NotificationCompat.Builder(this, "helper").setSmallIcon(R.drawable.ic_stat_kookaburra)
          .setContentTitle("The car helper is off").setContentText("When parked, tap to turn it back on").setContentIntent(open).setAutoCancel(true).setOnlyAlertOnce(true).build());
    } catch (SecurityException e) { android.util.Log.w(TAG, "notifications are off for Kookaburra"); }
  }

  /** The accessibility helper went on or off: the first row of each tab says so. */
  public static void helperChanged() {
    BriefingService s = running; if (s == null || s.claude == null) return;
    if (s.claude.getHelperOn()) NotificationManagerCompat.from(s).cancel(HELPER_NOTE);
    claudePinsChanged();
  }

  /** Nothing here waits for signal: what changes by the day was saved earlier (CarDay, Pins). */
  @Override public void onLoadChildren(@NonNull String parent, @NonNull Result<List<MediaBrowserCompat.MediaItem>> result) {
    List<MediaBrowserCompat.MediaItem> items = new ArrayList<>();
    if (parent.equals("root")) {
      items.add(tab(TAB_BRIEFING, "Briefing", R.drawable.tab_kookaburra)); items.add(tab(TAB_CLAUDE, "Talk", R.drawable.claude_tab));
    } else if (parent.equals(TAB_CLAUDE)) {
      for (ClaudeTile.Item i : claude.items(CarDay.off(this))) items.add(item(i.id, i.title, items.isEmpty() && !claude.getHelperOn() ? HELPER_OFF : i.sub, picture(i.icon, 256), i.group));
    } else if (parent.equals(TAB_BRIEFING)) {
      items.add(item(ClaudeTile.BRIEF, "Today\u2019s briefing", claude.getHelperOn() ? "Say \u201cyep, next\u201d to move on" : HELPER_OFF, art, null));
      if (CarDay.week(this)) items.add(item(ClaudeTile.WEEK, "Week ahead", "What\u2019s coming up", picture(R.drawable.car_week, 256), null));
    }
    result.sendResult(items);
  }

  private MediaBrowserCompat.MediaItem tab(String id, String title, int icon) {
    return new MediaBrowserCompat.MediaItem(new MediaDescriptionCompat.Builder().setMediaId(id).setTitle(title).setIconBitmap(picture(icon, 192)).build(),
        MediaBrowserCompat.MediaItem.FLAG_BROWSABLE);
  }

  /** Rows next to each other with the same [group] get it as a heading above them. */
  private MediaBrowserCompat.MediaItem item(String id, String title, String sub, Bitmap icon, String group) {
    Bundle x = new Bundle(); if (group != null) x.putString(GROUP, group);
    return new MediaBrowserCompat.MediaItem(new MediaDescriptionCompat.Builder().setExtras(x).setMediaId(id).setTitle(title).setSubtitle(sub).setIconBitmap(icon).build(),
        MediaBrowserCompat.MediaItem.FLAG_PLAYABLE);
  }

  private Bitmap picture(int id, int size) {
    Bitmap b = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
    android.graphics.drawable.Drawable d = id == R.drawable.muse_talk ? claude.museIcon() : null; // Muse's own icon, from the app itself
    if (d == null) d = getDrawable(id);
    d.setBounds(0, 0, size, size); d.draw(new android.graphics.Canvas(b));
    return b;
  }

  /** The projects, the day or the helper changed: redraw both tabs on a car screen that is already connected. */
  public static void claudePinsChanged() { if (running != null) { running.notifyChildrenChanged(TAB_CLAUDE); running.notifyChildrenChanged(TAB_BRIEFING); } }

  /** Pause or stop: whatever is loading, waiting or talking ends. */
  private void halt() {
    String was = loading;
    afterClaude = null;
    if (was != null) { loading = null; request++; }
    if (claudeShown && claude.getBusy()) { claude.stop(); return; }
    if (was == null) return;
    claudeShown = false; again = was;
    show(nameOf(was) + " stopped", "Play to start", was);
    setState(PlaybackStateCompat.STATE_PAUSED, null);
  }

  private static String nameOf(String id) { return ClaudeTile.WEEK.equals(id) ? "Week ahead" : "Briefing"; }

  private void show(String title, String sub, String id) {
    session.setMetadata(new MediaMetadataCompat.Builder().putString(MediaMetadataCompat.METADATA_KEY_TITLE, title)
        .putString(MediaMetadataCompat.METADATA_KEY_ARTIST, sub)
        .putBitmap(MediaMetadataCompat.METADATA_KEY_ALBUM_ART, ClaudeTile.WEEK.equals(id) ? picture(R.drawable.car_week, 320) : art).build());
  }

  private void startFrom(String asked) {
    // a tile from the retired read-aloud briefing ("all", "point:..."), still on a car screen that hasn't redrawn: the voice briefing
    String id = asked != null && asked.startsWith(ClaudeTile.PREFIX) ? asked : ClaudeTile.BRIEF;
    if (claudeShown && loading == null && claude.getBusy() && !claude.mustCloseFirst(id)) { claudeChanged(); return; } // it is already running
    if (id.equals(ClaudeTile.BRIEF) || id.equals(ClaudeTile.WEEK)) { load(id); return; }
    begin(id);
  }

  /** Only one conversation at a time has the microphone: the one that is running closes before the next one starts. */
  private void begin(String id) {
    loading = null; again = null;
    if (claude.mustCloseFirst(id)) { claudeShown = true; request++; afterClaude = id; claude.stop(); claudeChanged(); return; }
    startClaude(id);
  }

  private void startClaude(String id) {
    request++; afterClaude = null;
    claudeShown = true;
    if (!claude.start(id)) { claudeShown = false; setState(PlaybackStateCompat.STATE_ERROR, "That project isn't pinned any more. Pick another one from the list"); return; }
    claudeChanged();
  }

  /** The conversation moved on: show it, or start what was waiting for it to close. */
  private void claudeChanged() {
    if (!claudeShown || claude == null) return;
    if (!claude.getBusy()) claudeEnded = android.os.SystemClock.elapsedRealtime();
    if (loading != null) return; // the car shows that the briefing is loading
    if (afterClaude != null && !claude.getBusy() && !claude.getStopping()) { String id = afterClaude; afterClaude = null; startClaude(id); return; }
    int st = claude.getTalking() ? PlaybackStateCompat.STATE_PLAYING : claude.getStarting() ? PlaybackStateCompat.STATE_BUFFERING
        : claude.getProblem() ? PlaybackStateCompat.STATE_ERROR : PlaybackStateCompat.STATE_PAUSED;
    personal.cartalk.core.CarWords.Words words = claude.words(afterClaude);
    session.setMetadata(new MediaMetadataCompat.Builder()
        .putString(MediaMetadataCompat.METADATA_KEY_TITLE, words.getTitle())
        .putString(MediaMetadataCompat.METADATA_KEY_ARTIST, words.getSubtitle())
        .putBitmap(MediaMetadataCompat.METADATA_KEY_ALBUM_ART, picture(claude.getArt(), 320)).build());
    PlaybackStateCompat.Builder b = new PlaybackStateCompat.Builder().setActions(ACTIONS)
        .setState(st, PlaybackStateCompat.PLAYBACK_POSITION_UNKNOWN, 0f);
    if (claude.getProblem()) b.setErrorMessage(PlaybackStateCompat.ERROR_CODE_APP_ERROR, words.getSubtitle());
    stateSince = android.os.SystemClock.elapsedRealtime();
    session.setPlaybackState(b.build());
    session.setActive(true);
    android.util.Log.i(TAG, "claude " + st);
  }

  /** The briefing or the week ahead: fetch what to say and what KK has said about it, then start Claude with that. */
  private void load(String id) {
    int mine = ++request;
    loading = id; again = null; afterClaude = null;
    show(nameOf(id), "Loading", id);
    setState(PlaybackStateCompat.STATE_BUFFERING, null);
    io.execute(() -> {
      try {
        String p = id.equals(ClaudeTile.WEEK) ? VoiceBrief.loadWeek(this) : VoiceBrief.load(this);
        main.post(() -> { if (mine != request) return; claude.setBriefing(p); begin(id); });
      } catch (Exception e) {
        main.post(() -> {
          if (mine != request) return;
          loading = null;
          if (claudeShown && claude.getBusy()) { claudeChanged(); return; } // the conversation before it is still going
          claudeShown = false; again = id;
          show(nameOf(id) + " didn\u2019t load", "Play to try again", id);
          setState(PlaybackStateCompat.STATE_ERROR, e instanceof Api.SignedOut ? e.getMessage() : "Couldn't load it, maybe no signal. Tap to try again");
        });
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
    stateSince = android.os.SystemClock.elapsedRealtime();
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
