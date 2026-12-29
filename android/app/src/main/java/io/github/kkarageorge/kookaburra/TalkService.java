package io.github.kkarageorge.kookaburra;

import android.Manifest;
import android.annotation.TargetApi;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioRecord;
import android.media.AudioRecordingConfiguration;
import android.media.MediaRecorder;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.OutcomeReceiver;
import android.os.ParcelFileDescriptor;
import android.speech.RecognitionListener;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;
import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;
import android.speech.tts.Voice;
import android.telecom.CallAttributes;
import android.telecom.CallControl;
import android.telecom.CallControlCallback;
import android.telecom.CallEndpoint;
import android.telecom.CallEventCallback;
import android.telecom.CallException;
import android.telecom.DisconnectCause;
import android.telecom.PhoneAccount;
import android.telecom.PhoneAccountHandle;
import android.telecom.TelecomManager;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;
import java.util.regex.Pattern;

/** Talk to Claude, hands-free. It runs as a phone call, because that is how Android lets an app use the car's
 *  microphone and speakers together: Android Auto shows its own call screen, and the car's hang-up button ends it.
 *  Each turn: listen (the phone's own speech recognition) -> ask Claude (Edge Function claude-talk) -> speak the answer. */
@TargetApi(34)
public class TalkService extends Service {
  static final String TAG = "KookaburraTalk", CHANNEL = "talk", END = "io.github.kkarageorge.kookaburra.END_TALK";
  static final int ID = 46, RATE = 16000;
  static final long GIVE_UP_MS = 60000; // hang up after a minute without a word
  private static final Pattern BYE = Pattern.compile("^(ok(ay)? |alright |right )?(thanks |thank you )?(claude )?((good ?)?bye( bye)?|hang up|end (the )?call|that's all|that is all|stop talking|see you later)( now| for now| thanks| thank you)?( claude)?$");

  /** For the phone screen: what is happening, and the last thing each side said. */
  interface Watcher { void changed(String status, String you, String claude); }
  static Watcher watcher;
  static boolean running;
  static String status = "", lastYou = "", lastClaude = "";
  /** Test copies only: scripted words instead of a microphone transcript, and a canned answer instead of the internet. */
  static List<String> script;

  private final Handler main = new Handler(Looper.getMainLooper());
  private CallControl call;
  private TextToSpeech tts;
  private boolean ttsReady, over, live, held, muted, busy;
  private int queued;          // sentences handed to the voice and not finished
  private int turn;            // goes up each time the conversation moves on, so late callbacks are ignored
  private long lastWords;
  private final TalkApi.Chat chat = new TalkApi.Chat();
  private SpeechRecognizer sr;
  private Mic mic;
  private boolean onDevice = true;
  private String lang = "en-AU";
  private boolean toldNoMic;

  /** Can a call start? Null if so, else what KK needs to do. */
  static String problem(Context c) {
    if (Build.VERSION.SDK_INT < 34) return "Talking to Claude needs Android 14 or later.";
    if (c.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) return "When you're parked, open Talk to Claude on the phone once and allow the microphone.";
    if (!Api.signedIn(c) && script == null) return "When you're parked, open Kookaburra on the phone once and sign in.";
    return null;
  }

  /** Starts the call. Returns null if it is starting, else the reason to show. */
  static String start(Context c) {
    String p = problem(c);
    if (p != null) return p;
    try { c.startForegroundService(new Intent(c, TalkService.class)); return null; }
    catch (Exception e) { android.util.Log.w(TAG, "start refused: " + e); return "The phone wouldn't start it from here. Open Talk to Claude on the phone instead."; }
  }

  @Override public IBinder onBind(Intent i) { return null; }

  @Override public int onStartCommand(Intent i, int f, int id) {
    if (i != null && END.equals(i.getAction())) { if (!running) stopSelf(); else end("ended"); return START_NOT_STICKY; }
    if (running) return START_NOT_STICKY;
    running = true;
    show("Calling Claude…"); lastYou = ""; lastClaude = "";
    try { startForeground(ID, note(), ServiceInfo.FOREGROUND_SERVICE_TYPE_PHONE_CALL); }
    catch (Exception e) { android.util.Log.w(TAG, "foreground refused: " + e); end("refused"); return START_NOT_STICKY; }
    tts = new TextToSpeech(this, st -> main.post(() -> voiceReady(st == TextToSpeech.SUCCESS)));
    dial();
    return START_NOT_STICKY;
  }

