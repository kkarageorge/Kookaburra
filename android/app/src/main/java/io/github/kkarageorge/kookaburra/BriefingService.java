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

/** Kookaburra as a media app: in Android Auto it sits next to Spotify. Play reads today's briefing out loud,
 *  one section after another; next and previous jump between sections; pause stops at the current sentence. */
public class BriefingService extends MediaBrowserServiceCompat {
  static final String TAG = "KookaburraAudio";
  static final String ALL = "all", TALK = "talk";
  static boolean testTalk; // emulator check only
  /** Who may browse and play: this app, Android Auto, the phone's own media controls, Bluetooth, Google Assistant. */
  static final Set<String> CALLERS = new HashSet<>(Arrays.asList(
      "io.github.kkarageorge.kookaburra", "com.google.android.projection.gearhead", "com.android.systemui",
      "com.android.bluetooth", "com.google.android.bluetooth", "com.google.android.googlequicksearchbox",
      "com.google.android.carassistant", "com.samsung.android.app.routines", "android"));

  private MediaSessionCompat session;
  private TextToSpeech tts;
  private boolean ttsReady;
  private final Handler main = new Handler(Looper.getMainLooper());
  private final ExecutorService io = Executors.newSingleThreadExecutor();
  private Briefing brief;
  private final List<String> lines = new ArrayList<>();
  private final List<Integer> sectionStart = new ArrayList<>();
  private final List<String> sectionTitle = new ArrayList<>();
  private int pos;
  private boolean talkLast; // the last thing picked was Talk to Claude, so Play starts it again
  private int state = PlaybackStateCompat.STATE_NONE;
  private AudioManager am;
  private AudioFocusRequest focus;
  private Bitmap art;

