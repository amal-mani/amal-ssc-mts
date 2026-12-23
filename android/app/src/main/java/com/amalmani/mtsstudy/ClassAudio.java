package com.amalmani.mtsstudy;

import android.content.Context;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStream;
import java.util.HashSet;

/**
 * Natural-voice audio of the audio classes (Amal, 23 Dec 2026). GitHub reads every class story with the free
 * Microsoft Malayalam voice and keeps the mp3 files in the 'class-audio' release (classes.json lists them).
 * The app page tells us which classes come next (wantClasses); only those are downloaded, so the phone keeps
 * little, and a class plays with the natural voice, even with no internet, once its files are here.
 */
class ClassAudio {
    static final String BASE = "https://github.com/amal-mani/amal-ssc-mts/releases/download/class-audio/";
    private static volatile boolean busy = false;
    private static volatile String pending = null;
    static volatile String status = "";

    static File dir(Context c) { File d = new File(c.getFilesDir(), "classaudio"); d.mkdirs(); return d; }

    private static JSONObject list(Context c) {
        try {
            File f = new File(dir(c), "classes.json");
            if (!f.exists()) return null;
            return new JSONObject(AudioPack.read(new java.io.FileInputStream(f)));
        } catch (Exception e) { return null; }
    }

    /** the class's parts with file paths, as JSON, when every file of it is on the phone; else "" */
    static String parts(Context c, String id) {
        try {
            JSONObject L = list(c);
            if (L == null || id == null) return "";
            JSONObject cl = L.getJSONObject("classes").optJSONObject(id);
            if (cl == null) return "";
            JSONArray ps = cl.getJSONArray("parts"), out = new JSONArray();
            for (int k = 0; k < ps.length(); k++) {
                JSONObject x = ps.getJSONObject(k);
                File m = new File(dir(c), x.getString("file"));
                if (!m.exists() || m.length() == 0) return "";
                out.put(new JSONObject().put("path", m.getAbsolutePath()).put("pause", x.optInt("pause", 600)));
            }
            return out.length() > 0 ? out.toString() : "";
        } catch (Exception e) { return ""; }
    }

    /** download the files of these classes (comma list of class ids), newest list first; remove files of other classes */
    static void want(Context ctx, String ids) {
        if (ids == null) return;
        if (busy) { pending = ids; return; }
        busy = true;
        final Context c = ctx.getApplicationContext();
        new Thread(() -> {
            String cur = ids;
            try {
                while (cur != null) {
                    pending = null;
                    run(c, cur);
                    cur = pending;
                }
            } finally { busy = false; }
        }).start();
    }

    private static void run(Context c, String ids) {
        try {
            byte[] js = AudioPack.get(BASE + "classes.json");
            File lf = new File(dir(c), "classes.json.part");
            try (OutputStream o = new FileOutputStream(lf)) { o.write(js); }
            lf.renameTo(new File(dir(c), "classes.json"));
        } catch (Exception e) { /* no internet: use the list we have */ }
        JSONObject L = list(c);
        if (L == null) { status = ""; return; }
        HashSet<String> keep = new HashSet<>();
        keep.add("classes.json");
        int total = 0, have = 0, ready = 0, asked = 0;
        try {
            JSONObject cls = L.getJSONObject("classes");
            for (String id : ids.split(",")) {
                JSONObject cl = cls.optJSONObject(id.trim());
                if (cl == null) continue;
                asked++;
                JSONArray ps = cl.getJSONArray("parts");
                boolean all = true;
                for (int k = 0; k < ps.length(); k++) {
                    String name = ps.getJSONObject(k).getString("file");
                    if (!name.matches("[0-9a-f]{16}\\.mp3")) { all = false; continue; }
                    keep.add(name);
                    total++;
                    File m = new File(dir(c), name);
                    for (int t = 0; t < 2 && !(m.exists() && m.length() > 0); t++) {
                        try {
                            File tmp = new File(dir(c), name + ".part");
                            try (OutputStream o = new FileOutputStream(tmp)) { o.write(AudioPack.get(BASE + name)); }
                            if (tmp.length() > 0) tmp.renameTo(m); else tmp.delete();
                        } catch (Exception e) { try { Thread.sleep(1500); } catch (InterruptedException x) { } }
                    }
                    if (m.exists() && m.length() > 0) have++; else all = false;
                    status = ready + "/" + asked;
                }
                if (all) ready++;
                status = ready + "/" + asked;
            }
        } catch (Exception e) { }
        status = ready + "/" + asked;
        // remove files of classes no longer wanted, but never while a class is playing
        if (!ListenService.isPlaying() && have == total) {
            File[] all = dir(c).listFiles();
            if (all != null) for (File f : all) if (!keep.contains(f.getName()) && f.getName().endsWith(".mp3")) f.delete();
        }
    }
}
