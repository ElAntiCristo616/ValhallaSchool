package com.valhallaschool.app;

import android.content.Context;
import android.graphics.Color;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/** Lecciones del documento de Remy (content.json): 14 módulos, 100 lecciones
 *  y 14 evaluaciones integradoras. Solo alimenta el mapa de Aprender; el
 *  resto de la app (feed, retos, práctica, juegos, perfil) no se toca. */
final class DocData {
    static final class Q {
        String prompt, explain;
        String[] opts;
        int answer;
    }
    static final class Lesson {
        int n;
        String title, intro;
        final List<String[]> cards = new ArrayList<>();
        final List<Q> questions = new ArrayList<>();
        boolean eval;
        int exercises() { return cards.size() + questions.size(); }
        int maxXp() { return cards.size() * 2 + questions.size() * 10; }
    }
    static final class Module {
        int n;
        String title;
        final List<Lesson> lessons = new ArrayList<>();
        Lesson eval;
        int units() { return lessons.size() + (eval != null ? 1 : 0); }
        Lesson unit(int i) { return i < lessons.size() ? lessons.get(i) : eval; }
    }

    static final List<Module> MODULES = new ArrayList<>();
    private static boolean loaded;

    private static final int[] COLORS = {
            0xffE8A33D, 0xff58CC02, 0xff1CB0F6, 0xffCE82FF, 0xffFF86D0,
            0xffFFC800, 0xff2BDEA8, 0xffFF6B6B, 0xff7C6FF0, 0xff00C2A8,
            0xffF2994A, 0xff56CCF2, 0xffBB6BD9, 0xffEB5757
    };

    private DocData() {}

    static synchronized void load(Context c) {
        if (loaded) return;
        try (InputStream in = c.getAssets().open("content.json")) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[1 << 16];
            int r;
            while ((r = in.read(buf)) > 0) out.write(buf, 0, r);
            JSONObject root = new JSONObject(new String(out.toByteArray(), StandardCharsets.UTF_8));
            JSONArray mods = root.getJSONArray("modules");
            for (int i = 0; i < mods.length(); i++) {
                JSONObject mo = mods.getJSONObject(i);
                Module m = new Module();
                m.n = mo.optInt("n", i + 1);
                m.title = mo.optString("title", "");
                JSONArray ls = mo.optJSONArray("lessons");
                if (ls != null) for (int j = 0; j < ls.length(); j++) m.lessons.add(lesson(ls.getJSONObject(j), false));
                JSONObject ev = mo.optJSONObject("eval");
                if (ev != null) m.eval = lesson(ev, true);
                MODULES.add(m);
            }
        } catch (Exception e) {
            throw new IllegalStateException("Missing content.json", e);
        }
        loaded = true;
    }

    private static Lesson lesson(JSONObject o, boolean eval) {
        Lesson l = new Lesson();
        l.eval = eval;
        l.n = o.optInt("n", 0);
        l.title = o.optString("title", "");
        l.intro = o.optString("intro", "");
        JSONArray fc = o.optJSONArray("flashcards");
        if (fc != null) for (int i = 0; i < fc.length(); i++) {
            JSONArray pair = fc.optJSONArray(i);
            if (pair != null && pair.length() >= 2) l.cards.add(new String[]{pair.optString(0), pair.optString(1)});
        }
        JSONArray qs = o.optJSONArray("questions");
        if (qs != null) for (int i = 0; i < qs.length(); i++) {
            JSONObject qo = qs.optJSONObject(i);
            if (qo == null) continue;
            Q q = new Q();
            q.prompt = qo.optString("q", "");
            q.explain = qo.optString("f", "");
            JSONArray opts = qo.optJSONArray("o");
            q.opts = new String[opts != null ? opts.length() : 0];
            for (int k = 0; k < q.opts.length; k++) q.opts[k] = opts.optString(k);
            q.answer = qo.optInt("c", 0);
            if (q.opts.length >= 2) l.questions.add(q);
        }
        return l;
    }

    static int color(int moduleIdx) { return COLORS[Math.abs(moduleIdx) % COLORS.length]; }
    static String key(int moduleIdx, int unitIdx) { return "doc." + moduleIdx + "." + unitIdx; }
    static boolean done(int moduleIdx, int unitIdx) { return Store.I.lessons.containsKey(key(moduleIdx, unitIdx)); }

    static int totalUnits() {
        int t = 0;
        for (Module m : MODULES) t += m.units();
        return t;
    }

    static int doneUnits() {
        int t = 0;
        for (int i = 0; i < MODULES.size(); i++)
            for (int j = 0; j < MODULES.get(i).units(); j++) if (done(i, j)) t++;
        return t;
    }

    /** XP del documento = suma del mejor intento por unidad (tope 24,996). */
    static int docXp() {
        int t = 0;
        for (int v : Store.I.docBest.values()) t += v;
        return t;
    }

    static int docExercisesDone() {
        int t = 0;
        for (int i = 0; i < MODULES.size(); i++)
            for (int j = 0; j < MODULES.get(i).units(); j++)
                if (done(i, j)) t += MODULES.get(i).unit(j).exercises();
        return t;
    }
}
