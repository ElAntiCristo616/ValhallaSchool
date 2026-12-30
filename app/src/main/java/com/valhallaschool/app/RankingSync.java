package com.valhallaschool.app;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** Ranking de lecciones en Cloudflare D1 (valhallatypology.com), sin cuentas:
 *  nombre elegido + device_id guardado en el teléfono. Convive con el
 *  ranking anterior; no lo reemplaza. */
final class RankingSync {
    private static final String API = "https://valhallatypology.com/api";

    static final class Entry {
        String name;
        int xp, lessons;
        boolean me;
    }
    interface Cb { void done(List<Entry> list, String error); }

    private RankingSync() {}

    static String deviceId() {
        Store S = Store.I;
        if (S.docDevice == null || S.docDevice.isEmpty()) {
            S.docDevice = UUID.randomUUID().toString();
            S.save();
        }
        return S.docDevice;
    }

    /** Sube el puntaje de lecciones del documento. Silencioso si falla. */
    static void submit(Context c) {
        DocData.load(c);
        final Store S = Store.I;
        final int xp = DocData.docXp();
        if (xp <= 0) return;
        final int lessons = DocData.doneUnits();
        final int exercises = DocData.docExercisesDone();
        final String name = S.displayName();
        final String device = deviceId();
        final JSONArray arr = new JSONArray();
        try {
            for (int i = 0; i < DocData.MODULES.size(); i++) {
                DocData.Module m = DocData.MODULES.get(i);
                for (int j = 0; j < m.units(); j++) {
                    String key = DocData.key(i, j);
                    if (!S.docBest.containsKey(key)) continue;
                    arr.put(new JSONObject()
                            .put("lesson_id", "m" + m.n + "-u" + (j + 1))
                            .put("best_xp", S.docBest.get(key))
                            .put("completed", DocData.done(i, j) ? 1 : 0));
                }
            }
        } catch (Exception ignored) { return; }
        new Thread(() -> {
            try {
                JSONObject body = new JSONObject()
                        .put("device_id", device)
                        .put("display_name", name)
                        .put("xp_total", xp)
                        .put("lessons_completed", lessons)
                        .put("exercises_completed", exercises)
                        .put("lessons", arr);
                http("POST", API + "/sociolingo-score", body.toString());
            } catch (Exception ignored) { /* el ranking es espejo, no bloquea */ }
        }).start();
    }

    static void fetch(Context c, Cb cb) {
        DocData.load(c);
        final String device = deviceId();
        Handler main = new Handler(Looper.getMainLooper());
        new Thread(() -> {
            List<Entry> out = new ArrayList<>();
            String error = null;
            try {
                String json = http("GET", API + "/sociolingo-ranking?limit=50&device_id=" + device, null);
                JSONObject root = new JSONObject(json);
                JSONArray ranking = root.optJSONArray("ranking");
                if (ranking != null) for (int i = 0; i < ranking.length(); i++) {
                    JSONObject o = ranking.getJSONObject(i);
                    Entry e = new Entry();
                    e.name = o.optString("display_name", "Jugador");
                    e.xp = o.optInt("xp_total");
                    e.lessons = o.optInt("lessons_completed");
                    out.add(e);
                }
                JSONObject me = root.optJSONObject("me");
                if (me != null) {
                    int myXp = me.optInt("xp_total");
                    for (Entry e : out) if (e.xp == myXp && e.name.equals(me.optString("display_name"))) e.me = true;
                }
            } catch (Exception e) {
                error = "Sin conexión con el ranking.";
            }
            final String err = error;
            main.post(() -> cb.done(out, err));
        }).start();
    }

    private static String http(String method, String url, String body) throws Exception {
        HttpURLConnection conn = (HttpURLConnection) new URL(url).openConnection();
        conn.setRequestMethod(method);
        conn.setConnectTimeout(10000);
        conn.setReadTimeout(10000);
        conn.setRequestProperty("Accept", "application/json");
        if (body != null) {
            conn.setDoOutput(true);
            conn.setRequestProperty("Content-Type", "application/json; charset=utf-8");
            try (OutputStream os = conn.getOutputStream()) {
                os.write(body.getBytes(StandardCharsets.UTF_8));
            }
        }
        int code = conn.getResponseCode();
        BufferedReader r = new BufferedReader(new InputStreamReader(
                code >= 200 && code < 300 ? conn.getInputStream() : conn.getErrorStream(), StandardCharsets.UTF_8));
        StringBuilder sb = new StringBuilder();
        String line;
        while ((line = r.readLine()) != null) sb.append(line);
        r.close();
        if (code < 200 || code >= 300) throw new Exception("HTTP " + code);
        return sb.toString();
    }
}
