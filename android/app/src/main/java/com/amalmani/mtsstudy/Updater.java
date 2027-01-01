package com.amalmani.mtsstudy;

import android.app.Activity;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInstaller;
import android.os.Build;
import android.widget.Toast;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;

/** Self-update: downloads the new APK from GitHub releases and asks Android to install it over this one. */
public class Updater extends BroadcastReceiver {
    interface Progress { void on(int pct, String msg); }

    /** a downloaded update waiting to be installed when the app leaves the screen (auto-update) */
    static volatile File readyFile = null;
    /** the link readyFile came from, so an older downloaded version is never installed over a newer one */
    static volatile String readyUrl = null;
    private static volatile boolean busy = false;

    /** true when Android lets this app update itself with no tap: Android 12+ and the app itself installed the last version */
    static boolean silentOk(Context c) {
        try {
            if (Build.VERSION.SDK_INT < 31) return false;
            String by = c.getPackageManager().getInstallSourceInfo(c.getPackageName()).getInstallingPackageName();
            return c.getPackageName().equals(by);
        } catch (Exception e) { return false; }
    }

    /** auto-update: download now in the background; MainActivity installs it when the app goes off the screen */
    static void later(Activity a, String url) {
        if (busy) return;
        if (readyFile != null && url.equals(readyUrl) && readyFile.exists()) return;
        readyFile = null; readyUrl = null;
        busy = true;
        new Thread(() -> {
            try { File f = fetchRetry(a, url, null); readyUrl = url; readyFile = f; } catch (Exception e) { readyFile = null; readyUrl = null; } finally { busy = false; }
        }).start();
    }

    /** one retry: a mobile connection often drops once during a 10 MB download */
    private static File fetchRetry(Context a, String url, Progress p) throws Exception {
        try { return fetch(a, url, p); } catch (Exception e) { Thread.sleep(3000); return fetch(a, url, p); }
    }

    private static synchronized File fetch(Context a, String url, Progress p) throws Exception {
        if (!url.startsWith("https://github.com/amal-mani/amal-ssc-mts/releases/")) throw new Exception("bad link");
        File f = new File(a.getCacheDir(), "update.apk");
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setInstanceFollowRedirects(true);
        c.setConnectTimeout(20000);
        c.setReadTimeout(30000);
        int code = c.getResponseCode();
        for (int hop = 0; code >= 300 && code < 400 && hop < 4; hop++) {
            String loc = c.getHeaderField("Location");
            c.disconnect();
            c = (HttpURLConnection) new URL(loc).openConnection();
            c.setConnectTimeout(20000);
            c.setReadTimeout(30000);
            code = c.getResponseCode();
        }
        if (code != 200) throw new Exception("download error " + code);
        long total = c.getContentLength(), got = 0;
        int last = -1;
        File tmp = new File(a.getCacheDir(), "update.apk.part");
        try (InputStream in = c.getInputStream(); OutputStream out = new FileOutputStream(tmp)) {
            byte[] b = new byte[65536];
            int n;
            while ((n = in.read(b)) > 0) {
                out.write(b, 0, n);
                got += n;
                int pct = total > 0 ? (int) (got * 100 / total) : 0;
                if (p != null && pct != last) { last = pct; p.on(pct, ""); }
            }
        }
        if (total > 0 && tmp.length() != total) throw new Exception("download cut");
        if (f.exists()) f.delete();
        if (!tmp.renameTo(f)) throw new Exception("could not save the download");
        return f;
    }

    /** hand the apk to Android; with no tap when Android allows it (see silentOk) */
    static void install(Context a, File f) throws Exception {
        PackageInstaller pi = a.getPackageManager().getPackageInstaller();
        PackageInstaller.SessionParams sp = new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL);
        if (Build.VERSION.SDK_INT >= 31) sp.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED);
        int id = pi.createSession(sp);
        try (PackageInstaller.Session s = pi.openSession(id)) {
            try (OutputStream out = s.openWrite("mts", 0, f.length()); InputStream in = new FileInputStream(f)) {
                byte[] b = new byte[65536];
                int n;
                while ((n = in.read(b)) > 0) out.write(b, 0, n);
                s.fsync(out);
            }
            int flags = PendingIntent.FLAG_UPDATE_CURRENT | (Build.VERSION.SDK_INT >= 31 ? PendingIntent.FLAG_MUTABLE : 0);
            PendingIntent done = PendingIntent.getBroadcast(a, id, new Intent(a, Updater.class).setAction("com.amalmani.mtsstudy.INSTALLED"), flags);
            s.commit(done.getIntentSender());
        }
    }

    static void run(Activity a, String url, Progress p) {
        new Thread(() -> {
            try {
                /* the background download may still be running: wait for it instead of downloading twice into the same file */
                for (int w = 0; busy && w < 600; w++) { if (w % 10 == 0) p.on(0, "waiting"); Thread.sleep(500); }
                if (readyFile != null && readyFile.exists() && url.equals(readyUrl)) { File r = readyFile; readyFile = null; readyUrl = null; p.on(100, "installing"); install(a, r); return; }
                readyFile = null; readyUrl = null;
                File f0 = fetchRetry(a, url, p);
                p.on(100, "installing");
                install(a, f0);
            } catch (Exception e) {
                p.on(-1, e.getMessage() == null ? "error" : e.getMessage());
            }
        }).start();
    }

    @Override
    public void onReceive(Context c, Intent i) {
        int st = i.getIntExtra(PackageInstaller.EXTRA_STATUS, -999);
        if (st == PackageInstaller.STATUS_PENDING_USER_ACTION) {
            Intent confirm = i.getParcelableExtra(Intent.EXTRA_INTENT);
            if (confirm != null) { confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK); c.startActivity(confirm); }
        } else if (st != PackageInstaller.STATUS_SUCCESS) {
            String m = i.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE);
            Toast.makeText(c, "Update not installed" + (m == null ? "" : ": " + m), Toast.LENGTH_LONG).show();
        }
    }
}