  // ---- the call ----

  private void dial() {
    try {
      TelecomManager tm = getSystemService(TelecomManager.class);
      PhoneAccountHandle h = new PhoneAccountHandle(new ComponentName(this, TalkService.class), "claude");
      tm.registerPhoneAccount(PhoneAccount.builder(h, "Talk to Claude")
          .setCapabilities(PhoneAccount.CAPABILITY_SELF_MANAGED | PhoneAccount.CAPABILITY_SUPPORTS_TRANSACTIONAL_OPERATIONS).build());
      CallAttributes a = new CallAttributes.Builder(h, CallAttributes.DIRECTION_OUTGOING, "Claude", Uri.parse("sip:claude@kookaburra.app"))
          .setCallType(CallAttributes.AUDIO_CALL).setCallCapabilities(CallAttributes.SUPPORTS_SET_INACTIVE).build();
      tm.addCall(a, getMainExecutor(), new OutcomeReceiver<CallControl, CallException>() {
        @Override public void onResult(CallControl c) {
          if (over) { c.disconnect(new DisconnectCause(DisconnectCause.LOCAL), getMainExecutor(), quiet("late hang up")); return; }
          call = c;
          c.setActive(getMainExecutor(), new OutcomeReceiver<Void, CallException>() {
            @Override public void onResult(Void v) { android.util.Log.i(TAG, "call active"); answered(); }
            @Override public void onError(CallException e) { android.util.Log.w(TAG, "call not active: " + e); end("call failed"); }
          });
        }
        @Override public void onError(CallException e) { android.util.Log.w(TAG, "call refused: " + e); end("call refused"); }
      }, new CallControlCallback() {
        @Override public void onSetActive(Consumer<Boolean> ok) { ok.accept(true); held = false; if (live && !busy) listen(); }
        @Override public void onSetInactive(Consumer<Boolean> ok) { ok.accept(true); held = true; quietNow(); show("On hold"); } // a real call came in
        @Override public void onAnswer(int video, Consumer<Boolean> ok) { ok.accept(true); }
        @Override public void onDisconnect(DisconnectCause why, Consumer<Boolean> ok) { ok.accept(true); call = null; end("hung up from the car or phone"); }
        @Override public void onCallStreamingStarted(Consumer<Boolean> ok) { ok.accept(false); }
      }, new CallEventCallback() {
        @Override public void onCallEndpointChanged(CallEndpoint e) { android.util.Log.i(TAG, "audio on " + e.getEndpointName() + " type " + e.getEndpointType()); }
        @Override public void onAvailableCallEndpointsChanged(List<CallEndpoint> all) { pickSpeaker(all); }
        @Override public void onMuteStateChanged(boolean m) {
          if (m == muted) return; muted = m;
          if (!live) return;
          if (m) { quietNow(); show("Muted"); } else if (!held) listen(); // mute also cuts a long answer short
        }
        @Override public void onCallStreamingFailed(int reason) { }
        @Override public void onEvent(String event, Bundle extras) { }
      });
    } catch (Exception e) { android.util.Log.w(TAG, "no call: " + e); end("no call"); }
  }

  /** The car (Bluetooth) or a headset wins by itself. With neither, use the loudspeaker, not the earpiece. */
  private void pickSpeaker(List<CallEndpoint> all) {
    CallEndpoint sp = null;
    for (CallEndpoint e : all) {
      int t = e.getEndpointType();
      if (t == CallEndpoint.TYPE_BLUETOOTH || t == CallEndpoint.TYPE_WIRED_HEADSET) return;
      if (t == CallEndpoint.TYPE_SPEAKER) sp = e;
    }
    if (sp != null && call != null) call.requestCallEndpointChange(sp, getMainExecutor(), quiet("speaker"));
  }

  private static OutcomeReceiver<Void, CallException> quiet(String what) {
    return new OutcomeReceiver<Void, CallException>() {
      @Override public void onResult(Void v) { }
      @Override public void onError(CallException e) { android.util.Log.i(TAG, what + ": " + e); }
    };
  }

