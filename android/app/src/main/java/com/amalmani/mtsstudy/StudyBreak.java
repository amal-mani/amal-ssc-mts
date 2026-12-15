package com.amalmani.mtsstudy;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.media.AudioManager;
import android.os.Build;
import org.json.JSONArray;
import org.json.JSONObject;
import java.util.Calendar;

/**
 * Study breaks inside music and stories: every N minutes (6 AM to 5 PM), if another app is playing
 * music or a story, the app pauses it, plays about 10 minutes of new topics and questions from the
 * Bus mode audio, then gives the music back. The next break is counted from the end of this one.
 */
class StudyBreak {
    static final String ACTION = "com.amalmani.mtsstudy.BREAK";
    static final String PREFS = "mts";

    static SharedPreferences p(Context c) { return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE); }

    /** "Busy with work until ...": no study breaks, pop-up quiz or check-ins until then. */
    static long quietUntil(Context c) { return p(c).getLong("quiet_until", 0); }
    static boolean quiet(Context c) { return quietUntil(c) > System.currentTimeMillis(); }
    static void setQuiet(Context c, long until) { p(c).edit().putLong("quiet_until", until).apply(); }

    /** Is he studying right now? An audio class is playing (or paused for a phone call), a video class is open in the
     *  app's browser, or a test is going on (the page marks that, and the mark runs out by itself 15 minutes after the last question). */
    static boolean studying(Context c) {
        return ListenService.isPlaying() || BrowserActivity.shown || p(c).getLong("study_until", 0) > System.currentTimeMillis();
    }
    static void setStudying(Context c, long until) { p(c).edit().putLong("study_until", until).apply(); }

    static int minutes(Context c) { return p(c).getInt("brk_min", 0); }

    /** how long one break plays, in seconds (about 10 minutes), and how much of it may be topics */
    static final int BREAK_S = 570, TOPIC_S = 330, MAX_ITEMS = 40;

    static void set(Context c, int min) { p(c).edit().putInt("brk_min", min).apply(); schedule(c); }

    static PendingIntent pi(Context c) {
        return PendingIntent.getBroadcast(c, 160, new Intent(c, Alarms.class).setAction(ACTION),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    static void schedule(Context c) { schedule(c, 0); }

    /** the next break: N minutes from now, plus the time the break that just started will play */
    static void schedule(Context c, long extraMs) {
        AlarmManager am = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
        if (am == null) return;
        am.cancel(pi(c));
        // Study breaks in songs were taken out on Amal's word (13 Dec 2026): he learns from the story classes now.
        // The alarm is only cancelled, so a break set up on an older version never plays again.
        if (am != null) return;
        int m = minutes(c);
        if (m <= 0) return;
        long at = System.currentTimeMillis() + extraMs + m * 60000L;
        try {
            // an exact alarm is allowed to start the player from the background (Android 12+)
            boolean exact = Build.VERSION.SDK_INT < 31 || am.canScheduleExactAlarms();
            if (Build.VERSION.SDK_INT >= 23 && exact) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi(c));
            else if (Build.VERSION.SDK_INT >= 23) am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi(c));
            else am.set(AlarmManager.RTC_WAKEUP, at, pi(c));
        } catch (Exception e) { }
    }

    static void fire(Context c) {
        if (c != null) { schedule(c); return; }  // study breaks are off for good (see schedule)
        long played = 0;
        try {
            int h = Calendar.getInstance().get(Calendar.HOUR_OF_DAY), mi = Calendar.getInstance().get(Calendar.MINUTE);
            boolean day = h >= 6 && h < 17;  // 6 AM to 5 PM only
            AudioManager am = (AudioManager) c.getSystemService(Context.AUDIO_SERVICE);
            if (day && !quiet(c) && am != null && am.isMusicActive() && !ListenService.isPlaying()) played = play(c);
        } catch (Exception e) { }
        schedule(c, played * 1000L);
    }

    /** about how many seconds an item plays: speech at roughly 9 letters a second (measured on the real files), plus its pauses */
    static int secs(JSONObject it) {
        JSONArray parts = it.optJSONArray("parts");
        if (parts == null) return 0;
        int ms = 0;
        for (int k = 0; k < parts.length(); k++) {
            JSONObject x = parts.optJSONObject(k);
            if (x == null) continue;
            ms += x.optString("text").length() * 1000 / 9 + x.optInt("pause", 500);
        }
        return ms / 1000;
    }

    /** an item's own key: its first audio file (named from its words), so the same topic has the same key every day */
    static String key(JSONObject it) {
        JSONArray parts = it.optJSONArray("parts");
        JSONObject x = parts != null && parts.length() > 0 ? parts.optJSONObject(0) : null;
        return x != null && !x.optString("file").isEmpty() ? x.optString("file") : it.optString("kind") + "|" + it.optString("title");
    }

    /** a new topic: today's class (not the revision of an old class), today's shortcuts and today's words */
    static boolean isTopic(JSONObject it) {
        String k = it.optString("kind");
        if ("trick".equals(k) || "word".equals(k)) return true;
        if (!"lesson".equals(k)) return false;
        JSONArray parts = it.optJSONArray("parts");
        return parts != null && parts.length() > 0 && parts.optJSONObject(0).optString("text").startsWith("Today's class");
    }

    /** keys of topics and questions already played in a study break (the newest 1500) */
    static JSONArray seen(Context c) {
        try { return new JSONArray(p(c).getString("brk_seen", "[]")); } catch (Exception e) { return new JSONArray(); }
    }

    static boolean has(JSONArray a, String k) {
        for (int i = 0; i < a.length(); i++) if (k.equals(a.optString(i))) return true;
        return false;
    }

    static void remember(Context c, JSONArray seen) {
        JSONArray keep = new JSONArray();
        for (int i = Math.max(0, seen.length() - 1500); i < seen.length(); i++) keep.put(seen.optString(i));
        p(c).edit().putString("brk_seen", keep.toString()).apply();
    }

    /** a question already heard, going round from where the last break stopped (only when no new one is left) */
    static JSONObject again(Context c, JSONArray all) throws Exception {
        int start = p(c).getInt("brk_q", 0);
        if (start >= all.length()) start = 0;
        for (int t = 0; t < all.length(); t++) {
            int i = (start + t) % all.length();
            JSONObject it = all.getJSONObject(i);
            String k = it.optString("kind");
            if ("quiz".equals(k) || "newsquiz".equals(k)) { p(c).edit().putInt("brk_q", i + 1).apply(); return it; }
        }
        return null;
    }

    static void add(JSONArray list, JSONObject it) throws Exception {
        JSONArray parts = it.getJSONArray("parts"), files = new JSONArray();
        StringBuilder text = new StringBuilder();
        for (int k = 0; k < parts.length(); k++) {
            JSONObject x = parts.getJSONObject(k);
            files.put(new JSONObject().put("path", x.getString("path")).put("pause", x.optInt("pause", 500)));
            text.append(x.optString("text")).append(' ');
        }
        list.put(new JSONObject().put("title", it.optString("title")).put("text", text.toString().trim()).put("files", files.toString()));
    }

    /**
     * A 10-minute break: new topics first (today's class, shortcuts and words not played in a break before),
     * then questions until about 10 minutes are filled, new questions first. Old topics never come back.
     * When today's new topics are used up, the break is questions only, until the next day's audio.
     * Returns about how many seconds it plays (0 when nothing is played).
     */
    static long play(Context c) throws Exception {
        String ready = AudioPack.ready(c);
        if (ready.isEmpty()) return 0;
        JSONArray all = new JSONObject(ready).getJSONArray("items"), list = new JSONArray(), seen = seen(c);
        list.put(new JSONObject().put("title", "Study break").put("text", "Study break. Ten minutes of study. Your music will come back after this."));
        int used = 0, n = 0;
        for (int i = 0; i < all.length(); i++) {
            JSONObject it = all.getJSONObject(i);
            if (used >= TOPIC_S || n >= MAX_ITEMS) break;
            if (isTopic(it) && !has(seen, key(it))) { add(list, it); seen.put(key(it)); used += secs(it); n++; }
        }
        for (int i = 0; i < all.length() && used < BREAK_S && n < MAX_ITEMS; i++) {
            JSONObject it = all.getJSONObject(i);
            String k = it.optString("kind");
            if (("quiz".equals(k) || "newsquiz".equals(k)) && !has(seen, key(it))) { add(list, it); seen.put(key(it)); used += secs(it); n++; }
        }
        while (used < BREAK_S && n < MAX_ITEMS) {
            JSONObject q = again(c, all);
            if (q == null) break;
            add(list, q); used += secs(q); n++;
        }
        if (n == 0) return 0;
        remember(c, seen);
        list.put(new JSONObject().put("title", "Well done").put("text", "Well done. Back to your music."));
        Intent it = new Intent(c, ListenService.class).setAction(ListenService.A_PLAY)
                .putExtra("list", list.toString()).putExtra("name", "10-minute study break").putExtra("start", 0)
                .putExtra("rate", 0.9f).putExtra("focus", true);
        if (Build.VERSION.SDK_INT >= 26) c.startForegroundService(it); else c.startService(it);
        return used + 10;
    }
}
