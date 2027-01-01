package com.amalmani.mtsstudy;

import android.app.AlarmManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.media.AudioAttributes;
import android.media.RingtoneManager;
import android.net.Uri;
import android.os.Build;
import org.json.JSONArray;
import org.json.JSONObject;
import java.util.Calendar;

/** Daily study reminders (routine blocks). They ring even when the app is closed, and come back after a restart. */
public class Alarms extends BroadcastReceiver {
    static final String PREFS = "mts", KEY = "alarms", CHANNEL = "study_alarm_ring2";

    static void save(Context c, String json) {
        c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY, json).apply();
    }

    static JSONArray saved(Context c) {
        try { return new JSONArray(c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, "[]")); }
        catch (Exception e) { return new JSONArray(); }
    }

    static PendingIntent pi(Context c, int i, JSONObject b) {
        Intent it = new Intent(c, Alarms.class).setAction("com.amalmani.mtsstudy.ALARM_" + i)
                .putExtra("i", i).putExtra("label", b.optString("label")).putExtra("id", b.optString("id"))
                .putExtra("from", b.optString("from")).putExtra("to", b.optString("to"));
        return PendingIntent.getBroadcast(c, 100 + i, it, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    static void scheduleSaved(Context c) {
        AlarmManager am = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
        if (am == null) return;
        for (int i = 0; i < 6; i++) am.cancel(pi(c, i, new JSONObject()));
        JSONArray a = saved(c);
        for (int i = 0; i < a.length() && i < 6; i++) {
            JSONObject b = a.optJSONObject(i);
            if (b != null) schedule(c, am, i, b);
        }
        scheduleDayQ(c, am);
        scheduleNudge(c, am);
        StudyBreak.schedule(c);
    }

    /** 10 AM and 12 noon: "What work do you have today, and how long will it take?" (he knows his day only after 9:30). */
    static final int[] DAYQ_AT = {10 * 60, 12 * 60};

    static PendingIntent dayQPi(Context c, int k) {
        return PendingIntent.getBroadcast(c, 150 + k, new Intent(c, Alarms.class).setAction("com.amalmani.mtsstudy.DAYQ").putExtra("k", k),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    static void scheduleDayQ(Context c, AlarmManager am) {
        for (int k = 0; k < DAYQ_AT.length; k++) {
            Calendar t = Calendar.getInstance();
            t.set(Calendar.HOUR_OF_DAY, DAYQ_AT[k] / 60); t.set(Calendar.MINUTE, DAYQ_AT[k] % 60); t.set(Calendar.SECOND, 0); t.set(Calendar.MILLISECOND, 0);
            if (t.getTimeInMillis() <= System.currentTimeMillis() + 1000) t.add(Calendar.DAY_OF_MONTH, 1);
            try {
                if (Build.VERSION.SDK_INT >= 23) am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, t.getTimeInMillis(), dayQPi(c, k));
                else am.set(AlarmManager.RTC_WAKEUP, t.getTimeInMillis(), dayQPi(c, k));
            } catch (Exception e) { }
        }
    }

    static int today() { return (int) ((System.currentTimeMillis() + 19800000L) / 86400000L); }

    /** the app was opened today (MainActivity.onResume) */
    static void markOpened(Context c) {
        c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putInt("lastOpen", today()).apply();
    }

    static PendingIntent nudgePi(Context c) {
        return PendingIntent.getBroadcast(c, 160, new Intent(c, Alarms.class).setAction("com.amalmani.mtsstudy.NUDGE"),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    /** 8 PM every day: if the app was not opened today, remind him what is left */
    static void scheduleNudge(Context c, AlarmManager am) {
        Calendar t = Calendar.getInstance();
        t.set(Calendar.HOUR_OF_DAY, 20); t.set(Calendar.MINUTE, 0); t.set(Calendar.SECOND, 0); t.set(Calendar.MILLISECOND, 0);
        if (t.getTimeInMillis() <= System.currentTimeMillis() + 1000) t.add(Calendar.DAY_OF_MONTH, 1);
        try {
            if (Build.VERSION.SDK_INT >= 23) am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, t.getTimeInMillis(), nudgePi(c));
            else am.set(AlarmManager.RTC_WAKEUP, t.getTimeInMillis(), nudgePi(c));
        } catch (Exception e) { }
    }

    static boolean nudge(Context c) {
        android.content.SharedPreferences sp = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        if (sp.getInt("lastOpen", -1) == today()) return false;  // he studied today: stay quiet
        NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
        Sound.channel(nm, CHANNEL, "Study routine", "Wake-up, daily mock and study reminders (the app plays the alarm sound itself)");
        Intent open = new Intent(c, MainActivity.class).putExtra("hash", "today")
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent tap = PendingIntent.getActivity(c, 161, open, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        String coach = sp.getString("coach", "");
        String text = "You have not opened the app today. " + (coach.isEmpty() ? "Do today's class and the short test." : coach);
        Notification.Builder nb = Build.VERSION.SDK_INT >= 26 ? new Notification.Builder(c, CHANNEL) : new Notification.Builder(c);
        nb.setSmallIcon(android.R.drawable.ic_lock_idle_alarm).setContentTitle("MTS Study: today is not done yet 📚")
                .setContentText(text).setStyle(new Notification.BigTextStyle().bigText(text))
                .setContentIntent(tap).setAutoCancel(true).setCategory(Notification.CATEGORY_REMINDER);
        try { if (nm != null) nm.notify(160, nb.build()); } catch (SecurityException e) { }
        return true;
    }

    static void dayQ(Context c) {
        NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
        String ch = "day_question";
        if (Build.VERSION.SDK_INT >= 26 && nm != null && nm.getNotificationChannel(ch) == null)
            nm.createNotificationChannel(new android.app.NotificationChannel(ch, "Morning question", NotificationManager.IMPORTANCE_DEFAULT));
        Intent open = new Intent(c, MainActivity.class).putExtra("hash", "dayq")
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent tap = PendingIntent.getActivity(c, 151, open, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        if (StudyBreak.quiet(c)) return;  // he already said he is busy until later
        String text = "What work do you have today, and how many hours will it take? Tell the app, and it will keep quiet till then and plan your study.";
        Notification.Builder nb = Build.VERSION.SDK_INT >= 26 ? new Notification.Builder(c, ch) : new Notification.Builder(c);
        nb.setSmallIcon(android.R.drawable.ic_menu_my_calendar).setContentTitle("How is your work today? 💼")
                .setContentText(text).setStyle(new Notification.BigTextStyle().bigText(text)).setContentIntent(tap).setAutoCancel(true);
        try { if (nm != null) nm.notify(150, nb.build()); } catch (SecurityException e) { }
    }

    static void schedule(Context c, AlarmManager am, int i, JSONObject b) {
        String[] hm = b.optString("from", "").split(":");
        if (hm.length < 2) return;
        Calendar t = Calendar.getInstance();
        try {
            t.set(Calendar.HOUR_OF_DAY, Integer.parseInt(hm[0]));
            t.set(Calendar.MINUTE, Integer.parseInt(hm[1]));
        } catch (NumberFormatException e) { return; }
        t.set(Calendar.SECOND, 0);
        t.set(Calendar.MILLISECOND, 0);
        if (t.getTimeInMillis() <= System.currentTimeMillis() + 1000) t.add(Calendar.DAY_OF_MONTH, 1);
        PendingIntent p = pi(c, i, b);
        boolean exact = Build.VERSION.SDK_INT < 31 || am.canScheduleExactAlarms();
        try {
            if (exact) {
                PendingIntent show = PendingIntent.getActivity(c, 200 + i, new Intent(c, MainActivity.class),
                        PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
                am.setAlarmClock(new AlarmManager.AlarmClockInfo(t.getTimeInMillis(), show), p);
            } else if (Build.VERSION.SDK_INT >= 23) {
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, t.getTimeInMillis(), p);
            } else {
                am.set(AlarmManager.RTC_WAKEUP, t.getTimeInMillis(), p);
            }
        } catch (SecurityException e) {
            am.set(AlarmManager.RTC_WAKEUP, t.getTimeInMillis(), p);
        }
    }

    static void holdMock(Context c, Intent intent) {
        AlarmManager am = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
        if (am == null) return;
        int i = intent.getIntExtra("i", 0);
        Intent it = new Intent(c, Alarms.class).setAction("com.amalmani.mtsstudy.ALARM_LATER_" + i);
        if (intent.getExtras() != null) it.putExtras(intent.getExtras());
        it.putExtra("held", intent.getIntExtra("held", 0) + 1);
        PendingIntent p = PendingIntent.getBroadcast(c, 400 + i, it, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        long t = System.currentTimeMillis() + 10 * 60000L;
        try {
            if (Build.VERSION.SDK_INT >= 23) am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, t, p);
            else am.set(AlarmManager.RTC_WAKEUP, t, p);
        } catch (Exception e) { }
    }

    /** 7 PM: show a notification and play today's motivation talk aloud, even when the app is closed. */
    static void motivation(Context c, Intent intent) {
        NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
        Sound.channel(nm, CHANNEL, "Study routine", "Wake-up, daily mock and study reminders (the app plays the alarm sound itself)");
        Intent open = new Intent(c, MainActivity.class).putExtra("hash", "motiv")
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent tap = PendingIntent.getActivity(c, 300 + intent.getIntExtra("i", 0), open, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        String text = "Listen to today's talk, then press Start. Study 1: GA + English.";
        Notification.Builder nb = Build.VERSION.SDK_INT >= 26 ? new Notification.Builder(c, CHANNEL) : new Notification.Builder(c);
        nb.setSmallIcon(android.R.drawable.ic_lock_idle_alarm).setContentTitle("MTS Study: 7 PM motivation 🔥")
                .setContentText(text).setContentIntent(tap).setAutoCancel(true).setCategory(Notification.CATEGORY_ALARM)
                .setFullScreenIntent(tap, true);  // opens the motivation screen by itself, even on the lock screen
        if (Build.VERSION.SDK_INT < 26) nb.setPriority(Notification.PRIORITY_MAX);
        try { if (nm != null) nm.notify(500 + intent.getIntExtra("i", 0), nb.build()); } catch (SecurityException e) { }
        try {
            JSONArray all = saved(c); String say = null;
            for (int k = 0; k < all.length(); k++) { JSONObject o = all.optJSONObject(k); if (o != null && "motiv".equals(o.optString("id"))) say = o.optString("say", null); }
            if (say == null || say.isEmpty()) return;
            if (ListenService.isPlaying()) return;  // an audio class is playing: don't cut it; the talk is on the motivation screen
            JSONArray talks = new JSONArray(say);
            if (talks.length() == 0) return;
            int day = (int) ((System.currentTimeMillis() + 19800000L) / 86400000L);
            JSONArray list = talks.optJSONArray(day % talks.length());
            if (list == null) { list = new JSONArray(); list.put(talks.getJSONObject(day % talks.length())); }
            Intent it = new Intent(c, ListenService.class).setAction(ListenService.A_PLAY)
                    .putExtra("list", list.toString()).putExtra("name", "7 PM motivation").putExtra("start", 0).putExtra("rate", 0.9f);
            if (Build.VERSION.SDK_INT >= 26) c.startForegroundService(it); else c.startService(it);
        } catch (Exception e) { }
    }

    @Override
    public void onReceive(Context c, Intent intent) {
        String action = intent.getAction() == null ? "" : intent.getAction();
        if (action.equals(Intent.ACTION_BOOT_COMPLETED) || action.equals("android.intent.action.MY_PACKAGE_REPLACED")) {
            scheduleSaved(c);
            QuickQuiz.schedule(c);
            return;
        }
        if (action.equals(StudyBreak.ACTION)) { StudyBreak.fire(c); return; }
        if (action.equals("com.amalmani.mtsstudy.NUDGE")) {
            boolean shown = nudge(c);
            AlarmManager am = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
            if (am != null) scheduleNudge(c, am);
            if (shown) Sound.play(c, false, 4000, goAsync());
            return;
        }
        if (action.equals("com.amalmani.mtsstudy.DAYQ")) {
            dayQ(c);
            AlarmManager am = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
            if (am != null) scheduleDayQ(c, am);
            return;
        }
        String id = intent.getStringExtra("id"), label = intent.getStringExtra("label");
        String from = intent.getStringExtra("from"), to = intent.getStringExtra("to");
        NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
        Uri sound = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM);
        Sound.cleanOld(nm, "study_alarm");
        Sound.channel(nm, CHANNEL, "Study routine", "Wake-up, daily mock and study reminders (the app plays the alarm sound itself)");
        // Night plan: Saturday night is a full-sleep rest night, so no 1 AM study reminder on Sunday
        boolean night = false; JSONArray all = saved(c);
        for (int k = 0; k < all.length(); k++) { JSONObject o = all.optJSONObject(k); if (o != null && "sleep".equals(o.optString("id"))) night = true; }
        if (night && "am".equals(id) && Calendar.getInstance().get(Calendar.DAY_OF_WEEK) == Calendar.SUNDAY) { scheduleSaved(c); return; }
        if ("motiv".equals(id)) { motivation(c, intent); scheduleSaved(c); return; }
        // daily mock reminder while he is studying: hold it, look again every 10 minutes (at most 6 hours), show it once he stops
        if ("mock".equals(id) && StudyBreak.studying(c) && intent.getIntExtra("held", 0) < 36) {
            holdMock(c, intent);
            if (intent.getIntExtra("held", 0) == 0) scheduleSaved(c);
            return;
        }
        String hash = "am".equals(id) ? "wake" : "mock".equals(id) ? "practice" : "myday";
        Intent open = new Intent(c, MainActivity.class).putExtra("hash", hash)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent tap = PendingIntent.getActivity(c, 300 + intent.getIntExtra("i", 0), open,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        String text = "am".equals(id) ? "Wake up! Answer the 3-question wake check and start studying (" + from + "–" + to + ")."
                : "mock".equals(id) ? "Time for today's compulsory mock test (" + from + ")."
                : "sleep".equals(id) ? "Time to sleep. Phone away, lights off. Sleep saves what you studied. Wake at " + to + "."
                : "pm".equals(id) && night ? "Night study part 2 (" + from + "–" + to + "): mistakes, revision and the State GK quiz."
                : "Evening study time (" + from + "–" + to + "). Open the app and press Start.";
        Notification.Builder nb = Build.VERSION.SDK_INT >= 26 ? new Notification.Builder(c, CHANNEL) : new Notification.Builder(c);
        nb.setSmallIcon(android.R.drawable.ic_lock_idle_alarm).setContentTitle("MTS Study: " + (label == null ? "Study time" : label))
                .setContentText(text).setStyle(new Notification.BigTextStyle().bigText(text))
                .setContentIntent(tap).setAutoCancel(true).setCategory(Notification.CATEGORY_ALARM);
        if (Build.VERSION.SDK_INT < 26) nb.setPriority(Notification.PRIORITY_MAX);
        try { if (nm != null) nm.notify(500 + intent.getIntExtra("i", 0), nb.build()); } catch (SecurityException e) { }
        scheduleSaved(c);  // set tomorrow's reminders
        // wake-up rings longer with the alarm tone; other reminders ring briefly
        Sound.play(c, "am".equals(id), "am".equals(id) ? 9000 : 4000, goAsync());
    }
}
