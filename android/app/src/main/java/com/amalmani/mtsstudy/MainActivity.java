package com.amalmani.mtsstudy;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;
import android.speech.RecognitionListener;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;
import java.util.ArrayList;
import android.view.View;
import android.view.WindowManager;
import android.webkit.JavascriptInterface;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import androidx.webkit.WebViewAssetLoader;
import java.util.Locale;

/** MTS Study: the study app runs from files inside the APK, so it works offline. */
public class MainActivity extends Activity {
    static final String HOME = "https://appassets.androidplatform.net/assets/www/index.html";
    private WebView web;
    private TextToSpeech tts;

    @Override
    protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        wakeFor(getIntent());
        final WebViewAssetLoader loader = new WebViewAssetLoader.Builder()
                .addPathHandler("/assets/", new WebViewAssetLoader.AssetsPathHandler(this)).build();
        web = new WebView(this);
        web.setBackgroundColor(0xFF0E1014);
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        // debug builds only (the play test): lets the test drive the page; the phone's release app is not debuggable
        if ((getApplicationInfo().flags & android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE) != 0) WebView.setWebContentsDebuggingEnabled(true);
        s.setDomStorageEnabled(true);
        s.setDatabaseEnabled(true);
        s.setSupportMultipleWindows(false);
        s.setMediaPlaybackRequiresUserGesture(false);
        tts = new TextToSpeech(this, status -> {
            if (status == TextToSpeech.SUCCESS) { tts.setLanguage(new Locale("en", "IN")); tts.setSpeechRate(0.9f);
                tts.setOnUtteranceProgressListener(new UtteranceProgressListener() {
                    @Override public void onStart(String id) { }
                    @Override public void onDone(String id) { ttsDone(id); }
                    @Override public void onError(String id) { ttsDone(id); }
                }); }
        });
        web.addJavascriptInterface(new Speaker(), "AndroidTTS");
        web.addJavascriptInterface(new AppBridge(), "AndroidApp");
        web.setWebViewClient(new WebViewClient() {
            @Override
            public WebResourceResponse shouldInterceptRequest(WebView v, WebResourceRequest r) {
                return loader.shouldInterceptRequest(r.getUrl());
            }
            @Override
            public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) {
                Uri u = r.getUrl();
                if ("appassets.androidplatform.net".equals(u.getHost())) return false;
                openLink(u);
                return true;
            }
        });
        setContentView(web);
        if (saved != null) web.restoreState(saved); else web.loadUrl(HOME + hashFrom(getIntent()));
        Alarms.scheduleSaved(this);
        AudioPack.sync(this);
        ListenService.listener = json -> { if (web != null) web.post(() -> web.evaluateJavascript("window.mtsListenStatus&&mtsListenStatus(" + json + ")", null)); };
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED)
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 8);
    }

    /** Falcon (Classplus) and Testbook open inside the app; other links open in the phone's browser. */
    void openLink(Uri u) {
        String h = u.getHost() == null ? "" : u.getHost();
        boolean inside = h.endsWith("classplusapp.com") || h.endsWith("testbook.com") || h.endsWith("youtube.com") || h.equals("youtu.be");
        try {
            if (inside) startActivity(new Intent(this, BrowserActivity.class).setData(u));
            else startActivity(new Intent(Intent.ACTION_VIEW, u));
        } catch (Exception e) { }
    }

    static String hashFrom(Intent i) {
        String h = i == null ? null : i.getStringExtra("hash");
        return h == null || h.isEmpty() ? "" : "#" + h;
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        String h = hashFrom(intent);
        wakeFor(intent);
        if (!h.isEmpty() && web != null) web.evaluateJavascript("location.hash='" + h.substring(1) + "';if('" + h + "'==='#motiv'&&window.mtsMotivOpen)mtsMotivOpen()", null);
    }

    /** 7 PM motivation: switch the screen on and show the app over the lock screen. */
    void wakeFor(Intent i) {
        if (!"#motiv".equals(hashFrom(i))) return;
        try {
            if (Build.VERSION.SDK_INT >= 27) { setShowWhenLocked(true); setTurnScreenOn(true); }
            else getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED | android.view.WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON);
        } catch (Exception e) { }
    }

    @Override
    protected void onStop() {
        super.onStop();
        // a downloaded update installs now, while the app is off the screen, unless a class is playing
        try {
            final java.io.File f = Updater.readyFile;
            if (f != null && f.exists() && Updater.silentOk(this) && !ListenService.isPlaying()) {
                Updater.readyFile = null; Updater.readyUrl = null;
                final android.content.Context ctx = getApplicationContext();
                new Thread(() -> { try { Updater.install(ctx, f); } catch (Exception e) { } }).start();
            }
        } catch (Exception e) { }
        try {
            if (Build.VERSION.SDK_INT >= 27) { setShowWhenLocked(false); setTurnScreenOn(false); }
            else getWindow().clearFlags(android.view.WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED | android.view.WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON);
        } catch (Exception e) { }
    }

    /** Audio stopping in the pocket (Amal, 23 Dec 2026): ask Android once to let the app run with the screen off.
     *  The phone shows its own "Allow app to always run in background?" box. Asked again only after 2 days, or when he taps the button. */
    void askBackground(boolean force) {
        runOnUiThread(() -> {
            try {
                if (Build.VERSION.SDK_INT < 23) return;
                android.os.PowerManager pm = (android.os.PowerManager) getSystemService(POWER_SERVICE);
                if (pm == null || pm.isIgnoringBatteryOptimizations(getPackageName())) return;
                android.content.SharedPreferences p = getSharedPreferences("mts_bg", MODE_PRIVATE);
                long last = p.getLong("asked", 0), now = System.currentTimeMillis();
                if (!force && now - last < 2L * 24 * 60 * 60 * 1000) return;
                p.edit().putLong("asked", now).apply();
                Intent it = new Intent(android.provider.Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:" + getPackageName()));
                try { startActivity(it); } catch (Exception e) { startActivity(new Intent(android.provider.Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)); }
            } catch (Exception e) { }
        });
    }

    /* ---------- Walk quiz (Amal, 25 Dec 2026): the app reads a question, he answers by voice ---------- */
    private SpeechRecognizer sr;
    void js(String code) { if (web != null) web.post(() -> web.evaluateJavascript(code, null)); }
    void ttsDone(String id) {
        if (id != null && id.startsWith("v_")) js("window.__ttsDone&&__ttsDone(" + org.json.JSONObject.quote(id.substring(2)) + ")");
    }
    void voiceResult(String text, String err) {
        js("window.__voiceRes&&__voiceRes(" + org.json.JSONObject.quote(text == null ? "" : text) + "," + org.json.JSONObject.quote(err == null ? "" : err) + ")");
    }
    void startListening(String lang) {
        try {
            if (!SpeechRecognizer.isRecognitionAvailable(this)) { voiceResult("", "none"); return; }
            if (Build.VERSION.SDK_INT >= 23 && checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, 11);
                voiceResult("", "perm");
                return;
            }
            if (sr == null) {
                sr = SpeechRecognizer.createSpeechRecognizer(this);
                sr.setRecognitionListener(new RecognitionListener() {
                    @Override public void onReadyForSpeech(Bundle b) { js("window.__voiceReady&&__voiceReady()"); }
                    @Override public void onBeginningOfSpeech() { }
                    @Override public void onRmsChanged(float v) { }
                    @Override public void onBufferReceived(byte[] b) { }
                    @Override public void onEndOfSpeech() { }
                    @Override public void onError(int code) { voiceResult("", "err" + code); }
                    @Override public void onResults(Bundle b) {
                        ArrayList<String> r = b == null ? null : b.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
                        voiceResult(r == null ? "" : String.join("|", r), "");
                    }
                    @Override public void onPartialResults(Bundle b) { }
                    @Override public void onEvent(int t, Bundle b) { }
                });
            }
            Intent it = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
            it.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
            it.putExtra(RecognizerIntent.EXTRA_LANGUAGE, lang == null || lang.isEmpty() ? "en-IN" : lang);
            it.putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 5);
            it.putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, getPackageName());
            sr.startListening(it);
        } catch (Exception e) { voiceResult("", "fail"); }
    }
    @Override
    public void onRequestPermissionsResult(int code, String[] perms, int[] res) {
        super.onRequestPermissionsResult(code, perms, res);
        if (code == 11) js("window.__voicePerm&&__voicePerm(" + (res.length > 0 && res[0] == PackageManager.PERMISSION_GRANTED) + ")");
    }

    class Speaker {
        @JavascriptInterface
        public void speak(String text) {
            if (tts != null) tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, "mts");
        }
        /** the Stop button in Notes and tricks, and closing the notes */
        @JavascriptInterface
        public void stop() {
            if (tts != null) tts.stop();
        }
    }

    class AppBridge {
        /** what the 8 PM "you have not studied today" note should list: today's left work and weak topics */
        /** "Send my report to Claude": the Android share sheet, so he can pick the Claude app */
        @JavascriptInterface
        public void share(String text) {
            runOnUiThread(() -> {
                try {
                    Intent it = new Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text);
                    startActivity(Intent.createChooser(it, "Send report to"));
                } catch (Exception e) { }
            });
        }
        @JavascriptInterface
        public void setCoach(String text) {
            getSharedPreferences(Alarms.PREFS, MODE_PRIVATE).edit().putString("coach", text == null ? "" : text).apply();
        }
        @JavascriptInterface
        public void listen(String json, String name, int start, float rate) {
            askBackground(false);
            Intent it = new Intent(MainActivity.this, ListenService.class).setAction(ListenService.A_PLAY)
                    .putExtra("list", json).putExtra("name", name).putExtra("start", start).putExtra("rate", rate);
            try { if (Build.VERSION.SDK_INT >= 26) startForegroundService(it); else startService(it); } catch (Exception e) { }
        }
        @JavascriptInterface
        public void listenCmd(String cmd, float rate) {
            if (ListenService.self == null && !ListenService.A_STOP.equals(cmd)) return;
            try { startService(new Intent(MainActivity.this, ListenService.class).setAction(cmd).putExtra("rate", rate)); } catch (Exception e) { }
        }
        /** topic picture for the lock screen and notification: a small PNG made by the page (base64), saved as files/art/<key>.png */
        @JavascriptInterface
        public boolean putArt(String key, String b64) {
            try {
                if (key == null || !key.matches("[A-Za-z0-9_-]{1,60}") || b64 == null || b64.length() > 400000) return false;
                java.io.File d = new java.io.File(getFilesDir(), "art"); if (!d.exists()) d.mkdirs();
                java.io.File f = new java.io.File(d, key + ".png");
                byte[] b = android.util.Base64.decode(b64, android.util.Base64.DEFAULT);
                java.io.FileOutputStream o = new java.io.FileOutputStream(f); o.write(b); o.close();
                return true;
            } catch (Exception e) { return false; }
        }
        @JavascriptInterface
        public boolean hasArt(String key) { try { return key != null && key.matches("[A-Za-z0-9_-]{1,60}") && new java.io.File(new java.io.File(getFilesDir(), "art"), key + ".png").exists(); } catch (Exception e) { return false; } }
        /** true when Android lets the app play on with the screen off (battery optimisation is off for it) */
        @JavascriptInterface
        public boolean bgOk() {
            try { if (Build.VERSION.SDK_INT < 23) return true; android.os.PowerManager pm = (android.os.PowerManager) getSystemService(POWER_SERVICE); return pm == null || pm.isIgnoringBatteryOptimizations(getPackageName()); } catch (Exception e) { return true; }
        }
        @JavascriptInterface
        public void askBg() { askBackground(true); }
        @JavascriptInterface
        public String audioPack() { return AudioPack.ready(MainActivity.this); }
        /** Audio Schedule: ids of the classes that were played to the end (see ListenService.markHeard) */
        @JavascriptInterface
        public String heardIds() { try { return getSharedPreferences("mts_heard", MODE_PRIVATE).getString("ids", ""); } catch (Exception e) { return ""; } }
        @JavascriptInterface
        public int studyBreak() { return StudyBreak.minutes(MainActivity.this); }
        @JavascriptInterface
        public double quietUntil() { return (double) StudyBreak.quietUntil(MainActivity.this); }
        @JavascriptInterface
        public void setQuiet(double untilMs) { StudyBreak.setQuiet(MainActivity.this, (long) untilMs); }
        /** a test is going on until this time (0 = finished): pop-up quiz and mock reminders wait till he is done */
        @JavascriptInterface
        public void setStudying(double untilMs) { StudyBreak.setStudying(MainActivity.this, (long) untilMs); }
        @JavascriptInterface
        public void setStudyBreak(int min) { StudyBreak.set(MainActivity.this, Math.max(0, Math.min(min, 180))); }
        @JavascriptInterface
        public void audioSync() { AudioPack.sync(MainActivity.this); }
        /** natural voice of the audio classes: download these classes (comma list of ids) */
        @JavascriptInterface
        public void wantClasses(String ids) { ClassAudio.want(MainActivity.this, ids); }
        /** that class's natural-voice parts with paths (JSON), or "" until all its files are here */
        @JavascriptInterface
        public String classParts(String id) { return ClassAudio.parts(MainActivity.this, id); }
        /** "ready/asked" classes */
        @JavascriptInterface
        public String classStatus() { return ClassAudio.status; }
        /** "have/total" files of today's natural-voice pack, so the Listen screen can say it is still downloading. */
        @JavascriptInterface
        public String audioStatus() { return AudioPack.status; }
        @JavascriptInterface
        public int version() {
            try { return getPackageManager().getPackageInfo(getPackageName(), 0).versionCode; } catch (Exception e) { return 0; }
        }
        /** auto-update (Amal, 23 Dec 2026): download the new version now; it installs by itself when he leaves the app and nothing plays */
        @JavascriptInterface
        public void updateLater(String url) { Updater.later(MainActivity.this, url); }
        @JavascriptInterface
        public boolean silentOk() { return Updater.silentOk(MainActivity.this); }
        @JavascriptInterface
        public boolean updateReady() { return Updater.readyFile != null; }
        @JavascriptInterface
        public void update(String url) {
            Updater.run(MainActivity.this, url, (pct, msg) -> runOnUiThread(() -> {
                if (web != null) web.evaluateJavascript("window.mtsUpdProgress&&mtsUpdProgress(" + pct + "," + org.json.JSONObject.quote(msg) + ")", null);
            }));
        }
        /** Can the app open the 7 PM screen by itself? (Android 14+ asks the user once.) */
        @JavascriptInterface
        public boolean fsiOK() {
            if (Build.VERSION.SDK_INT < 34) return true;
            try { return ((android.app.NotificationManager) getSystemService(NOTIFICATION_SERVICE)).canUseFullScreenIntent(); } catch (Exception e) { return true; }
        }
        @JavascriptInterface
        public void fsiAsk() {
            if (Build.VERSION.SDK_INT < 34) return;
            try { startActivity(new Intent(android.provider.Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, android.net.Uri.parse("package:" + getPackageName()))); }
            catch (Exception e) { try { startActivity(new Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, getPackageName())); } catch (Exception x) { } }
        }
        @JavascriptInterface
        public void setAlarms(String json) {
            runOnUiThread(() -> {
                if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED)
                    requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 7);
                Alarms.save(MainActivity.this, json);
                Alarms.scheduleSaved(MainActivity.this);
            });
        }
        /** Put a real repeating alarm in the phone's own Clock app (rings until switched off). days: "2,3,4,5,6,7" (Calendar: 1=Sun … 7=Sat), "" = every day. */
        @JavascriptInterface
        public boolean clockAlarm(int hour, int minute, String message, String days) {
            try {
                Intent it = new Intent(android.provider.AlarmClock.ACTION_SET_ALARM)
                        .putExtra(android.provider.AlarmClock.EXTRA_HOUR, hour)
                        .putExtra(android.provider.AlarmClock.EXTRA_MINUTES, minute)
                        .putExtra(android.provider.AlarmClock.EXTRA_MESSAGE, message)
                        .putExtra(android.provider.AlarmClock.EXTRA_VIBRATE, true)
                        .putExtra(android.provider.AlarmClock.EXTRA_SKIP_UI, true)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                if (days != null && !days.trim().isEmpty()) {
                    java.util.ArrayList<Integer> d = new java.util.ArrayList<>();
                    for (String x : days.split(",")) { try { d.add(Integer.parseInt(x.trim())); } catch (NumberFormatException e) { } }
                    if (!d.isEmpty()) it.putExtra(android.provider.AlarmClock.EXTRA_DAYS, d);
                }
                startActivity(it);
                return true;
            } catch (Exception e) { return false; }
        }
        @JavascriptInterface
        public boolean voiceOk() { try { return SpeechRecognizer.isRecognitionAvailable(MainActivity.this); } catch (Exception e) { return false; } }
        @JavascriptInterface
        public void voiceListen(String lang) { runOnUiThread(() -> startListening(lang)); }
        @JavascriptInterface
        public void voiceStop() { runOnUiThread(() -> { try { if (sr != null) sr.cancel(); } catch (Exception e) { } }); }
        @JavascriptInterface
        public void speakThen(String text, String id) {
            if (tts == null) { ttsDone("v_" + id); return; }
            Bundle b = new Bundle();
            if (tts.speak(text, TextToSpeech.QUEUE_FLUSH, b, "v_" + id) != TextToSpeech.SUCCESS) ttsDone("v_" + id);
        }
        @JavascriptInterface
        public void ttsStop() { try { if (tts != null) tts.stop(); } catch (Exception e) { } }
        @JavascriptInterface
        public void widgetRefresh() { QuestionWidget.updateAll(MainActivity.this); }
        @JavascriptInterface
        public void quickSet(String cfg, String qs) {
            runOnUiThread(() -> {
                // ask for notification permission only once for the pop-up quiz
                if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
                        && !QuickQuiz.p(MainActivity.this).getBoolean("asked", false)) {
                    QuickQuiz.p(MainActivity.this).edit().putBoolean("asked", true).apply();
                    requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 9);
                }
                QuickQuiz.save(MainActivity.this, cfg, qs);
                QuestionWidget.updateAll(MainActivity.this);
            });
        }
        @JavascriptInterface
        public String quickTake() { return QuickQuiz.take(MainActivity.this); }
        @JavascriptInterface
        public void quickNow() { QuickQuiz.showNow(MainActivity.this); }
        @JavascriptInterface
        public void keepOn(boolean on) {
            runOnUiThread(() -> {
                if (on) getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
                else getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
            });
        }
        @JavascriptInterface
        public void immersive(boolean on) {
            runOnUiThread(() -> {
                View d = getWindow().getDecorView();
                d.setSystemUiVisibility(on ? (View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY | View.SYSTEM_UI_FLAG_FULLSCREEN
                        | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_LAYOUT_STABLE) : View.SYSTEM_UI_FLAG_VISIBLE);
            });
        }
    }

    /** coming back to the app also finishes or refreshes the natural-voice download */
    @Override protected void onResume() { super.onResume(); AudioPack.sync(this); Alarms.markOpened(this); }

    @Override protected void onSaveInstanceState(Bundle out) { super.onSaveInstanceState(out); web.saveState(out); }
    @Override public void onBackPressed() { if (web.canGoBack()) web.goBack(); else super.onBackPressed(); }
    @Override protected void onDestroy() { ListenService.listener = null; if (tts != null) tts.shutdown(); try { if (sr != null) sr.destroy(); } catch (Exception e) { } super.onDestroy(); }
}
