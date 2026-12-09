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
 * Study breaks inside music and stories: every N minutes (6 AM to 10:30 PM), if another app is playing
 * music or a story, the app pauses it, plays about 2 minutes of a class topic and questions from the
 * Bus mode audio, then gives the music back.
 */
class StudyBreak {
    static final String ACTION = "com.amalmani.mtsstudy.BREAK";
    static final String PREFS = "mts";

    static SharedPreferences p(Context c) { return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE); }

    /** "Busy with work until ...": no study breaks, pop-up quiz or check-ins until then. */
    static long quietUntil(Context c) { return p(c).getLong("quiet_until", 0); }
    static boolean quiet(Context c) { return quietUntil(c) > System.currentTimeMillis(); }
    static void setQuiet(Context c, long until) { p(c).edit().putLong("quiet_until", until).apply(); }

    static int minutes(Context c) { return p(c).getInt("brk_min", 0); }

    static void set(Context c, int min) { p(c).edit().putInt("brk_min", min).apply(); schedule(c); }

    static PendingIntent pi(Context c) {
        return PendingIntent.getBroadcast(c, 160, new Intent(c, Alarms.class).setAction(ACTION),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    static void schedule(Context c) {
        AlarmManager am = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
        if (am == null) return;
        am.cancel(pi(c));
        int m = minutes(c);
        if (m <= 0) return;
        long at = System.currentTimeMillis() + m * 60000L;
        try {
            // an exact alarm is allowed to start the player from the background (Android 12+)
            boolean exact = Build.VERSION.SDK_INT < 31 || am.canScheduleExactAlarms();
            if (Build.VERSION.SDK_INT >= 23 && exact) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi(c));
            else if (Build.VERSION.SDK_INT >= 23) am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi(c));
            else am.set(AlarmManager.RTC_WAKEUP, at, pi(c));
        } catch (Exception e) { }
    }

    static void fire(Context c) {
        try {
            int h = Calendar.getInstance().get(Calendar.HOUR_OF_DAY), mi = Calendar.getInstance().get(Calendar.MINUTE);
            boolean day = h >= 6 && (h < 22 || (h == 22 && mi <= 30));
            AudioManager am = (AudioManager) c.getSystemService(Context.AUDIO_SERVICE);
            if (day && !quiet(c) && am != null && am.isMusicActive() && !ListenService.isPlaying()) play(c);
        } catch (Exception e) { }
        schedule(c);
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

    /** the next item of these kinds, going round the pack from where the last break stopped */
    static JSONObject next(Context c, JSONArray all, String key, String kinds) throws Exception {
        int start = p(c).getInt(key, 0);
        if (start >= all.length()) start = 0;
        for (int t = 0; t < all.length(); t++) {
            int i = (start + t) % all.length();
            JSONObject it = all.getJSONObject(i);
            if (kinds.contains("," + it.optString("kind") + ",")) { p(c).edit().putInt(key, i + 1).apply(); return it; }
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
     * A 2-minute break: one class topic (today's class notes or a shortcut), then questions
     * until about 2 minutes are filled. The next break goes on to the next topic and questions.
     */
    static void play(Context c) throws Exception {
        String ready = AudioPack.ready(c);
        if (ready.isEmpty()) return;
        JSONArray all = new JSONObject(ready).getJSONArray("items"), list = new JSONArray();
        list.put(new JSONObject().put("title", "Study break").put("text", "Study break. Two minutes of class and questions. Your music will come back after this."));
        int used = 0, n = 0;
        JSONObject topic = next(c, all, "brk_t", ",lesson,trick,word,");
        if (topic != null) { add(list, topic); used += secs(topic); n++; }
        while (used < 105 && n < 6) {
            JSONObject q = next(c, all, "brk_q", ",quiz,newsquiz,");
            if (q == null) break;
            add(list, q); used += secs(q); n++;
        }
        if (n == 0) return;
        list.put(new JSONObject().put("title", "Well done").put("text", "Well done. Back to your music."));
        Intent it = new Intent(c, ListenService.class).setAction(ListenService.A_PLAY)
                .putExtra("list", list.toString()).putExtra("name", "2-minute study break").putExtra("start", 0)
                .putExtra("rate", 0.9f).putExtra("focus", true);
        if (Build.VERSION.SDK_INT >= 26) c.startForegroundService(it); else c.startService(it);
    }
}
