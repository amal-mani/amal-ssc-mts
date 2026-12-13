package com.amalmani.mtsstudy;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.media.MediaPlayer;
import android.media.PlaybackParams;
import android.media.session.MediaSession;
import android.media.session.PlaybackState;
import android.view.KeyEvent;
import android.os.Build;
import android.os.Bundle;
import android.os.IBinder;
import android.os.PowerManager;
import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;
import android.speech.tts.Voice;
import org.json.JSONArray;
import org.json.JSONObject;
import java.util.ArrayList;
import java.util.Locale;

/** Listen mode: reads study notes aloud like an audiobook. Keeps playing with the screen off. */
public class ListenService extends Service {
    static final String CH = "listen", A_PLAY = "play", A_TOGGLE = "toggle", A_NEXT = "next", A_PREV = "prev", A_STOP = "stop", A_SPEED = "speed";
    static ListenService self;
    static StatusListener listener;
    interface StatusListener { void on(String json); }

    private TextToSpeech tts;
    private boolean ready = false, playing = false;
    private Object focusReq = null;
    static boolean isPlaying() { return self != null && self.playing; }
    private final ArrayList<String[]> items = new ArrayList<>();
    private int idx = 0;
    private float rate = 0.9f;
    private String title = "MTS Study";
    private PowerManager.WakeLock wl;
    private MediaSession ms;
    private int clicks = 0;
    private MediaPlayer mp;
    private final android.os.Handler hp = new android.os.Handler(android.os.Looper.getMainLooper());
    private int gen = 0;
    private boolean pendingTts = false;
    private final android.os.Handler h = new android.os.Handler(android.os.Looper.getMainLooper());
    private final Runnable clickRun = () -> { int c = clicks; clicks = 0; if (c >= 3) cmd(A_PREV); else if (c == 2) cmd(A_NEXT); else cmd(A_TOGGLE); };

    @Override public IBinder onBind(Intent i) { return null; }