  @Override public void onCreate() {
    super.onCreate();
    am = getSystemService(AudioManager.class);
    art = BitmapFactory.decodeResource(getResources(), R.mipmap.ic_launcher);
    session = new MediaSessionCompat(this, "Kookaburra");
    session.setSessionActivity(PendingIntent.getActivity(this, 0, new Intent(this, MainActivity.class), PendingIntent.FLAG_IMMUTABLE));
    session.setCallback(new MediaSessionCompat.Callback() {
      @Override public void onPlay() { if (talkLast) talk(); else if (lines.isEmpty()) startFrom(ALL); else resume(); }
      @Override public void onPlayFromMediaId(String id, Bundle extras) { startFrom(id); }
      @Override public void onPlayFromSearch(String query, Bundle extras) { // "Hey Google, play Kookaburra", or "play Claude on Kookaburra"
        startFrom(query != null && query.toLowerCase(java.util.Locale.ROOT).matches(".*\\b(claude|cloud|talk)\\b.*") ? TALK : ALL);
      }
      @Override public void onPause() { pause(); }
      @Override public void onStop() { stopAll(); }
      @Override public void onSkipToNext() { jump(+1); }
      @Override public void onSkipToPrevious() { jump(-1); }
    });
    setSessionToken(session.getSessionToken());
    setState(PlaybackStateCompat.STATE_NONE, null);
    tts = new TextToSpeech(this, st -> {
      ttsReady = st == TextToSpeech.SUCCESS;
      if (!ttsReady) return;
      tts.setLanguage(new java.util.Locale("en", "AU"));
      tts.setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build());
      tts.setOnUtteranceProgressListener(new UtteranceProgressListener() {
        @Override public void onStart(String id) { }
        @Override public void onDone(String id) { main.post(() -> { if (state == PlaybackStateCompat.STATE_PLAYING && String.valueOf(pos).equals(id)) { pos++; speak(); } }); }
        @Override public void onError(String id) { main.post(() -> { if (state == PlaybackStateCompat.STATE_PLAYING && String.valueOf(pos).equals(id)) { pos++; speak(); } }); }
      });
    });
  }

  @Override public BrowserRoot onGetRoot(@NonNull String pkg, int uid, Bundle hints) {
    if (!CALLERS.contains(pkg) && uid != android.os.Process.myUid() && uid != android.os.Process.SYSTEM_UID) {
      android.util.Log.i(TAG, "browse refused for " + pkg); return null;
    }
    return new BrowserRoot("root", null);
  }

  @Override public void onLoadChildren(@NonNull String parent, @NonNull Result<List<MediaBrowserCompat.MediaItem>> result) {
    result.detach();
    io.execute(() -> {
      List<MediaBrowserCompat.MediaItem> items = new ArrayList<>();
      items.add(item(TALK, "Talk to Claude", "Hands-free, like a phone call"));
      try {
        Briefing b = Briefing.load(this);
        main.post(() -> brief = b);
        items.add(item(ALL, b.stale ? "Latest briefing" : "Today's briefing", b.dayTitle));
        for (Briefing.Section s : b.sections) if (!s.id.equals("intro") && !s.id.equals("end")) items.add(item(s.id, s.title, s.lines.size() + " parts"));
      } catch (Api.SignedOut e) {
        items.add(item(ALL, "Sign in needed", e.getMessage()));
      } catch (Exception e) {
        items.add(item(ALL, "Today's briefing", "Couldn't load just now. Tap to try again."));
      }
      result.sendResult(items);
    });
  }

  private MediaBrowserCompat.MediaItem item(String id, String title, String sub) {
    return new MediaBrowserCompat.MediaItem(new MediaDescriptionCompat.Builder().setMediaId(id).setTitle(title).setSubtitle(sub).setIconBitmap(art).build(),
        MediaBrowserCompat.MediaItem.FLAG_PLAYABLE);
  }

  /** Starts a hands-free call with Claude. Android Auto puts its own call screen over this one. */
  private void talk() {
    talkLast = true;
    if (state == PlaybackStateCompat.STATE_PLAYING && tts != null) tts.stop();
    session.setMetadata(new MediaMetadataCompat.Builder().putString(MediaMetadataCompat.METADATA_KEY_TITLE, "Talk to Claude")
        .putString(MediaMetadataCompat.METADATA_KEY_ARTIST, "Press play to call again").putBitmap(MediaMetadataCompat.METADATA_KEY_ALBUM_ART, art).build());
    String problem = TalkService.start(this);
    setState(problem == null ? PlaybackStateCompat.STATE_PAUSED : PlaybackStateCompat.STATE_ERROR, problem);
  }

  private void startFrom(String id) {
    if (TALK.equals(id)) { talk(); return; }
    talkLast = false;
    setState(PlaybackStateCompat.STATE_BUFFERING, null);
    io.execute(() -> {
      try {
        Briefing b = Briefing.load(this);
        main.post(() -> { brief = b; queue(b, id); speakFromStart(); });
      } catch (Exception e) {
        main.post(() -> setState(PlaybackStateCompat.STATE_ERROR, e instanceof Api.SignedOut ? e.getMessage() : "Couldn't load your briefing. Check the phone has signal and try again."));
      }
    });
  }

  private void queue(Briefing b, String id) {
    lines.clear(); sectionStart.clear(); sectionTitle.clear();
    for (Briefing.Section s : b.sections) {
      if (!id.equals(ALL) && !s.id.equals(id)) continue;
      sectionStart.add(lines.size()); sectionTitle.add(s.title); lines.addAll(s.lines);
    }
    pos = 0;
  }

  private void speakFromStart() {
    if (lines.isEmpty()) { setState(PlaybackStateCompat.STATE_ERROR, "Nothing in today's briefing yet."); return; }
    if (!ttsReady) { setState(PlaybackStateCompat.STATE_ERROR, "This phone's text-to-speech isn't ready. Check Settings > Text-to-speech."); return; }
    if (!takeFocus()) { setState(PlaybackStateCompat.STATE_PAUSED, null); return; }
    setState(PlaybackStateCompat.STATE_PLAYING, null);
    foreground(true);
    speak();
  }

  private void resume() {
    if (pos >= lines.size()) pos = 0;
    speakFromStart();
  }

  private void speak() {
    if (pos >= lines.size()) { stopAll(); return; }
    meta();
    android.util.Log.i(TAG, "say " + pos + "/" + lines.size());
    tts.speak(lines.get(pos), TextToSpeech.QUEUE_FLUSH, null, String.valueOf(pos));
  }

  private void pause() {
    if (tts != null) tts.stop();
    setState(PlaybackStateCompat.STATE_PAUSED, null);
    foreground(false);
  }

  private void stopAll() {
    if (tts != null) tts.stop();
    pos = 0;
    setState(PlaybackStateCompat.STATE_STOPPED, null);
    if (focus != null) am.abandonAudioFocusRequest(focus);
    foreground(false);
    stopSelf();
  }

  private void jump(int dir) {
    if (sectionStart.isEmpty()) return;
    int cur = 0; for (int i = 0; i < sectionStart.size(); i++) if (sectionStart.get(i) <= pos) cur = i;
    int to = dir > 0 ? cur + 1 : (pos - sectionStart.get(cur) > 1 ? cur : Math.max(0, cur - 1));
    if (to >= sectionStart.size()) { stopAll(); return; }
    pos = sectionStart.get(to);
    if (state == PlaybackStateCompat.STATE_PLAYING) { tts.stop(); speak(); } else meta();
  }

  private boolean takeFocus() {
    if (focus == null) focus = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
        .setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
        .setOnAudioFocusChangeListener(ch -> main.post(() -> { if (ch < 0 && state == PlaybackStateCompat.STATE_PLAYING) pause(); })).build();
    return am.requestAudioFocus(focus) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED;
  }

  private void meta() {
    String sec = ""; for (int i = 0; i < sectionStart.size(); i++) if (sectionStart.get(i) <= pos) sec = sectionTitle.get(i);
    session.setMetadata(new MediaMetadataCompat.Builder()
        .putString(MediaMetadataCompat.METADATA_KEY_TITLE, sec)
        .putString(MediaMetadataCompat.METADATA_KEY_ARTIST, "Kookaburra")
        .putString(MediaMetadataCompat.METADATA_KEY_ALBUM, brief == null ? "" : brief.dayTitle)
        .putString(MediaMetadataCompat.METADATA_KEY_DISPLAY_SUBTITLE, pos < lines.size() ? lines.get(pos) : "")
        .putBitmap(MediaMetadataCompat.METADATA_KEY_ALBUM_ART, art).build());
  }

  private void setState(int st, String error) {
    state = st;
    PlaybackStateCompat.Builder b = new PlaybackStateCompat.Builder()
        .setActions(PlaybackStateCompat.ACTION_PLAY | PlaybackStateCompat.ACTION_PAUSE | PlaybackStateCompat.ACTION_PLAY_PAUSE
            | PlaybackStateCompat.ACTION_PLAY_FROM_MEDIA_ID | PlaybackStateCompat.ACTION_PLAY_FROM_SEARCH | PlaybackStateCompat.ACTION_STOP
            | PlaybackStateCompat.ACTION_SKIP_TO_NEXT | PlaybackStateCompat.ACTION_SKIP_TO_PREVIOUS)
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
    if (testTalk) { testTalk = false; talkLast = true; setState(PlaybackStateCompat.STATE_PAUSED, null); TalkTest.beHeard(); }
    androidx.media.session.MediaButtonReceiver.handleIntent(session, i);
    return START_NOT_STICKY;
  }

  @Override public void onDestroy() {
    if (tts != null) tts.shutdown();
    session.release(); io.shutdownNow();
    super.onDestroy();
  }
}