  private void answered() {
    // now that the phone knows this is a call it lets the app use the microphone, even with the screen off
    try { startForeground(ID, note(), ServiceInfo.FOREGROUND_SERVICE_TYPE_PHONE_CALL | ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE); }
    catch (Exception e) { android.util.Log.i(TAG, "microphone type refused, the call may still allow it: " + e); }
    live = true;
    greet();
  }

  private void voiceReady(boolean ok) {
    if (over) return;
    if (!ok) { android.util.Log.w(TAG, "no text-to-speech"); end("no voice"); return; }
    tts.setLanguage(new Locale("en", "AU"));
    try { // the most natural Australian voice the phone has that works offline
      Voice best = null;
      for (Voice v : tts.getVoices()) if (v.getLocale().equals(new Locale("en", "AU")) && !v.isNetworkConnectionRequired() && !v.getFeatures().contains(TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED)
          && (best == null || v.getQuality() > best.getQuality())) best = v;
      if (best != null && (tts.getVoice() == null || best.getQuality() > tts.getVoice().getQuality())) tts.setVoice(best);
    } catch (Exception ignored) { }
    tts.setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build());
    tts.setOnUtteranceProgressListener(new UtteranceProgressListener() {
      @Override public void onStart(String id) { }
      @Override public void onDone(String id) { main.post(() -> spoke(id)); }
      @Override public void onError(String id) { main.post(() -> spoke(id)); }
    });
    ttsReady = true;
    greet();
  }

  private void greet() {
    if (!ttsReady || !live || over || busy) return;
    lastWords = System.currentTimeMillis();
    busy = true; turn++; queued = 0;
    // a beat for the car's audio to connect, or the first word is lost
    int t = turn;
    main.postDelayed(() -> { if (t == turn && !over) { say("Hi Kostas, what's up?"); doneAsking = true; } }, 900);
  }

  // ---- speaking ----

  private boolean doneAsking; // nothing more is coming for this turn; listen again once the voice is quiet

  private void say(String s) {
    queued++;
    tts.speak(s, TextToSpeech.QUEUE_ADD, null, turn + "/" + queued);
    android.util.Log.i(TAG, "say " + s.length() + " letters");
  }

  private void spoke(String id) {
    if (over || !id.startsWith(turn + "/")) return;
    queued--;
    next();
  }

  private void next() {
    if (queued > 0 || !doneAsking || over) return;
    if (leaving) { end("goodbye"); return; }
    busy = false;
    if (!muted && !held) listen();
  }

  private boolean leaving;

  /** Stops the voice, the microphone and any answer still on its way. */
  private void quietNow() {
    turn++; busy = false; queued = 0; doneAsking = false;
    if (tts != null) tts.stop();
    stopListening();
  }

  // ---- listening ----

  private void listen() {
    if (over || muted || held) return;
    stopListening();
    turn++; busy = false;
    int t = turn;
    show("Listening…");
    try {
      ParcelFileDescriptor[] pipe = ParcelFileDescriptor.createPipe();
      mic = new Mic(pipe[1], () -> main.post(() -> { if (t == turn) micBlocked(); }));
      mic.start();
      if (script != null) { // emulator check: the microphone is really open; the words are scripted
        main.postDelayed(() -> { if (t == turn) heard(script.isEmpty() ? "goodbye" : script.remove(0)); }, 3000);
        return;
      }
      if (onDevice && SpeechRecognizer.isOnDeviceRecognitionAvailable(this)) sr = SpeechRecognizer.createOnDeviceSpeechRecognizer(this);
      else { onDevice = false; sr = SpeechRecognizer.createSpeechRecognizer(this); }
      Intent i = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
      i.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
      i.putExtra(RecognizerIntent.EXTRA_LANGUAGE, lang);
      i.putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true);
      i.putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 1500);
      i.putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 1500);
      i.putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE, pipe[0]);
      i.putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_ENCODING, AudioFormat.ENCODING_PCM_16BIT);
      i.putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_CHANNEL_COUNT, 1);
      i.putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_SAMPLING_RATE, RATE);
      sr.setRecognitionListener(new Ears(t));
      sr.startListening(i);
      // some recognisers never answer when nobody speaks
      main.postDelayed(() -> { if (t == turn && !busy) { if (silentTooLong()) return; if (partial.isEmpty()) listen(); } }, 20000);
    } catch (Exception e) { android.util.Log.w(TAG, "can't listen: " + e); sayAndLeave("Sorry, I couldn't start listening."); }
  }

  private String partial = "";

  private class Ears implements RecognitionListener {
    final int t; Ears(int t) { this.t = t; partial = ""; }
    private String words(Bundle b) { ArrayList<String> r = b == null ? null : b.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION); return r == null || r.isEmpty() || r.get(0) == null ? "" : r.get(0).trim(); }
    @Override public void onReadyForSpeech(Bundle b) { }
    @Override public void onBeginningOfSpeech() { }
    @Override public void onRmsChanged(float v) { }
    @Override public void onBufferReceived(byte[] b) { }
    @Override public void onEndOfSpeech() { }
    @Override public void onEvent(int type, Bundle b) { }
    @Override public void onPartialResults(Bundle b) { if (t != turn) return; String w = words(b); if (!w.isEmpty()) { partial = w; lastWords = System.currentTimeMillis(); } }
    @Override public void onResults(Bundle b) { if (t != turn) return; String w = words(b); heard(w.isEmpty() ? partial : w); }
    @Override public void onError(int e) {
      if (t != turn || over) return;
      android.util.Log.i(TAG, "recogniser " + e);
      if (!partial.isEmpty()) { heard(partial); return; }
      if (e == SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED || e == SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE) {
        if (lang.equals("en-AU")) { lang = "en-US"; listen(); return; }
        if (onDevice) { // no offline English on this phone yet: fetch it for next time and use the online one now
          try { sr.triggerModelDownload(new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).putExtra(RecognizerIntent.EXTRA_LANGUAGE, "en-US")); } catch (Exception ignored) { }
          onDevice = false; lang = "en-AU"; listen(); return;
        }
        sayAndLeave("This phone's speech recognition isn't set up for English."); return;
      }
      if (e == SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS) { micBlocked(); return; }
      if (silentTooLong()) return;
      boolean normal = e == SpeechRecognizer.ERROR_NO_MATCH || e == SpeechRecognizer.ERROR_SPEECH_TIMEOUT;
      main.postDelayed(() -> { if (t == turn) listen(); }, normal ? 100 : 1500);
    }
  }

  private boolean silentTooLong() {
    if (System.currentTimeMillis() - lastWords < GIVE_UP_MS) return false;
    sayAndLeave("I'll hang up now. Call me any time."); return true;
  }

  private void micBlocked() {
    if (toldNoMic || over) return;
    toldNoMic = true;
    android.util.Log.w(TAG, "microphone blocked");
    sayAndLeave("The phone isn't letting me use the microphone. When you're parked, open Talk to Claude on the phone and start from there.");
  }

  private void sayAndLeave(String s) { stopListening(); turn++; queued = 0; busy = true; leaving = true; say(s); doneAsking = true; }

  private void stopListening() {
    if (mic != null) { mic.close(); mic = null; }
    if (sr != null) { try { sr.destroy(); } catch (Exception ignored) { } sr = null; }
  }

  // ---- asking ----

  static boolean isGoodbye(String s) { return BYE.matcher(s.toLowerCase(Locale.ROOT).replaceAll("[^a-z' ]", " ").replaceAll("\\s+", " ").trim()).matches(); }

  private void heard(String words) {
    if (over) return;
    if (words.isEmpty()) { if (!silentTooLong()) listen(); return; }
    lastWords = System.currentTimeMillis();
    stopListening();
    lastYou = words; lastClaude = "";
    if (isGoodbye(words)) { sayAndLeave("Talk soon."); show("Hanging up"); return; }
    turn++; queued = 0; busy = true; doneAsking = false;
    show("Thinking…");
    int t = turn;
    chat.add("kk", words);
    new Thread(() -> TalkApi.ask(this, chat, script != null, new TalkApi.Out() {
      @Override public boolean wanted() { return t == turn && !over; }
      @Override public void say(String s) { main.post(() -> { if (wanted()) { lastClaude = (lastClaude + " " + s).trim(); show("Speaking"); TalkService.this.say(s); } }); }
      @Override public void looking() { main.post(() -> { if (wanted() && queued == 0) TalkService.this.say("One moment."); }); }
      @Override public void done(String problem) {
        main.post(() -> {
          if (!wanted()) return;
          if (problem != null) { lastClaude = (lastClaude + " " + problem).trim(); show("Speaking"); TalkService.this.say(problem); }
          doneAsking = true; lastWords = System.currentTimeMillis();
          next();
        });
      }
    }), "claude-talk").start();
  }

  // ---- end, notification, screen ----

  private void end(String why) {
    if (over) return;
    over = true; live = false; turn++;
    android.util.Log.i(TAG, "ended: " + why);
    stopListening();
    if (tts != null) { tts.stop(); tts.shutdown(); }
    if (call != null) { try { call.disconnect(new DisconnectCause(DisconnectCause.LOCAL), getMainExecutor(), quiet("hang up")); } catch (Exception ignored) { } call = null; }
    running = false;
    show("Call ended");
    stopForeground(STOP_FOREGROUND_REMOVE);
    stopSelf();
  }

  @Override public void onDestroy() { end("closed"); super.onDestroy(); }

  private void show(String s) { status = s; if (watcher != null) watcher.changed(status, lastYou, lastClaude); }

  private Notification note() {
    getSystemService(NotificationManager.class).createNotificationChannel(new NotificationChannel(CHANNEL, "Talk to Claude", NotificationManager.IMPORTANCE_DEFAULT));
    PendingIntent hang = PendingIntent.getService(this, 5, new Intent(END).setClass(this, TalkService.class), PendingIntent.FLAG_IMMUTABLE);
    PendingIntent open = PendingIntent.getActivity(this, 6, new Intent(this, TalkActivity.class).putExtra("look", true), PendingIntent.FLAG_IMMUTABLE);
    return new Notification.Builder(this, CHANNEL).setSmallIcon(R.drawable.ic_stat_kookaburra).setContentTitle("Claude").setContentText("Talking to Claude")
        .setCategory(Notification.CATEGORY_CALL).setOngoing(true).setContentIntent(open).setFullScreenIntent(open, false)
        .setStyle(Notification.CallStyle.forOngoingCall(new android.app.Person.Builder().setName("Claude").setImportant(true).build(), hang)).build();
  }

  /** Reads the call's microphone (the car's, when connected) into the recogniser's pipe. */
  private static class Mic extends Thread {
    private final ParcelFileDescriptor out; private final Runnable blocked; private volatile boolean stop;
    Mic(ParcelFileDescriptor o, Runnable b) { super("talk-mic"); out = o; blocked = b; }
    void close() { stop = true; }
    @SuppressWarnings("MissingPermission")
    @Override public void run() {
      AudioRecord r = null;
      try (OutputStream o = new ParcelFileDescriptor.AutoCloseOutputStream(out)) {
        int min = AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT);
        r = new AudioRecord(MediaRecorder.AudioSource.VOICE_COMMUNICATION, RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, Math.max(min, RATE));
        if (r.getState() != AudioRecord.STATE_INITIALIZED) { if (!stop) blocked.run(); return; }
        r.startRecording();
        byte[] b = new byte[RATE / 5]; long began = System.currentTimeMillis(); boolean checked = false;
        while (!stop) {
          int n = r.read(b, 0, b.length);
          if (n < 0) { if (!stop) blocked.run(); return; }
          if (script == null) o.write(b, 0, n);
          if (!checked && System.currentTimeMillis() - began > 1200) {
            checked = true;
            AudioRecordingConfiguration c = r.getActiveRecordingConfiguration();
            boolean off = c != null && c.isClientSilenced(); // Android hands out silence instead of an error
            android.util.Log.i(TAG, "microphone open, silenced=" + off);
            if (off && !stop) { blocked.run(); return; }
          }
        }
      } catch (java.io.IOException e) { // the recogniser has heard enough and closed its end
      } catch (Exception e) { android.util.Log.w(TAG, "microphone: " + e); if (!stop) blocked.run(); }
      finally { if (r != null) { try { r.stop(); } catch (Exception ignored) { } r.release(); } }
    }
  }
}
