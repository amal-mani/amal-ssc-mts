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
import android.media.MediaMetadata;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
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
    /** paused because a phone call (or another app that talks) took the sound for a while; plays again by itself after */
    private boolean callPause = false, shortFocus = false;
    static boolean isPlaying() { return self != null && (self.playing || self.callPause); }
    private final AudioManager.OnAudioFocusChangeListener focusL = fc -> this.h.post(() -> onFocus(fc));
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
    /** Stall guard: when the voice goes quiet with no reason (phone voice engine killed or stuck, network voice lost),
     *  carry on from the same sentence instead of staying silent until the app is opened again. */
    private volatile long beat = 0, cbBeat = 0;
    private volatile int seg = 0;
    private int stalls = 0, ttsGen = 0;
    private final Runnable watch = new Runnable() { @Override public void run() { checkStall(); if (playing) h.postDelayed(this, 8000); } };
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
        makeTts();
    }

    private void makeTts() {
        final int my = ++ttsGen;
        ready = false;
        if (tts != null) { final TextToSpeech old = tts; try { old.setOnUtteranceProgressListener(null); old.stop(); old.shutdown(); } catch (Exception e) { } }
        tts = new TextToSpeech(this, st -> h.post(() -> {
            if (my != ttsGen) return;
            if (st == TextToSpeech.SUCCESS) {
                try {
                    tts.setLanguage(new Locale("en", "IN"));
                    tts.setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build());
                } catch (Exception e) { }
                ready = true;
                if (playing && pendingTts) speakTts();
                else if (playing && !curHasFiles()) speakCurrent(true);
            }
        }));
        tts.setOnUtteranceProgressListener(new UtteranceProgressListener() {
            @Override public void onStart(String id) {
                if (my != ttsGen) return;
                beat = cbBeat = android.os.SystemClock.elapsedRealtime();
                if (id == null) return;
                String pre = "k" + idx + ":";
                if (id.startsWith(pre)) { try { seg = Integer.parseInt(id.substring(pre.length())); savePos(); } catch (Exception e) { } }
            }
            @Override public void onDone(final String id) {
                if (my != ttsGen) return;
                beat = cbBeat = android.os.SystemClock.elapsedRealtime();
                h.post(() -> { if (my != ttsGen || !playing || !("i" + idx).equals(id)) return; nextItem(); });
            }
            @Override public void onError(String id) { onDone(id); }
            @Override public void onError(String id, int code) { onDone(id); }
        });
    }

    @Override
    public int onStartCommand(Intent in, int flags, int startId) {
        String a = in == null || in.getAction() == null ? "" : in.getAction();
        try {
            if (in == null) {
                // Android stopped the app to save battery (screen off, phone in pocket) and has now started it again:
                // carry on from the same part of the class instead of staying silent
                android.content.SharedPreferences sp = getSharedPreferences(PREF, MODE_PRIVATE);
                if (sp.getBoolean("playing", false) && items.isEmpty() && loadList(sp.getString("list", "[]"))) {
                    title = sp.getString("name", "MTS Study");
                    idx = Math.max(0, Math.min(sp.getInt("idx", 0), items.size() - 1));
                    seg = sp.getInt("seg", 0);
                    rate = sp.getFloat("rate", rate);
                    playing = true;
                    speakCurrent(true);
                }
                if (!playing && !callPause) { stopSelf(); return START_NOT_STICKY; }
            } else if (A_PLAY.equals(a)) {
                String list = in.getStringExtra("list");
                loadList(list);
                title = in.getStringExtra("name") == null ? "MTS Study" : in.getStringExtra("name");
                idx = Math.max(0, Math.min(in.getIntExtra("start", 0), Math.max(0, items.size() - 1)));
                rate = in.getFloatExtra("rate", rate);
                playing = !items.isEmpty();
                try { getSharedPreferences(PREF, MODE_PRIVATE).edit().putString("list", list).putString("name", title).putFloat("rate", rate).apply(); } catch (Exception e) { }
                callPause = false;
                shortFocus = in.getBooleanExtra("focus", false);  // study break: other music pauses, and comes back after
                if (playing) { dropFocus(); speakCurrent(); }
            } else if (A_TOGGLE.equals(a)) {
                if (playing || callPause) { playing = false; callPause = false; tts.stop(); stopMp(); dropFocus(); savePos(); } else if (!items.isEmpty()) { playing = true; speakCurrent(true); }
            } else if (A_NEXT.equals(a)) {
                if (idx + 1 < items.size()) { idx++; playing = true; speakCurrent(); }
            } else if (A_PREV.equals(a)) {
                if (idx > 0) idx--; playing = true; speakCurrent();
            } else if (A_SPEED.equals(a)) {
                rate = in.getFloatExtra("rate", rate); if (playing) speakCurrent(true);
            } else if (A_STOP.equals(a)) {
                playing = false; callPause = false; tts.stop(); stopMp(); items.clear(); savePos(); update(); stopForegroundCompat(); stopSelf(); return START_NOT_STICKY;
            }
        } catch (Exception e) { }
        savePos();
        update();
        // while a class plays, ask Android to start the app again if it has to stop it
        return playing || callPause ? START_STICKY : START_NOT_STICKY;
    }

    static final String PREF = "mts_listen";

    /** topic picture of a class (made by the app page, saved by AppBridge.putArt as files/art/<key>.png) */
    private String artKey = ""; private Bitmap artBmp = null;
    private Bitmap artBitmap(String key) {
        if (key == null || key.isEmpty() || !key.matches("[A-Za-z0-9_-]{1,60}")) return null;
        if (key.equals(artKey)) return artBmp;
        try {
            java.io.File f = new java.io.File(new java.io.File(getFilesDir(), "art"), key + ".png");
            Bitmap b = f.exists() ? BitmapFactory.decodeFile(f.getPath()) : null;
            if (b != null) { artKey = key; artBmp = b; }
            return b;
        } catch (Exception e) { return null; }
    }

    private boolean loadList(String json) {
        try {
            JSONArray arr = new JSONArray(json);
            items.clear();
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.getJSONObject(i);
                items.add(new String[]{o.optString("title"), o.optString("text"), o.optString("en"), o.optString("ans"), String.valueOf(o.optInt("gap", 6000)), o.optString("files"), o.optString("mark"), o.optString("art")});
            }
            return !items.isEmpty();
        } catch (Exception e) { return false; }
    }

    /** where the class is, so it can carry on from here if Android stops the app */
    private void savePos() {
        try { getSharedPreferences(PREF, MODE_PRIVATE).edit().putBoolean("playing", playing || callPause).putInt("idx", idx).putInt("seg", seg).apply(); } catch (Exception e) { }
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
        if (idx + 1 < items.size()) { idx++; speakCurrent(); } else { playing = false; h.removeCallbacks(watch); savePos(); update(); stopForegroundCompat(); }
    }

    private void stopMp() {
        gen++;
        hp.removeCallbacksAndMessages(null);
        if (mp != null) { try { mp.release(); } catch (Exception e) { } mp = null; }
    }

    /** Natural-voice mp3 parts (Bus mode pack): play one after another, with the pause written in the pack. */
    private int badParts = 0;

    private void playParts(final JSONArray parts, final int k, final int my) {
        if (my != gen || !playing) return;
        seg = k; beat = cbBeat = android.os.SystemClock.elapsedRealtime();
        savePos();
        if (wl != null && !wl.isHeld()) wl.acquire(3 * 60 * 60 * 1000L);
        if (k >= parts.length()) { hp.post(() -> { if (my == gen && playing) nextItem(); }); return; }
        try {
            JSONObject x = parts.getJSONObject(k);
            if (!new java.io.File(x.optString("path")).exists()) throw new Exception("part missing");
            final int pause = Math.max(0, Math.min(x.optInt("pause", 500), 20000));
            if (mp != null) { try { mp.release(); } catch (Exception e) { } }
            mp = new MediaPlayer();
            mp.setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build());
            mp.setDataSource(x.getString("path"));
            mp.prepare();
            if (Build.VERSION.SDK_INT >= 23) try { mp.setPlaybackParams(new PlaybackParams().setSpeed(Math.max(0.7f, Math.min(rate / 0.9f, 1.5f)))); } catch (Exception e) { }
            mp.setOnCompletionListener(m -> { badParts = 0; beat = cbBeat = android.os.SystemClock.elapsedRealtime(); hp.postDelayed(() -> playParts(parts, k + 1, my), pause); });
            mp.setOnErrorListener((m, a, b) -> { hp.post(() -> { if (my == gen && playing) partFailed(parts, k, my); }); return true; });
            mp.start();
        } catch (Exception e) { hp.post(() -> { if (my == gen && playing) partFailed(parts, k, my); }); }
    }

    /** one natural-voice part could not play: go on with the next part; only when several fail in a row, use the phone voice */
    private void partFailed(JSONArray parts, int k, int my) {
        if (++badParts >= 3) { badParts = 0; fallback(); return; }
        hp.postDelayed(() -> playParts(parts, k + 1, my), 300);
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

    private void speakCurrent() { speakCurrent(false); }

    /** resume = carry on from the sentence (or natural-voice part) that was playing, not from the top of the item */
    private void speakCurrent(boolean resume) {
        if (items.isEmpty()) return;
        if (focusReq == null && takeFocus() == AudioManager.AUDIOFOCUS_REQUEST_DELAYED) {
            // a call is going on now: wait, and start when the call ends
            playing = false; callPause = true; savePos(); update(); return;
        }
        if (phoneCall()) { playing = false; callPause = true; dropFocus(); savePos(); update(); h.removeCallbacks(callWait); h.postDelayed(callWait, 2000); return; }
        callPause = false;
        if (!resume) seg = 0;
        beat = cbBeat = android.os.SystemClock.elapsedRealtime();
        h.removeCallbacks(watch); h.postDelayed(watch, 8000);
        if (wl != null && !wl.isHeld()) wl.acquire(3 * 60 * 60 * 1000L);
        stopMp();
        update();
        String[] cur = items.get(idx);
        pendingTts = false;
        if (cur.length > 6 && cur[6] != null && !cur[6].isEmpty()) markHeard(cur[6]);
        if (cur.length > 5 && cur[5] != null && cur[5].startsWith("[")) {
            try { tts.stop(); } catch (Exception e) { }
            try { JSONArray pa = new JSONArray(cur[5]); playParts(pa, Math.max(0, Math.min(seg, pa.length() - 1)), gen); return; } catch (Exception e) { }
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
            said(tts.speak(text, TextToSpeech.QUEUE_FLUSH, b, "s"));
            tts.playSilentUtterance(Math.max(1000, Math.min(gap, 20000)), TextToSpeech.QUEUE_ADD, "s");
            tts.speak(it[3], TextToSpeech.QUEUE_ADD, b, "i" + idx);
            return;
        }
        if (!ml) { said(tts.speak(text, TextToSpeech.QUEUE_FLUSH, b, "i" + idx)); return; }
        // Malayalam: one sentence at a time with a short pause, so it sounds like a person talking
        String[] parts = text.split("(?<=[.!?])\\s+");
        tts.speak("", TextToSpeech.QUEUE_FLUSH, b, "s");
        int from = Math.max(0, Math.min(seg, parts.length - 1));
        for (int k = from; k < parts.length; k++) {
            said(tts.speak(parts[k], TextToSpeech.QUEUE_ADD, b, k == parts.length - 1 ? "i" + idx : "k" + idx + ":" + k));
            if (k < parts.length - 1) tts.playSilentUtterance(450, TextToSpeech.QUEUE_ADD, "s");
        }
    }

    /** the phone's voice refused the text: let the stall guard restart the voice straight away */
    private void said(int r) { if (r == TextToSpeech.ERROR) { beat = cbBeat = 0; h.removeCallbacks(watch); h.postDelayed(watch, 1500); } }

    /** Every 8 s while playing. Sound going on = fine. Quiet for 30 s (longest planned pause is 20 s), or no new
     *  sentence started for 3 minutes, = stuck: speak the same sentence again; the second time, restart the phone voice. */
    private void checkStall() {
        if (!playing || items.isEmpty()) return;
        long now = android.os.SystemClock.elapsedRealtime();
        boolean busy = false, mpOn = false;
        try { if (mp != null && mp.isPlaying()) busy = mpOn = true; } catch (Exception e) { }
        try { if (!busy && ready && tts != null && tts.isSpeaking()) busy = true; } catch (Exception e) { }
        if (busy) beat = now;
        if (mpOn) cbBeat = now;  // a natural-voice part longer than 3 minutes is still playing: not stuck
        boolean quiet = now - beat > 30000, stuck = now - cbBeat > 180000;
        if (!quiet && !stuck) { if (busy) stalls = 0; return; }
        stalls++;
        beat = cbBeat = now;
        if (wl != null && !wl.isHeld()) wl.acquire(3 * 60 * 60 * 1000L);
        if (curHasFiles() && mp != null) { speakCurrent(true); return; }
        if (!ready || stalls >= 2 || stuck) { stopMp(); pendingTts = !curHasFiles(); makeTts(); if (curHasFiles()) speakCurrent(true); return; }
        speakCurrent(true);
    }

    /** Pick the best Malayalam voice on the phone (the most natural one). False if the phone has none. */
    private boolean useMalayalam() {
        try {
            Locale ml = new Locale("ml", "IN");
            Voice best = null;
            if (tts.getVoices() != null) for (Voice v : tts.getVoices()) {
                if (v.getLocale() == null || !"ml".equals(v.getLocale().getLanguage())) continue;
                if (v.getFeatures() != null && v.getFeatures().contains(TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED)) continue;
                // a voice on the phone itself first: the internet voice goes silent when the signal drops
                if (best == null || score(v) > score(best)) best = v;
            }
            if (best != null && tts.setVoice(best) == TextToSpeech.SUCCESS) return true;
            int r = tts.setLanguage(ml);
            return r != TextToSpeech.LANG_MISSING_DATA && r != TextToSpeech.LANG_NOT_SUPPORTED;
        } catch (Exception e) { return false; }
    }

    private static int score(Voice v) { boolean net = true; try { net = v.isNetworkConnectionRequired(); } catch (Exception e) { } return (net ? 0 : 10000) + v.getQuality(); }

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
        // the class or news this part belongs to: its title and its topic picture (the nearest item at or before this one that has them)
        String art = "";
        if (!items.isEmpty()) for (int k = Math.min(idx, items.size() - 1); k >= 0; k--) {
            String[] c = items.get(k);
            if (now.isEmpty() && !c[0].isEmpty()) now = c[0];
            if (art.isEmpty() && c.length > 7 && c[7] != null && !c[7].isEmpty()) art = c[7];
            if (!now.isEmpty() && !art.isEmpty()) break;
        }
        Bitmap cover = artBitmap(art);
        Notification.Builder nb = Build.VERSION.SDK_INT >= 26 ? new Notification.Builder(this, CH) : new Notification.Builder(this);
        PendingIntent open = PendingIntent.getActivity(this, 1, new Intent(this, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        nb.setSmallIcon(android.R.drawable.ic_lock_silent_mode_off).setContentTitle("🎧 " + title)
          .setContentText((items.isEmpty() ? 0 : idx + 1) + " of " + items.size() + ": " + now)
          .setContentIntent(open).setOngoing(playing).setVisibility(Notification.VISIBILITY_PUBLIC)
          .addAction(new Notification.Action.Builder(android.R.drawable.ic_media_previous, "Back", act(A_PREV, 11)).build())
          .addAction(new Notification.Action.Builder(playing ? android.R.drawable.ic_media_pause : android.R.drawable.ic_media_play, playing ? "Pause" : "Play", act(A_TOGGLE, 12)).build())
          .addAction(new Notification.Action.Builder(android.R.drawable.ic_media_next, "Next", act(A_NEXT, 13)).build())
          .addAction(new Notification.Action.Builder(android.R.drawable.ic_menu_close_clear_cancel, "Stop", act(A_STOP, 14)).build())
          .setLargeIcon(cover)
          .setStyle(ms != null ? new Notification.MediaStyle().setMediaSession(ms.getSessionToken()).setShowActionsInCompactView(0, 1, 2) : new Notification.MediaStyle().setShowActionsInCompactView(0, 1, 2));
        if (ms != null) try {
            ms.setPlaybackState(new PlaybackState.Builder()
                .setActions(PlaybackState.ACTION_PLAY | PlaybackState.ACTION_PAUSE | PlaybackState.ACTION_PLAY_PAUSE | PlaybackState.ACTION_SKIP_TO_NEXT | PlaybackState.ACTION_SKIP_TO_PREVIOUS | PlaybackState.ACTION_STOP)
                .setState(playing ? PlaybackState.STATE_PLAYING : PlaybackState.STATE_PAUSED, idx, rate).build());
        } catch (Exception e) { }
        if (ms != null) try {
            MediaMetadata.Builder mb = new MediaMetadata.Builder().putString(MediaMetadata.METADATA_KEY_TITLE, now).putString(MediaMetadata.METADATA_KEY_ARTIST, title).putString(MediaMetadata.METADATA_KEY_ALBUM, "MTS Study Room");
            if (cover != null) { mb.putBitmap(MediaMetadata.METADATA_KEY_ART, cover); mb.putBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART, cover); }
            ms.setMetadata(mb.build());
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

    /** Ask Android for the sound. A phone call takes it away for a while (we pause) and gives it back after (we play on). */
    private int takeFocus() {
        try {
            AudioManager am = (AudioManager) getSystemService(AUDIO_SERVICE);
            if (am == null) return AudioManager.AUDIOFOCUS_REQUEST_GRANTED;
            int g = shortFocus ? AudioManager.AUDIOFOCUS_GAIN_TRANSIENT : AudioManager.AUDIOFOCUS_GAIN;
            int r;
            if (Build.VERSION.SDK_INT >= 26) {
                AudioFocusRequest q = new AudioFocusRequest.Builder(g)
                        .setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
                        .setAcceptsDelayedFocusGain(true).setWillPauseWhenDucked(false).setOnAudioFocusChangeListener(focusL, h).build();
                r = am.requestAudioFocus(q); focusReq = q;
            } else { r = am.requestAudioFocus(focusL, AudioManager.STREAM_MUSIC, g); focusReq = Boolean.TRUE; }
            if (r == AudioManager.AUDIOFOCUS_REQUEST_FAILED) r = AudioManager.AUDIOFOCUS_REQUEST_GRANTED;  // play anyway, as before
            return r;
        } catch (Exception e) { return AudioManager.AUDIOFOCUS_REQUEST_GRANTED; }
    }

    private int audioMode() {
        try { AudioManager am = (AudioManager) getSystemService(AUDIO_SERVICE); return am == null ? AudioManager.MODE_NORMAL : am.getMode(); }
        catch (Exception e) { return AudioManager.MODE_NORMAL; }
    }
    /** a phone call is ringing or going on (no permission needed to see this) */
    private boolean phoneCall() { int m = audioMode(); return m == AudioManager.MODE_RINGTONE || m == AudioManager.MODE_IN_CALL; }
    /** a phone call, or a WhatsApp-type internet call */
    private boolean inCall() { return phoneCall() || audioMode() == AudioManager.MODE_IN_COMMUNICATION; }

    /** paused for a call: look every 2 seconds; when the call is over, ask for the sound again and play on from the same sentence.
     *  If another app still holds the sound, Android tells us when it lets go (onFocus GAIN). */
    private final Runnable callWait = new Runnable() { @Override public void run() {
        if (!callPause || items.isEmpty()) return;
        if (phoneCall()) { h.postDelayed(this, 2000); return; }
        if (focusReq == null && takeFocus() == AudioManager.AUDIOFOCUS_REQUEST_DELAYED) return;
        callPause = false; playing = true; savePos(); update();
        h.postDelayed(() -> { if (playing) speakCurrent(true); }, 1000);
    } };

    /** sound taken or given back. A short loss (incoming call, ringing, a voice message) pauses and comes back by itself.
     *  A notification beep only asks us to be quieter (duck): keep playing. Another player taking the sound for good: pause. */
    private void onFocus(int fc) {
        try {
            if (fc == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT) {
                if (playing) { playing = false; callPause = true; tts.stop(); stopMp(); h.removeCallbacks(watch); savePos(); update(); }
            } else if (fc == AudioManager.AUDIOFOCUS_LOSS && (playing || callPause) && inCall()) {
                // some phones take the sound for good when a call comes: pause, wait for the call to end, then play on
                playing = false; callPause = true; tts.stop(); stopMp(); h.removeCallbacks(watch); dropFocus(); savePos(); update();
                h.removeCallbacks(callWait); h.postDelayed(callWait, 2000);
            } else if (fc == AudioManager.AUDIOFOCUS_LOSS) {
                if (playing || callPause) { playing = false; callPause = false; tts.stop(); stopMp(); h.removeCallbacks(watch); dropFocus(); savePos(); update(); }
            } else if (fc == AudioManager.AUDIOFOCUS_GAIN) {
                if (callPause && !items.isEmpty()) {
                    callPause = false; playing = true; savePos(); update();
                    // a second for the call sound to end, then on from the same sentence
                    h.postDelayed(() -> { if (playing && !callPause) speakCurrent(true); }, 1000);
                }
            }
        } catch (Exception e) { }
    }

    private void dropFocus() {
        if (focusReq == null) return;
        try {
            AudioManager am = (AudioManager) getSystemService(AUDIO_SERVICE);
            if (am != null) {
                if (Build.VERSION.SDK_INT >= 26 && focusReq instanceof AudioFocusRequest) am.abandonAudioFocusRequest((AudioFocusRequest) focusReq);
                else am.abandonAudioFocus(focusL);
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
        h.removeCallbacks(watch);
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
