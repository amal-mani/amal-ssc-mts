package com.amalmani.mtsstudy;

import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.media.AudioAttributes;
import android.media.AudioManager;
import android.media.Ringtone;
import android.media.RingtoneManager;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.VibrationEffect;
import android.os.Vibrator;

/**
 * Plays the reminder sound ourselves instead of relying on the notification channel.
 * Many phones mute an app's channel (battery savers, an old muted channel, "silent" notifications),
 * so the pop-up quiz and study reminders came without any sound. This always rings at alarm volume.
 */
public class Sound {
    /** remove old channels whose sound setting may have been muted, so new silent-but-loud channels are used */
    static void cleanOld(NotificationManager nm, String... ids) {
        if (Build.VERSION.SDK_INT < 26 || nm == null) return;
        for (String id : ids) try { if (nm.getNotificationChannel(id) != null) nm.deleteNotificationChannel(id); } catch (Exception e) { }
    }

    /** high-importance channel with no channel sound (the app plays the sound itself, so it never plays twice) */
    static void channel(NotificationManager nm, String id, String name, String desc) {
        if (Build.VERSION.SDK_INT < 26 || nm == null || nm.getNotificationChannel(id) != null) return;
        NotificationChannel ch = new NotificationChannel(id, name, NotificationManager.IMPORTANCE_HIGH);
        ch.setDescription(desc);
        ch.setSound(null, null);
        ch.enableVibration(true);
        ch.setVibrationPattern(new long[]{0, 300, 150, 300});
        ch.setBypassDnd(false);
        nm.createNotificationChannel(ch);
    }

    /**
     * Ring for ms milliseconds. alarmTone = true uses the phone's alarm tone (wake-up), false the notification tone.
     * pr (may be null) keeps the receiver alive until the sound ends.
     */
    static void play(Context c, boolean alarmTone, long ms, BroadcastReceiver.PendingResult pr) {
        Ringtone r = null;
        try {
            Uri u = RingtoneManager.getDefaultUri(alarmTone ? RingtoneManager.TYPE_ALARM : RingtoneManager.TYPE_NOTIFICATION);
            if (u == null) u = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE);
            r = RingtoneManager.getRingtone(c.getApplicationContext(), u);
            if (r != null) {
                if (Build.VERSION.SDK_INT >= 21) r.setAudioAttributes(new AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ALARM).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build());
                else r.setStreamType(AudioManager.STREAM_ALARM);
                r.play();
            }
        } catch (Exception e) { r = null; }
        try {
            Vibrator v = (Vibrator) c.getSystemService(Context.VIBRATOR_SERVICE);
            if (v != null) {
                long[] pat = {0, 400, 200, 400};
                if (Build.VERSION.SDK_INT >= 26) v.vibrate(VibrationEffect.createWaveform(pat, -1)); else v.vibrate(pat, -1);
            }
        } catch (Exception e) { }
        final Ringtone rr = r;
        new Handler(Looper.getMainLooper()).postDelayed(() -> {
            try { if (rr != null && rr.isPlaying()) rr.stop(); } catch (Exception e) { }
            try { if (pr != null) pr.finish(); } catch (Exception e) { }
        }, ms);
    }
}
