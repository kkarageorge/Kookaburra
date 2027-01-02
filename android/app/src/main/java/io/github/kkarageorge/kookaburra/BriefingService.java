package io.github.kkarageorge.kookaburra;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;
import android.support.v4.media.MediaBrowserCompat;
import android.support.v4.media.MediaDescriptionCompat;
import android.support.v4.media.MediaMetadataCompat;
import android.support.v4.media.session.MediaSessionCompat;
import android.support.v4.media.session.PlaybackStateCompat;
import androidx.annotation.NonNull;
import androidx.core.app.NotificationCompat;
import androidx.media.MediaBrowserServiceCompat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import personal.cartalk.ClaudeTile;

/** Kookaburra as a media app: in Android Auto it sits next to Spotify. Play reads today's briefing out loud,
 *  one point after another, in the phone's own voice; next skips to the next point and previous goes back one (the car's track
 *  buttons too); after a pause the point starts again. The phone app's page plays it through the same service (Player).
 *  A second tab starts voice mode in the Claude app (31-Dec, see personal.cartalk). While that is what the car shows,
 *  play and pause belong to Claude; the briefing and Claude never run at the same time. */
public class BriefingService extends MediaBrowserServiceCompat {
  static final String TAG = "KookaburraAudio";
  static final String ALL = "all";
  static final String TAB_CLAUDE = "tab:claude", TAB_BRIEFING = "tab:briefing";
  static final String ANDROID_AUTO = "com.google.android.projection.gearhead";
  /** Who may browse and play: this app, Android Auto, the phone's own media controls, Bluetooth, Google Assistant. */
  static final Set<String> CALLERS = new HashSet<>(Arrays.asList(
      "io.github.kkarageorge.kookaburra", "com.google.android.projection.gearhead", "com.android.systemui",
      "com.android.bluetooth", "com.google.android.bluetooth", "com.google.android.googlequicksearchbox",
      "com.google.android.carassistant", "com.samsung.android.app.routines", "android"));

  private MediaSessionCompat session;
  private TextToSpeech tts;
  private boolean ttsReady, ttsFailed, waiting; // waiting: the briefing is loaded, the voice isn't yet
  private boolean held;             // paused by a short sound (directions, a message): carry on after it
  private final Handler main = new Handler(Looper.getMainLooper());
  private final ExecutorService io = Executors.newSingleThreadExecutor();
  private Briefing brief;
  private java.time.LocalDate briefDay; // the day it was loaded
  static final String POINT = "point:", BRIEFING = "briefing";
  private final List<Briefing.Point> points = new ArrayList<>();
  private int pos;
  private long saidAt; // when this point started, so previous can tell "again" from "the one before"
  private int state = PlaybackStateCompat.STATE_NONE;
  private AudioManager am;
  private AudioFocusRequest focus;
  private Bitmap art;
  private static BriefingService running;
  private ClaudeTile claude;
  private boolean claudeShown;      // the car shows Claude, not the briefing
  private String afterClaude;       // a briefing asked for during a conversation: starts once Claude has closed
  private long claudeEnded, carConnected;
  private int request;              // a briefing still loading is dropped if something else was asked for since

