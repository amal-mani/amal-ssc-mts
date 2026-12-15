package com.amalmani.mtsstudy;

import android.content.Context;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.HashSet;

/**
 * Bus mode audio: downloads the daily pack of natural-voice mp3 files (made on GitHub every morning)
 * into the phone, so it plays with no internet in the bus or train.
 */
class AudioPack {
    static final String BASE = "https://github.com/amal-mani/amal-ssc-mts/releases/download/audio-latest/";
    private static volatile boolean busy = false;

    static File dir(Context c) { File d = new File(c.getFilesDir(), "audio"); d.mkdirs(); return d; }

    /**
     * The pack (with full file paths) holding only the items whose mp3 files are all on the phone,
     * or "" if none are. So a half-downloaded pack still plays what it has, instead of nothing.
     */
    static String ready(Context c) {
        try {
            File f = new File(dir(c), "pack.json");
            if (!f.exists()) return "";
            JSONObject p = new JSONObject(read(new FileInputStream(f)));
            JSONArray items = p.getJSONArray("items"), ok = new JSONArray();
            for (int i = 0; i < items.length(); i++) {
                JSONObject it = items.getJSONObject(i);
                JSONArray parts = it.getJSONArray("parts");
                boolean all = parts.length() > 0;
                for (int k = 0; k < parts.length() && all; k++) {
                    JSONObject x = parts.getJSONObject(k);
                    File m = new File(dir(c), x.getString("file"));
                    if (!m.exists() || m.length() == 0) all = false;
                    else x.put("path", m.getAbsolutePath());
                }
                if (all) ok.put(it);
            }
            if (ok.length() == 0) return "";
            p.put("items", ok);
            return p.toString();
        } catch (Exception e) { return ""; }
    }

    /** "have/total" mp3 files of the newest pack, for the Listen mode screen; "" if not known yet. */
    static volatile String status = "";

    /**
     * Download today's pack in the background (only the files we do not have yet).
     * One failed file no longer stops the rest: each file gets two tries, and the pack is saved
     * even when a few files are missing, so the downloaded parts play. Old files are removed
     * only when the new pack is complete.
     */
    static void sync(Context ctx) {
        if (busy) return;
        busy = true;
        final Context c = ctx.getApplicationContext();
        new Thread(() -> {
            try {
                String json = new String(get(BASE + "pack.json"), "UTF-8");
                JSONObject p = new JSONObject(json);
                JSONArray items = p.getJSONArray("items");
                HashSet<String> keep = new HashSet<>();
                keep.add("pack.json");
                int total = 0, have = 0;
                for (int i = 0; i < items.length(); i++) {
                    JSONArray parts = items.getJSONObject(i).getJSONArray("parts");
                    for (int k = 0; k < parts.length(); k++) {
                        String name = parts.getJSONObject(k).getString("file");
                        if (!name.matches("[0-9a-f]{16}\\.mp3")) continue;
                        keep.add(name);
                        total++;
                        File m = new File(dir(c), name);
                        if (m.exists() && m.length() > 0) { have++; status = have + "/" + total; continue; }
                        for (int t = 0; t < 2 && !(m.exists() && m.length() > 0); t++) {
                            try {
                                File tmp = new File(dir(c), name + ".part");
                                try (OutputStream o = new FileOutputStream(tmp)) { o.write(get(BASE + name)); }
                                if (tmp.length() > 0) tmp.renameTo(m); else tmp.delete();
                            } catch (Exception e) {
                                try { Thread.sleep(1500); } catch (InterruptedException x) { }
                            }
                        }
                        if (m.exists() && m.length() > 0) have++;
                        status = have + "/" + total;
                    }
                }
                status = have + "/" + total;
                boolean complete = have == total && total > 0;
                // a partial new pack replaces the old one only when the old one has nothing to play
                if (complete || ready(c).isEmpty()) {
                    File pf = new File(dir(c), "pack.json.part");
                    try (OutputStream o = new FileOutputStream(pf)) { o.write(json.getBytes("UTF-8")); }
                    pf.renameTo(new File(dir(c), "pack.json"));
                }
                if (complete && !ListenService.isPlaying()) {  // never delete the files of a class that is playing now
                    File[] all = dir(c).listFiles();
                    if (all != null) for (File f : all) if (!keep.contains(f.getName())) f.delete();
                }
            } catch (Exception e) {
            } finally { busy = false; }
        }).start();
    }

    private static byte[] get(String url) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(20000);
        c.setReadTimeout(30000);
        int code = c.getResponseCode();
        for (int hop = 0; code >= 300 && code < 400 && hop < 4; hop++) { // GitHub sends release files from another server
            String loc = c.getHeaderField("Location");
            c.disconnect();
            c = (HttpURLConnection) new URL(loc).openConnection();
            c.setConnectTimeout(20000);
            c.setReadTimeout(30000);
            code = c.getResponseCode();
        }
        if (code != 200) throw new Exception("download error " + code);
        return readBytes(c.getInputStream());
    }

    private static byte[] readBytes(InputStream in) throws Exception {
        try (InputStream i = in; ByteArrayOutputStream b = new ByteArrayOutputStream()) {
            byte[] buf = new byte[16384];
            int n;
            while ((n = i.read(buf)) > 0) b.write(buf, 0, n);
            return b.toByteArray();
        }
    }

    private static String read(InputStream in) throws Exception { return new String(readBytes(in), "UTF-8"); }
}