    @Override
    public void onCreate() {
        super.onCreate();
        self = this;
        PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);
        if (pm != null) { wl = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "mts:listen"); wl.setReferenceCounted(false); }
        try {
            // headset / earphone buttons: 1 press = play/pause, 2 = next, 3 = back
            ms = new MediaSession(this, "mts-listen");
            ms.setCallback(new MediaSession.Callback() {
                @Override public boolean onMediaButtonEvent(Intent i) {
                    KeyEvent k = i.getParcelableExtra(Intent.EXTRA_KEY_EVENT);
                    if (k == null || k.getAction() != KeyEvent.ACTION_DOWN) return true;
                    int c = k.getKeyCode();
                    if (c == KeyEvent.KEYCODE_HEADSETHOOK || c == KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE) { clicks++; h.removeCallbacks(clickRun); h.postDelayed(clickRun, 450); }
                    else if (c == KeyEvent.KEYCODE_MEDIA_PLAY || c == KeyEvent.KEYCODE_MEDIA_PAUSE) cmd(A_TOGGLE);
                    else if (c == KeyEvent.KEYCODE_MEDIA_NEXT) cmd(A_NEXT);
                    else if (c == KeyEvent.KEYCODE_MEDIA_PREVIOUS) cmd(A_PREV);
                    else return super.onMediaButtonEvent(i);
                    return true;
                }
                @Override public void onPlay() { if (!playing) cmd(A_TOGGLE); }
                @Override public void onPause() { if (playing) cmd(A_TOGGLE); }
                @Override public void onSkipToNext() { cmd(A_NEXT); }
                @Override public void onSkipToPrevious() { cmd(A_PREV); }
                @Override public void onStop() { cmd(A_STOP); }
            });
            ms.setFlags(MediaSession.FLAG_HANDLES_MEDIA_BUTTONS | MediaSession.FLAG_HANDLES_TRANSPORT_CONTROLS);
            ms.setActive(true);
        } catch (Exception e) { ms = null; }
        tts = new TextToSpeech(this, st -> {
            if (st == TextToSpeech.SUCCESS) {
                tts.setLanguage(new Locale("en", "IN"));
                tts.setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build());
                ready = true;
                if (playing && pendingTts) speakTts();
                else if (playing && !curHasFiles()) speakCurrent();
            }
        });
        tts.setOnUtteranceProgressListener(new UtteranceProgressListener() {
            @Override public void onStart(String id) { }
            @Override public void onDone(String id) {
                if (!playing || !("i" + idx).equals(id)) return;
                nextItem();
            }
            @Override public void onError(String id) { onDone(id); }
        });
    }

    @Override
    public int onStartCommand(Intent in, int flags, int startId) {
        String a = in == null || in.getAction() == null ? "" : in.getAction();
        try {
            if (A_PLAY.equals(a)) {
                JSONArray arr = new JSONArray(in.getStringExtra("list"));
                items.clear();
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject o = arr.getJSONObject(i);
                    items.add(new String[]{o.optString("title"), o.optString("text"), o.optString("en"), o.optString("ans"), String.valueOf(o.optInt("gap", 6000)), o.optString("files"), o.optString("mark")});
                }
                title = in.getStringExtra("name") == null ? "MTS Study" : in.getStringExtra("name");
                idx = Math.max(0, Math.min(in.getIntExtra("start", 0), Math.max(0, items.size() - 1)));
                rate = in.getFloatExtra("rate", rate);
                playing = !items.isEmpty();
                if (playing && in.getBooleanExtra("focus", false)) takeFocus();  // study break: other music pauses, and comes back after
                if (playing) speakCurrent();
            } else if (A_TOGGLE.equals(a)) {
                if (playing) { playing = false; tts.stop(); stopMp(); dropFocus(); } else if (!items.isEmpty()) { playing = true; speakCurrent(); }
            } else if (A_NEXT.equals(a)) {
                if (idx + 1 < items.size()) { idx++; playing = true; speakCurrent(); }
            } else if (A_PREV.equals(a)) {
                if (idx > 0) idx--; playing = true; speakCurrent();
            } else if (A_SPEED.equals(a)) {
                rate = in.getFloatExtra("rate", rate); if (playing) speakCurrent();
            } else if (A_STOP.equals(a)) {
                playing = false; tts.stop(); stopMp(); items.clear(); update(); stopForegroundCompat(); stopSelf(); return START_NOT_STICKY;
            }
        } catch (Exception e) { }
        update();
        return START_NOT_STICKY;
    }

    /** Audio Schedule: this item is the end of a class, so the whole class was heard. Saved here, because the
     *  app page may be asleep while the screen is off; the page reads it with AndroidApp.heardIds(). */
    private void markHeard(String id) {
        try {
            android.content.SharedPreferences p = getSharedPreferences("mts_heard", MODE_PRIVATE);
            String s = p.getString("ids", "");
            if (!("," + s + ",").contains("," + id + ",")) p.edit().putString("ids", s.isEmpty() ? id : s + "," + id).apply();
        } catch (Exception e) { }
    }

    private void nextItem() {
        if (idx + 1 < items.size()) { idx++; speakCurrent(); } else { playing = false; update(); stopForegroundCompat(); }
    }

    private void stopMp() {
        gen++;
        hp.removeCallbacksAndMessages(null);
        if (mp != null) { try { mp.release(); } catch (Exception e) { } mp = null; }
    }

    /** Natural-voice mp3 parts (Bus mode pack): play one after another, with the pause written in the pack. */
    private void playParts(final JSONArray parts, final int k, final int my) {
        if (my != gen || !playing) return;
        if (k >= parts.length()) { hp.post(() -> { if (my == gen && playing) nextItem(); }); return; }
        try {
            JSONObject x = parts.getJSONObject(k);
            final int pause = Math.max(0, Math.min(x.optInt("pause", 500), 20000));
            if (mp != null) { try { mp.release(); } catch (Exception e) { } }
            mp = new MediaPlayer();
            mp.setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build());
            mp.setDataSource(x.getString("path"));
            mp.prepare();
            if (Build.VERSION.SDK_INT >= 23) try { mp.setPlaybackParams(new PlaybackParams().setSpeed(Math.max(0.7f, Math.min(rate / 0.9f, 1.5f)))); } catch (Exception e) { }
            mp.setOnCompletionListener(m -> hp.postDelayed(() -> playParts(parts, k + 1, my), pause));
            mp.setOnErrorListener((m, a, b) -> { hp.post(() -> { if (my == gen && playing) fallback(); }); return true; });
            mp.start();
        } catch (Exception e) { hp.post(() -> { if (my == gen && playing) fallback(); }); }
    }

    private boolean curHasFiles() {
        if (items.isEmpty()) return false;
        String[] cur = items.get(idx);
        return cur.length > 5 && cur[5] != null && cur[5].startsWith("[");
    }

    /** the natural-voice file could not play: read this part of Bus mode with the phone's own voice */
    private void fallback() {
        stopMp();
        speakTts();
    }

    private void speakCurrent() {
        if (items.isEmpty()) return;
        if (wl != null && !wl.isHeld()) wl.acquire(3 * 60 * 60 * 1000L);
        stopMp();
        update();
        String[] cur = items.get(idx);
        pendingTts = false;
        if (cur.length > 6 && cur[6] != null && !cur[6].isEmpty()) markHeard(cur[6]);
        if (cur.length > 5 && cur[5] != null && cur[5].startsWith("[")) {
            try { tts.stop(); } catch (Exception e) { }
            try { playParts(new JSONArray(cur[5]), 0, gen); return; } catch (Exception e) { }
        }
        speakTts();
    }

    /** read the current item with the phone's text-to-speech voice */
    private void speakTts() {
        if (items.isEmpty()) return;
        if (!ready) { pendingTts = true; return; }
        pendingTts = false;
        String[] it = items.get(idx);
        tts.setSpeechRate(rate);
        Bundle b = new Bundle();
        String text = it[0].isEmpty() ? it[1] : it[0] + ". " + it[1];
        boolean ml = it[1].matches("(?s).*[\u0D00-\u0D7F].*");
        if (ml && !useMalayalam()) {
            // no Malayalam voice on this phone: read the English version instead
            tts.setLanguage(new Locale("en", "IN"));
            text = it[2] == null || it[2].isEmpty() ? text : it[2];
            ml = false;
        } else if (!ml) tts.setLanguage(new Locale("en", "IN"));
        if (!ml && it.length > 3 && it[3] != null && !it[3].isEmpty()) {
            // audio quiz: question, a pause to think, then the answer
            int gap = 6000; try { gap = Integer.parseInt(it[4]); } catch (Exception e) { }
            tts.speak(text, TextToSpeech.QUEUE_FLUSH, b, "s");
            tts.playSilentUtterance(Math.max(1000, Math.min(gap, 20000)), TextToSpeech.QUEUE_ADD, "s");
            tts.speak(it[3], TextToSpeech.QUEUE_ADD, b, "i" + idx);
            return;
        }
        if (!ml) { tts.speak(text, TextToSpeech.QUEUE_FLUSH, b, "i" + idx); return; }
        // Malayalam: one sentence at a time with a short pause, so it sounds like a person talking
        String[] parts = text.split("(?<=[.!?])\\s+");
        tts.speak("", TextToSpeech.QUEUE_FLUSH, b, "s");
        for (int k = 0; k < parts.length; k++) {
            tts.speak(parts[k], TextToSpeech.QUEUE_ADD, b, k == parts.length - 1 ? "i" + idx : "s");
            if (k < parts.length - 1) tts.playSilentUtterance(450, TextToSpeech.QUEUE_ADD, "s");
        }
    }

    /** Pick the best Malayalam voice on the phone (the most natural one). False if the phone has none. */
    private boolean useMalayalam() {
        try {
            Locale ml = new Locale("ml", "IN");
            Voice best = null;
            if (tts.getVoices() != null) for (Voice v : tts.getVoices()) {
                if (v.getLocale() == null || !"ml".equals(v.getLocale().getLanguage())) continue;
                if (v.getFeatures() != null && v.getFeatures().contains(TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED)) continue;
                if (best == null || v.getQuality() > best.getQuality()) best = v;
            }
            if (best != null && tts.setVoice(best) == TextToSpeech.SUCCESS) return true;
            int r = tts.setLanguage(ml);
            return r != TextToSpeech.LANG_MISSING_DATA && r != TextToSpeech.LANG_NOT_SUPPORTED;
        } catch (Exception e) { return false; }
    }

    private PendingIntent act(String a, int rc) {
        return PendingIntent.getService(this, rc, new Intent(this, ListenService.class).setAction(a), PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    private void update() {
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (Build.VERSION.SDK_INT >= 26 && nm != null && nm.getNotificationChannel(CH) == null) {
            NotificationChannel ch = new NotificationChannel(CH, "Listen mode", NotificationManager.IMPORTANCE_LOW);
            ch.setDescription("Study notes read aloud");
            nm.createNotificationChannel(ch);
        }
        String now = items.isEmpty() ? "Finished" : items.get(idx)[0];
        Notification.Builder nb = Build.VERSION.SDK_INT >= 26 ? new Notification.Builder(this, CH) : new Notification.Builder(this);
        PendingIntent open = PendingIntent.getActivity(this, 1, new Intent(this, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        nb.setSmallIcon(android.R.drawable.ic_lock_silent_mode_off).setContentTitle("🎧 " + title)
          .setContentText((items.isEmpty() ? 0 : idx + 1) + " of " + items.size() + ": " + now)
          .setContentIntent(open).setOngoing(playing).setVisibility(Notification.VISIBILITY_PUBLIC)
          .addAction(new Notification.Action.Builder(android.R.drawable.ic_media_previous, "Back", act(A_PREV, 11)).build())
          .addAction(new Notification.Action.Builder(playing ? android.R.drawable.ic_media_pause : android.R.drawable.ic_media_play, playing ? "Pause" : "Play", act(A_TOGGLE, 12)).build())
          .addAction(new Notification.Action.Builder(android.R.drawable.ic_media_next, "Next", act(A_NEXT, 13)).build())
          .addAction(new Notification.Action.Builder(android.R.drawable.ic_menu_close_clear_cancel, "Stop", act(A_STOP, 14)).build())
          .setStyle(ms != null ? new Notification.MediaStyle().setMediaSession(ms.getSessionToken()).setShowActionsInCompactView(0, 1, 2) : new Notification.MediaStyle().setShowActionsInCompactView(0, 1, 2));
        if (ms != null) try {
            ms.setPlaybackState(new PlaybackState.Builder()
                .setActions(PlaybackState.ACTION_PLAY | PlaybackState.ACTION_PAUSE | PlaybackState.ACTION_PLAY_PAUSE | PlaybackState.ACTION_SKIP_TO_NEXT | PlaybackState.ACTION_SKIP_TO_PREVIOUS | PlaybackState.ACTION_STOP)
                .setState(playing ? PlaybackState.STATE_PLAYING : PlaybackState.STATE_PAUSED, idx, rate).build());
        } catch (Exception e) { }
        Notification n = nb.build();
        try {
            if (playing) {
                if (Build.VERSION.SDK_INT >= 29) startForeground(77, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK);
                else startForeground(77, n);
            } else if (nm != null) nm.notify(77, n);
        } catch (Exception e) { }
        if (!playing && wl != null && wl.isHeld()) wl.release();
        if (listener != null) {
            try {
                JSONObject s = new JSONObject();
                s.put("playing", playing); s.put("i", idx); s.put("n", items.size()); s.put("title", now); s.put("name", title); s.put("rate", rate);
                listener.on(s.toString());
            } catch (Exception e) { }
        }
    }

    private void takeFocus() {
        try {
            AudioManager am = (AudioManager) getSystemService(AUDIO_SERVICE);
            if (am == null) return;
            if (Build.VERSION.SDK_INT >= 26) {
                AudioFocusRequest r = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
                        .setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()).build();
                am.requestAudioFocus(r); focusReq = r;
            } else { am.requestAudioFocus(null, AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN_TRANSIENT); focusReq = Boolean.TRUE; }
        } catch (Exception e) { }
    }

    private void dropFocus() {
        if (focusReq == null) return;
        try {
            AudioManager am = (AudioManager) getSystemService(AUDIO_SERVICE);
            if (am != null) {
                if (Build.VERSION.SDK_INT >= 26 && focusReq instanceof AudioFocusRequest) am.abandonAudioFocusRequest((AudioFocusRequest) focusReq);
                else am.abandonAudioFocus(null);
            }
        } catch (Exception e) { }
        focusReq = null;
    }

    private void stopForegroundCompat() {
        dropFocus();
        try { if (Build.VERSION.SDK_INT >= 24) stopForeground(STOP_FOREGROUND_DETACH); else stopForeground(false); } catch (Exception e) { }
    }

    /** run a command from the headset as if a notification button was pressed */
    private void cmd(String a) { onStartCommand(new Intent(this, ListenService.class).setAction(a), 0, 0); }

    @Override
    public void onDestroy() {
        playing = false;
        h.removeCallbacks(clickRun);
        stopMp();
        dropFocus();
        if (ms != null) try { ms.setActive(false); ms.release(); } catch (Exception e) { }
        if (tts != null) tts.shutdown();
        if (wl != null && wl.isHeld()) wl.release();
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (nm != null) nm.cancel(77);
        self = null;
        super.onDestroy();
    }
}