  @Override public void onCreate() {
    super.onCreate();
    am = getSystemService(AudioManager.class);
    art = BitmapFactory.decodeResource(getResources(), R.mipmap.kookaburra_tile);
    session = new MediaSessionCompat(this, "Kookaburra");
    session.setSessionActivity(PendingIntent.getActivity(this, 0, new Intent(this, MainActivity.class), PendingIntent.FLAG_IMMUTABLE));
    session.setCallback(new MediaSessionCompat.Callback() {
      @Override public void onPlay() {
        if (claudeShown) {
          // Android Auto can press play by itself when a drive starts: that must never open the microphone
          if (claude.getTalking() || android.os.SystemClock.elapsedRealtime() - carConnected > 3000) claude.play();
          return;
        }
        // carry on after a pause; a finished briefing, or one from another day, is loaded fresh
        if (state == PlaybackStateCompat.STATE_PAUSED && !points.isEmpty() && !old()) resume(); else startFrom(ALL);
      }
      @Override public void onPlayFromMediaId(String id, Bundle extras) { startFrom(id); }
      @Override public void onPlayFromSearch(String query, Bundle extras) { // "Hey Google, play Kookaburra", or "play Claude (or Muse) on Kookaburra"
        String q = query == null ? "" : query.toLowerCase(java.util.Locale.ROOT);
        startFrom(q.contains("voice") ? ClaudeTile.BRIEF : q.contains("claude") ? ClaudeTile.NEW : q.contains("muse") ? ClaudeTile.MUSE : ALL);
      }
      @Override public void onPause() { if (claudeShown) claude.stop(); else pause(); }
      @Override public void onStop() { if (claudeShown) claude.stop(); else stopAll(); }
      @Override public void onSkipToNext() { if (!claudeShown) jump(+1); }
      @Override public void onSkipToPrevious() { if (!claudeShown) jump(-1); }
      @Override public void onSkipToQueueItem(long id) { if (!claudeShown && id >= 0 && id < points.size()) { pos = (int) id; speakFromStart(); } }
    });
    setSessionToken(session.getSessionToken());
    setState(PlaybackStateCompat.STATE_NONE, null);
    running = this;
    claude = new ClaudeTile(this, this::claudeChanged);
    newVoice(Voices.engine(this));
  }

