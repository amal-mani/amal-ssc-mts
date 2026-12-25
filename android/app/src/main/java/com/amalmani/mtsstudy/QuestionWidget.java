package com.amalmani.mtsstudy;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.view.View;
import android.widget.RemoteViews;
import org.json.JSONArray;
import org.json.JSONObject;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/** "Just 1 question" home-screen widget (Amal, 25 Dec 2026).
 *  It shows one question from the same pack the app sends for the pop-up quiz; the answer counts like any practice answer
 *  (QuickQuiz.addResult, which the app reads back with quickTake). */
public class QuestionWidget extends AppWidgetProvider {
    static final String A_ANS = "com.amalmani.mtsstudy.W_ANS", A_NEXT = "com.amalmani.mtsstudy.W_NEXT";
    static final int[] OPT = {R.id.wo0, R.id.wo1, R.id.wo2, R.id.wo3};

    static SharedPreferences p(Context c) { return c.getSharedPreferences("mtswid", Context.MODE_PRIVATE); }
    static String today() { return new SimpleDateFormat("yyyy-MM-dd", Locale.US).format(new Date()); }

    static JSONObject pick(Context c) {
        JSONArray a = QuickQuiz.qs(c);
        if (a.length() == 0) { p(c).edit().remove("q").apply(); return null; }
        int i = Math.abs(p(c).getInt("idx", (int) (Math.random() * a.length()))) % a.length();
        JSONObject q = a.optJSONObject(i);
        p(c).edit().putInt("idx", i + 1).putString("q", q == null ? "" : q.toString()).putInt("ans", -1).apply();
        return q;
    }

    static JSONObject cur(Context c) {
        try {
            String s = p(c).getString("q", "");
            if (s.isEmpty()) return pick(c);
            return new JSONObject(s);
        } catch (Exception e) { return pick(c); }
    }

    static String subj(String s) {
        switch (s == null ? "" : s) {
            case "Quant": return "Maths";
            case "Reasoning": return "Reasoning";
            case "English": return "English";
            case "CA": return "Current affairs";
            default: return "GK";
        }
    }

    static String firstSentence(String e) {
        if (e == null) return "";
        e = e.trim();
        int k = e.indexOf(". ");
        String f = k > 0 ? e.substring(0, k + 1) : e;
        return f.length() > 170 ? f.substring(0, 167) + "…" : f;
    }

    static PendingIntent pi(Context c, String action, int k) {
        Intent it = new Intent(c, QuestionWidget.class).setAction(action).putExtra("k", k);
        return PendingIntent.getBroadcast(c, (action.hashCode() & 0xffff) * 10 + k, it, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    static void render(Context c, AppWidgetManager m, int[] ids) {
        if (ids == null || ids.length == 0) return;
        RemoteViews v = new RemoteViews(c.getPackageName(), R.layout.widget_q);
        Intent open = new Intent(c, MainActivity.class).setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        v.setOnClickPendingIntent(R.id.wtop, PendingIntent.getActivity(c, 7301, open, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE));
        JSONObject q = cur(c);
        SharedPreferences pr = p(c);
        boolean isToday = today().equals(pr.getString("day", ""));
        int n = isToday ? pr.getInt("n", 0) : 0, ok = isToday ? pr.getInt("c", 0) : 0;
        if (q == null) {
            v.setTextViewText(R.id.wsub, "MTS Study");
            v.setTextViewText(R.id.wq, "Open the MTS Study app once. Then a question appears here.");
            for (int id : OPT) v.setViewVisibility(id, View.GONE);
            v.setViewVisibility(R.id.wres, View.GONE);
            v.setViewVisibility(R.id.wnext, View.GONE);
            v.setOnClickPendingIntent(R.id.wq, PendingIntent.getActivity(c, 7302, open, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE));
            m.updateAppWidget(ids, v);
            return;
        }
        int ans = pr.getInt("ans", -1), a = q.optInt("a", -1);
        JSONArray o = q.optJSONArray("o");
        v.setTextViewText(R.id.wsub, "Just 1 question · " + subj(q.optString("s")) + (n > 0 ? "  ·  today " + ok + "/" + n + " right" : ""));
        v.setTextViewText(R.id.wq, q.optString("q"));
        for (int k = 0; k < 4; k++) {
            if (o == null || k >= o.length()) { v.setViewVisibility(OPT[k], View.GONE); continue; }
            v.setViewVisibility(OPT[k], View.VISIBLE);
            v.setTextViewText(OPT[k], "ABCD".charAt(k) + "   " + o.optString(k));
            int bg = R.drawable.w_opt;
            if (ans >= 0) { if (k == a) bg = R.drawable.w_right; else if (k == ans) bg = R.drawable.w_wrong; }
            v.setInt(OPT[k], "setBackgroundResource", bg);
            v.setOnClickPendingIntent(OPT[k], ans >= 0 ? pi(c, A_NEXT, 0) : pi(c, A_ANS, k));
        }
        if (ans >= 0) {
            String head = ans == a ? "✓ Right!  " : "✗ Answer: " + (a >= 0 && a < 4 ? "ABCD".charAt(a) : '?') + ".  ";
            v.setTextViewText(R.id.wres, head + firstSentence(q.optString("e")));
            v.setViewVisibility(R.id.wres, View.VISIBLE);
            v.setViewVisibility(R.id.wnext, View.VISIBLE);
            v.setOnClickPendingIntent(R.id.wnext, pi(c, A_NEXT, 0));
        } else {
            v.setViewVisibility(R.id.wres, View.GONE);
            v.setViewVisibility(R.id.wnext, View.GONE);
        }
        m.updateAppWidget(ids, v);
    }

    static void updateAll(Context c) {
        try {
            AppWidgetManager m = AppWidgetManager.getInstance(c);
            render(c, m, m.getAppWidgetIds(new ComponentName(c, QuestionWidget.class)));
        } catch (Exception e) { }
    }

    @Override
    public void onUpdate(Context c, AppWidgetManager m, int[] ids) { render(c, m, ids); }

    @Override
    public void onReceive(Context c, Intent it) {
        super.onReceive(c, it);
        String act = it.getAction();
        if (A_ANS.equals(act)) {
            JSONObject q = cur(c);
            SharedPreferences pr = p(c);
            if (q != null && pr.getInt("ans", -1) < 0) {
                int k = it.getIntExtra("k", -1);
                if (k < 0 || k > 3) return;
                String d = today();
                boolean same = d.equals(pr.getString("day", ""));
                int n = (same ? pr.getInt("n", 0) : 0) + 1, ok = (same ? pr.getInt("c", 0) : 0) + (k == q.optInt("a", -1) ? 1 : 0);
                pr.edit().putInt("ans", k).putString("day", d).putInt("n", n).putInt("c", ok).apply();
                QuickQuiz.addResult(c, q, k);
            }
            updateAll(c);
        } else if (A_NEXT.equals(act)) {
            pick(c);
            updateAll(c);
        }
    }
}
