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
 * music or a story, the app pauses it, plays about 5 minutes of the Bus mode audio, then gives the music back.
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

    static void play(Context c) throws Exception {
        String ready = AudioPack.ready(c);
        if (ready.isEmpty()) return;
        JSONArray all = new JSONObject(ready).getJSONArray("items"), list = new JSONArray();
        list.put(new JSONObject().put("title", "Study break").put("text", "Study break! Five minutes of news, G K and English. Your music will come back after this."));
        int start = p(c).getInt("brk_i", 0), n = 0, tried = 0;
        if (start >= all.length()) start = 0;
        int i = start;
        while (n < 8 && tried < all.length()) {
            JSONObject it = all.getJSONObject(i);
            i = (i + 1) % all.length(); tried++;
            if ("intro".equals(it.optString("kind"))) continue;
            JSONArray parts = it.getJSONArray("parts"), files = new JSONArray();
            StringBuilder text = new StringBuilder();
            for (int k = 0; k < parts.length(); k++) {
                JSONObject x = parts.getJSONObject(k);
                files.put(new JSONObject().put("path", x.getString("path")).put("pause", x.optInt("pause", 500)));
                text.append(x.optString("text")).append(' ');
            }
            list.put(new JSONObject().put("title", it.optString("title")).put("text", text.toString().trim()).put("files", files.toString()));
            n++;
        }
        p(c).edit().putInt("brk_i", i).apply();
        list.put(new JSONObject().put("title", "Well done").put("text", "Well done. Five minutes of study done. Back to your music."));
        Intent it = new Intent(c, ListenService.class).setAction(ListenService.A_PLAY)
                .putExtra("list", list.toString()).putExtra("name", "5-minute study break").putExtra("start", 0)
                .putExtra("rate", 0.9f).putExtra("focus", true);
        if (Build.VERSION.SDK_INT >= 26) c.startForegroundService(it); else c.startService(it);
    }
}