  /** Starts the phone's speech app. If the one asked for can't speak English here, the phone's default takes over. */
  private void newVoice(String engine) {
    ttsReady = ttsFailed = false;
    if (tts != null) tts.shutdown();
    TextToSpeech[] t = new TextToSpeech[1];
    t[0] = tts = new TextToSpeech(this, st -> main.post(() -> {
      if (t[0] != tts || running != this) return;
      boolean ok = st == TextToSpeech.SUCCESS;
      if ((!ok || !Voices.apply(this, tts)) && engine != null) { newVoice(null); return; }
      if (!ok) { ttsFailed = true; if (waiting || state == PlaybackStateCompat.STATE_PLAYING) speakFromStart(); return; }
      ttsReady = true;
      android.util.Log.i(TAG, "voice " + Voices.name(tts));
      tts.setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build());
      tts.setOnUtteranceProgressListener(new UtteranceProgressListener() {
        @Override public void onStart(String id) { }
        @Override public void onDone(String id) { main.post(() -> { if (mine(id)) { pos++; speak(); } }); }
        @Override public void onError(String id) { main.post(() -> {
          if (!mine(id)) return;
          // an online voice with no signal (a tunnel): say the same line again with an offline voice
          if (!(Voices.online(tts) && Voices.offline(tts))) pos++;
          speak();
        }); }
        private boolean mine(String id) { return t[0] == tts && state == PlaybackStateCompat.STATE_PLAYING && String.valueOf(pos).equals(id); }
      });
      if (waiting) speakFromStart();
      else if (state == PlaybackStateCompat.STATE_PLAYING) speak(); // the voice was changed in the middle of the briefing
    }), engine);
  }

  static void voiceChanged() { if (running != null) running.newVoice(Voices.engine(running)); }
  static void quiet() { if (running != null && running.state == PlaybackStateCompat.STATE_PLAYING && !running.claudeShown) running.pause(); }

  /** Test copies only: reads three made-up points, because the emulator has no sign-in and so no briefing. */
  static void sayTest() {
    BriefingService s = running; if (s == null) return;
    s.claudeShown = false; s.points.clear();
    s.points.add(new Briefing.Point("a", "First Point", "This is the first made-up point, and it goes on for quite a while so that there is time to skip it before it has finished."));
    s.points.add(new Briefing.Point("b", "Second Point", "This is the second one, which is also long enough to be paused or skipped before it ends."));
    s.points.add(new Briefing.Point("c", "Third Point", "Three."));
    s.queue(null); s.speakFromStart();
  }

  @Override public BrowserRoot onGetRoot(@NonNull String pkg, int uid, Bundle hints) {
    if (!CALLERS.contains(pkg) && uid != android.os.Process.myUid() && uid != android.os.Process.SYSTEM_UID) {
      android.util.Log.i(TAG, "browse refused for " + pkg); return null;
    }
    if (pkg.equals(ANDROID_AUTO)) {
      carConnected = android.os.SystemClock.elapsedRealtime();
      Pins.sync(this);
      // a new drive starts on the briefing, not on yesterday's conversation
      if (claudeShown && !claude.getBusy() && !claude.getStopping() && carConnected - claudeEnded > 600_000) {
        claudeShown = false; setState(PlaybackStateCompat.STATE_NONE, null);
      }
    }
    Bundle style = new Bundle();
    style.putBoolean("android.media.browse.CONTENT_STYLE_SUPPORTED", true);
    style.putInt("android.media.browse.CONTENT_STYLE_PLAYABLE_HINT", 1); // lists: Android Auto's picture tiles are so big that a second row never fits beside the map
    return new BrowserRoot("root", style);
  }

  @Override public void onLoadChildren(@NonNull String parent, @NonNull Result<List<MediaBrowserCompat.MediaItem>> result) {
    // the tabs and Claude's buttons need no signal, so they never wait for the briefing to load
    if (parent.equals("root")) {
      result.sendResult(Arrays.asList(tab(TAB_CLAUDE, "Claude", R.drawable.claude_tab), tab(TAB_BRIEFING, "Briefing", R.drawable.tab_kookaburra)));
      return;
    }
    if (parent.equals(TAB_CLAUDE)) {
      List<MediaBrowserCompat.MediaItem> items = new ArrayList<>();
      for (ClaudeTile.Item i : claude.items()) items.add(item(i.id, i.title, null, picture(i.icon, 256))); // the title says it all
      result.sendResult(items);
      return;
    }
    if (!parent.equals(TAB_BRIEFING)) { result.sendResult(new ArrayList<>()); return; }
    result.detach();
    io.execute(() -> {
      List<MediaBrowserCompat.MediaItem> items = new ArrayList<>();
      try {
        Briefing b = Briefing.load(this);
        main.post(() -> brief = b);
        items.add(item(ALL, b.stale ? "Latest briefing" : "Today's briefing", b.dayTitle));
        items.add(item(ClaudeTile.BRIEF, "Voice briefing", "Claude rings you with it. Say \u201cyep, next\u201d"));
        // tap a point to start from there
        for (int i = 1; i < b.points.size() - 1; i++) items.add(item(POINT + b.points.get(i).id, b.points.get(i).title, i + 1 + " of " + b.points.size()));
      } catch (Api.SignedOut e) {
        items.add(item(ALL, "Sign in needed", e.getMessage()));
      } catch (Exception e) {
        items.add(item(ALL, "Today's briefing", "Couldn't load just now. Tap to try again."));
      }
      result.sendResult(items);
    });
  }

  private MediaBrowserCompat.MediaItem tab(String id, String title, int icon) {
    return new MediaBrowserCompat.MediaItem(new MediaDescriptionCompat.Builder().setMediaId(id).setTitle(title).setIconBitmap(picture(icon, 192)).build(),
        MediaBrowserCompat.MediaItem.FLAG_BROWSABLE);
  }

  private Bitmap picture(int id, int size) {
    Bitmap b = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
    android.graphics.drawable.Drawable d = getDrawable(id);
    d.setBounds(0, 0, size, size); d.draw(new android.graphics.Canvas(b));
    return b;
  }

  /** The setup screen pinned or unpinned a project: redraw Claude's tab on a car screen that is already connected. */
  public static void claudePinsChanged() { if (running != null) running.notifyChildrenChanged(TAB_CLAUDE); }

  private void startClaude(String id) {
    request++; afterClaude = null; waiting = held = false; session.setQueue(null);
    if (tts != null) tts.stop();
    if (focus != null) am.abandonAudioFocusRequest(focus);
    foreground(false);
    state = PlaybackStateCompat.STATE_STOPPED; // the briefing's own state
    claudeShown = true;
    if (!claude.start(id)) { claudeShown = false; setState(PlaybackStateCompat.STATE_ERROR, "That project isn't pinned any more."); return; }
    claudeChanged();
  }

  /** The conversation moved on: show it, or start the briefing that was waiting for it to close. */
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
    PlaybackStateCompat.Builder b = new PlaybackStateCompat.Builder()
        .setActions(PlaybackStateCompat.ACTION_PLAY | PlaybackStateCompat.ACTION_PAUSE | PlaybackStateCompat.ACTION_PLAY_PAUSE
            | PlaybackStateCompat.ACTION_PLAY_FROM_MEDIA_ID | PlaybackStateCompat.ACTION_PLAY_FROM_SEARCH | PlaybackStateCompat.ACTION_STOP)
        .setState(st, PlaybackStateCompat.PLAYBACK_POSITION_UNKNOWN, 0f);
    if (claude.getProblem()) b.setErrorMessage(PlaybackStateCompat.ERROR_CODE_APP_ERROR, claude.getSubtitle());
    session.setPlaybackState(b.build());
    session.setActive(true);
    android.util.Log.i(TAG, "claude " + st);
  }

  private MediaBrowserCompat.MediaItem item(String id, String title, String sub) { return item(id, title, sub, art); }

  private MediaBrowserCompat.MediaItem item(String id, String title, String sub, Bitmap icon) {
    return new MediaBrowserCompat.MediaItem(new MediaDescriptionCompat.Builder().setMediaId(id).setTitle(title).setSubtitle(sub).setIconBitmap(icon).build(),
        MediaBrowserCompat.MediaItem.FLAG_PLAYABLE);
  }

  private void startFrom(String id) {
    if (id.equals(ClaudeTile.BRIEF) && !briefLoaded) { loadVoiceBrief(); return; }
    briefLoaded = false;
    if (id.startsWith(ClaudeTile.PREFIX)) {
      // Claude and Muse both use the microphone: the one that is running closes before the other starts
      if (claude.mustCloseFirst(id)) { claudeShown = true; afterClaude = id; claude.stop(); return; }
      startClaude(id); return;
    }
    if (claudeShown && (claude.getBusy() || claude.getStopping())) { afterClaude = id; claude.stop(); return; }
    claudeShown = false;
    int mine = ++request; waiting = held = false;
    if (tts != null) tts.stop();
    session.setMetadata(new MediaMetadataCompat.Builder().putString(MediaMetadataCompat.METADATA_KEY_MEDIA_ID, BRIEFING)
        .putString(MediaMetadataCompat.METADATA_KEY_TITLE, "Loading your briefing").putBitmap(MediaMetadataCompat.METADATA_KEY_ALBUM_ART, art).build());
    setState(PlaybackStateCompat.STATE_BUFFERING, null);
    io.execute(() -> {
      try {
        Briefing b = Briefing.load(this);
        main.post(() -> { if (mine != request) return; brief = b; briefDay = java.time.LocalDate.now(Briefing.PERTH); points.clear(); points.addAll(b.points); queue(id); speakFromStart(); });
      } catch (Exception e) {
        main.post(() -> { if (mine == request) setState(PlaybackStateCompat.STATE_ERROR, e instanceof Api.SignedOut ? e.getMessage() : "Couldn't load your briefing. Check the phone has signal and try again."); });
      }
    });
  }

  private boolean briefLoaded; // the voice briefing's message is ready, so startFrom can go on to Claude

  /** The voice briefing: load today's points and what KK has said about the briefing, then start Claude with them. */
  private void loadVoiceBrief() {
    int mine = ++request;
    if (tts != null) tts.stop();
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

  /** Lists the points for the car's queue, and starts at the one asked for. */
  private void queue(String id) {
    pos = 0;
    List<MediaSessionCompat.QueueItem> q = new ArrayList<>();
    for (int i = 0; i < points.size(); i++) {
      if ((POINT + points.get(i).id).equals(id)) pos = i;
      q.add(new MediaSessionCompat.QueueItem(new MediaDescriptionCompat.Builder().setMediaId(POINT + points.get(i).id).setTitle(points.get(i).title).build(), i));
    }
    session.setQueueTitle("Today's briefing"); session.setQueue(q);
  }

  private void speakFromStart() {
    if (points.isEmpty()) { setState(PlaybackStateCompat.STATE_ERROR, "Nothing in today's briefing yet."); return; }
    waiting = held = false;
    if (!ttsReady && !ttsFailed) { waiting = true; setState(PlaybackStateCompat.STATE_BUFFERING, null); return; }
    if (!ttsReady) { setState(PlaybackStateCompat.STATE_ERROR, "This phone's text-to-speech isn't ready. Check Settings > Text-to-speech."); return; }
    if (!takeFocus()) { setState(PlaybackStateCompat.STATE_PAUSED, null); return; }
    setState(PlaybackStateCompat.STATE_PLAYING, null);
    foreground(true);
    if (Voices.chosen(this) != null) Voices.apply(this, tts); // back to an online voice if the last drive lost its signal
    speak();
  }

  private void resume() {
    if (pos >= points.size()) pos = 0;
    speakFromStart();
  }

  private void speak() {
    if (pos >= points.size()) { stopAll(); return; }
    meta();
    saidAt = android.os.SystemClock.elapsedRealtime();
    setState(PlaybackStateCompat.STATE_PLAYING, null); // moves the car's queue along
    android.util.Log.i(TAG, "say " + pos + "/" + points.size());
    tts.speak(points.get(pos).text, TextToSpeech.QUEUE_FLUSH, null, String.valueOf(pos));
  }

  private void pause() {
    waiting = held = false;
    if (tts != null) tts.stop();
    setState(PlaybackStateCompat.STATE_PAUSED, null);
    foreground(false);
  }

  private void stopAll() {
    waiting = held = false;
    if (tts != null) tts.stop();
    pos = 0;
    setState(PlaybackStateCompat.STATE_STOPPED, null);
    if (focus != null) am.abandonAudioFocusRequest(focus);
    foreground(false);
    stopSelf();
  }

  private void jump(int dir) {
    if (points.isEmpty()) return;
    if (state == PlaybackStateCompat.STATE_STOPPED) { // finished: back to the last point, or on to the first again
      if (old()) { startFrom(ALL); return; }
      pos = dir < 0 ? points.size() - 1 : 0;
      speakFromStart();
      return;
    }
    boolean playing = state == PlaybackStateCompat.STATE_PLAYING;
    boolean again = dir < 0 && playing && android.os.SystemClock.elapsedRealtime() - saidAt > 4000; // like a music track
    int to = again ? pos : Math.max(0, pos + dir);
    if (to >= points.size()) { stopAll(); return; }
    pos = to;
    if (playing) { tts.stop(); speak(); }
    else if (state == PlaybackStateCompat.STATE_PAUSED && !held) { if (old()) startFrom(ALL); else speakFromStart(); }
    else { meta(); setState(state, null); } // still loading, or waiting for a spoken direction to finish
  }

  /** The briefing in hand is from another day. */
  private boolean old() { return brief != null && !java.time.LocalDate.now(Briefing.PERTH).equals(briefDay); }

  private boolean takeFocus() {
    if (focus == null) focus = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
        .setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
        .setOnAudioFocusChangeListener(ch -> main.post(() -> {
          if (ch == AudioManager.AUDIOFOCUS_GAIN) { if (held && !claudeShown) speakFromStart(); return; }
          if (state != PlaybackStateCompat.STATE_PLAYING || claudeShown) { if (ch == AudioManager.AUDIOFOCUS_LOSS) held = false; return; }
          if (ch == AudioManager.AUDIOFOCUS_LOSS) { pause(); return; }
          tts.stop(); held = true; setState(PlaybackStateCompat.STATE_PAUSED, null);
        })).build();
    return am.requestAudioFocus(focus) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED;
  }

  private void meta() {
    if (pos >= points.size()) return;
    session.setMetadata(new MediaMetadataCompat.Builder()
        .putString(MediaMetadataCompat.METADATA_KEY_MEDIA_ID, BRIEFING)
        .putString(MediaMetadataCompat.METADATA_KEY_TITLE, points.get(pos).title)
        .putString(MediaMetadataCompat.METADATA_KEY_ARTIST, pos + 1 + " of " + points.size())
        .putLong(MediaMetadataCompat.METADATA_KEY_TRACK_NUMBER, pos + 1).putLong(MediaMetadataCompat.METADATA_KEY_NUM_TRACKS, points.size())
        .putString(MediaMetadataCompat.METADATA_KEY_ALBUM, brief == null ? "" : brief.dayTitle)
        .putBitmap(MediaMetadataCompat.METADATA_KEY_ALBUM_ART, art).build());
  }

  private void setState(int st, String error) {
    state = st;
    PlaybackStateCompat.Builder b = new PlaybackStateCompat.Builder()
        .setActions(PlaybackStateCompat.ACTION_PLAY | PlaybackStateCompat.ACTION_PAUSE | PlaybackStateCompat.ACTION_PLAY_PAUSE
            | PlaybackStateCompat.ACTION_PLAY_FROM_MEDIA_ID | PlaybackStateCompat.ACTION_PLAY_FROM_SEARCH | PlaybackStateCompat.ACTION_STOP
            | PlaybackStateCompat.ACTION_SKIP_TO_NEXT | PlaybackStateCompat.ACTION_SKIP_TO_PREVIOUS | PlaybackStateCompat.ACTION_SKIP_TO_QUEUE_ITEM)
        .setActiveQueueItemId(points.isEmpty() ? MediaSessionCompat.QueueItem.UNKNOWN_ID : pos)
        .setState(st, PlaybackStateCompat.PLAYBACK_POSITION_UNKNOWN, 1f);
    if (error != null) b.setErrorMessage(PlaybackStateCompat.ERROR_CODE_APP_ERROR, error);
    session.setPlaybackState(b.build());
    session.setActive(st != PlaybackStateCompat.STATE_NONE && st != PlaybackStateCompat.STATE_STOPPED);
    android.util.Log.i(TAG, "state " + st + (error == null ? "" : " " + error));
  }

  private void foreground(boolean on) {
    if (!on) { stopForeground(STOP_FOREGROUND_DETACH); return; }
    try {
      startService(new Intent(this, BriefingService.class)); // keeps playing after Android Auto lets go of the service
    } catch (Exception ignored) { }
    try {
      NotificationManager nm = getSystemService(NotificationManager.class);
      nm.createNotificationChannel(new NotificationChannel("playback", "Reading the briefing", NotificationManager.IMPORTANCE_LOW));
      Notification n = new NotificationCompat.Builder(this, "playback").setSmallIcon(R.drawable.ic_stat_kookaburra)
          .setContentTitle("Kookaburra").setContentText(brief == null ? "Your briefing" : brief.dayTitle).setLargeIcon(art)
          .setContentIntent(session.getController().getSessionActivity())
          .setStyle(new androidx.media.app.NotificationCompat.MediaStyle().setMediaSession(session.getSessionToken())).build();
      startForeground(7, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK);
    } catch (Exception e) { android.util.Log.w(TAG, "foreground refused: " + e); }
  }

  @Override public int onStartCommand(Intent i, int f, int id) {
    androidx.media.session.MediaButtonReceiver.handleIntent(session, i);
    return START_NOT_STICKY;
  }

  @Override public void onDestroy() {
    if (running == this) running = null;
    claude.release();
    if (tts != null) tts.shutdown();
    session.release(); io.shutdownNow();
    super.onDestroy();
  }
}
