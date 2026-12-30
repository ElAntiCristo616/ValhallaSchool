package com.valhallaschool.app;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.TimeZone;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * All user progress: read history, saves, spaced-repetition boxes, XP per day, streaks, lessons, achievements.
 * Persisted as JSON in filesDir (same shape as the web version's backup file). Days are local epoch-day numbers.
 */
final class Store {
    interface Events {
        void toast(String msg, boolean xp);
        void celebrate(String ico, String title, String text);
        void changed();
    }

    static final int XP_READ = 5, XP_Q = 10, XP_LESSON = 20, XP_PERFECT = 10;
    static final int[] SRS_DAYS = {1, 3, 7, 16, 35, 80};
    static final int[] GOALS = {20, 50, 100, 200};
    static final String[] GOAL_NAMES = {"Tranquilo", "Regular", "En serio", "Intenso"};
    /** Nivel global de dificultad de los juegos (v1.3.6): 0 Normal, 1 Difícil, 2 Experto, 3 Imposible. */
    static final String[] DIFF_NAMES = {"Normal", "Difícil", "Experto", "Imposible"};
    int difficulty;

    static Store I;

    final HashMap<Integer, Long> read = new HashMap<>(), saved = new HashMap<>();
    final HashMap<Integer, int[]> srs = new HashMap<>();
    final HashMap<Integer, Integer> xp = new HashMap<>();
    final HashSet<Integer> met = new HashSet<>(), frozen = new HashSet<>();
    final HashMap<String, Long> lessons = new HashMap<>(), ach = new HashMap<>();
    /** Lecciones del documento (v1.4.1): mejor XP por unidad y device_id del ranking Cloudflare. */
    final HashMap<String, Integer> docBest = new HashMap<>();
    String docDevice = "";
    int qa, qc, perfect, goal = 50, best, cat = -1;
    int gems = 0;
    long seed;
    boolean dark = true, sound = true;
    /** Recordatorio diario de racha (v1.2.6): aviso a las 20:00 si la meta no está cumplida. */
    boolean remind = true, remindAsked = false;
    /** Id del tema activo (ver Ui.THEME_IDS). Navidad por defecto. */
    String theme = "navidad";

    /* ---- práctica (modo Científico): contadores para los logros ---- */
    long pBits = 0; // bit = elemento*8 + posición, de aciertos
    int pCorrect, pTotal, pStreak, pBest, pLevels;
    final int[] pQuad = new int[4]; // aciertos por cuadra: Alfa, Beta, Gamma, Delta
    /** Rotación de avatares (Avatars.java): índice del siguiente avatar (0..47). */
    int avIdx;

    /** Perfil personalizado (v1.2.2): nickname, avatar elegido (índice 0..47) y type. */
    String nickname = "";
    int myAvatar;
    String myType = "";

    /* ---- minijuegos (v1.3.0): XP solo la primera vez por ítem ---- */
    /** Ids de ítems de minijuego que YA dieron sus 10 XP (un ítem no repite XP). */
    final HashSet<String> gamesXp = new HashSet<>();
    /** Mejor puntuación por juego (id de juego → mejor puntaje 0..100). */
    final HashMap<String, Integer> gameBest = new HashMap<>();
    /** Progreso de hoy por juego/tarea (clave "dia:id" → veces hechas hoy).
        v1.3.1: alimenta las misiones de Retos con navegación directa. */
    final HashMap<String, Integer> gameDay = new HashMap<>();

    Events ev;
    private final File file;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private final Runnable saver = this::flush;

    static Store get(Context c) {
        if (I == null) I = new Store(c.getApplicationContext());
        return I;
    }

    private Store(Context c) {
        file = new File(c.getFilesDir(), "state.json");
        seed = new Random().nextLong();
        try {
            if (file.exists()) fromJson(new JSONObject(new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8)));
        } catch (Exception ignored) {
            // corrupt file: start fresh rather than crash
        }
    }

    /* ---------------- persistence ---------------- */
    void save() { main.removeCallbacks(saver); main.postDelayed(saver, 400); }

    void flush() {
        main.removeCallbacks(saver);
        final String json;
        try { json = toJson().toString(); } catch (JSONException e) { return; }
        io.execute(() -> {
            File tmp = new File(file.getPath() + ".tmp");
            try (FileOutputStream out = new FileOutputStream(tmp)) {
                out.write(json.getBytes(StandardCharsets.UTF_8));
                out.getFD().sync();
            } catch (Exception e) { return; }
            //noinspection ResultOfMethodCallIgnored
            tmp.renameTo(file);
        });
    }

    JSONObject toJson() throws JSONException {
        JSONObject o = new JSONObject();
        o.put("read", longs(read)).put("saved", longs(saved));
        JSONObject s = new JSONObject();
        for (Map.Entry<Integer, int[]> e : srs.entrySet()) s.put(String.valueOf(e.getKey()), new JSONArray().put(e.getValue()[0]).put(e.getValue()[1]));
        JSONObject x = new JSONObject();
        for (Map.Entry<Integer, Integer> e : xp.entrySet()) x.put(String.valueOf(e.getKey()), e.getValue());
        JSONObject m = new JSONObject();
        for (Integer d : met) m.put(String.valueOf(d), 1);
        JSONObject l = new JSONObject();
        for (Map.Entry<String, Long> e : lessons.entrySet()) l.put(e.getKey(), e.getValue());
        JSONObject a = new JSONObject();
        for (Map.Entry<String, Long> e : ach.entrySet()) a.put(e.getKey(), e.getValue());
        JSONArray fr = new JSONArray();
        for (Integer d : frozen) fr.put(d);
        JSONArray pq = new JSONArray();
        for (int v : pQuad) pq.put(v);
        JSONArray gx = new JSONArray();
        for (String id : gamesXp) gx.put(id);
        JSONObject gb = new JSONObject();
        for (Map.Entry<String, Integer> e : gameBest.entrySet()) gb.put(e.getKey(), e.getValue());
        JSONObject gd = new JSONObject();
        for (Map.Entry<String, Integer> e : gameDay.entrySet()) gd.put(e.getKey(), e.getValue());
        return o.put("srs", s).put("xp", x).put("met", m).put("lessons", l).put("ach", a)
                .put("qa", qa).put("qc", qc).put("perfect", perfect).put("goal", goal).put("best", best)
                .put("cat", cat).put("seed", seed).put("theme", theme).put("sound", sound ? 1 : 0)
                .put("remind", remind ? 1 : 0).put("remindAsked", remindAsked ? 1 : 0)
                .put("gems", gems).put("frozen", fr)
                .put("pBits", pBits).put("pCorrect", pCorrect).put("pTotal", pTotal)
                .put("pStreak", pStreak).put("pBest", pBest).put("pLevels", pLevels).put("pQuad", pq)
                .put("avIdx", avIdx)
                .put("nickname", nickname).put("myAvatar", myAvatar).put("myType", myType)
                .put("gamesXp", gx).put("gameBest", gb).put("gameDay", gd)
                .put("difficulty", difficulty)
                .put("docBest", gd2()).put("docDevice", docDevice);
    }

    private JSONObject gd2() throws JSONException {
        JSONObject o = new JSONObject();
        for (Map.Entry<String, Integer> e : docBest.entrySet()) o.put(e.getKey(), e.getValue());
        return o;
    }

    private static JSONObject longs(HashMap<Integer, Long> map) throws JSONException {
        JSONObject o = new JSONObject();
        for (Map.Entry<Integer, Long> e : map.entrySet()) o.put(String.valueOf(e.getKey()), e.getValue());
        return o;
    }

    void fromJson(JSONObject o) {
        clear();
        readLongs(o.optJSONObject("read"), read);
        readLongs(o.optJSONObject("saved"), saved);
        JSONObject s = o.optJSONObject("srs");
        if (s != null) for (Iterator<String> it = s.keys(); it.hasNext(); ) {
            String k = it.next(); JSONArray v = s.optJSONArray(k);
            if (v != null && v.length() == 2) srs.put(Integer.parseInt(k), new int[]{v.optInt(0), v.optInt(1)});
        }
        JSONObject x = o.optJSONObject("xp");
        if (x != null) for (Iterator<String> it = x.keys(); it.hasNext(); ) { String k = it.next(); xp.put(Integer.parseInt(k), x.optInt(k)); }
        JSONObject m = o.optJSONObject("met");
        if (m != null) for (Iterator<String> it = m.keys(); it.hasNext(); ) met.add(Integer.parseInt(it.next()));
        readStrLongs(o.optJSONObject("lessons"), lessons);
        readStrLongs(o.optJSONObject("ach"), ach);
        JSONObject db = o.optJSONObject("docBest");
        if (db != null) for (Iterator<String> it = db.keys(); it.hasNext(); ) { String k = it.next(); docBest.put(k, db.optInt(k)); }
        docDevice = o.optString("docDevice", "");
        qa = o.optInt("qa"); qc = o.optInt("qc"); perfect = o.optInt("perfect");
        goal = o.optInt("goal", 50); best = o.optInt("best"); cat = o.optInt("cat", -1);
        gems = o.optInt("gems");
        JSONArray fr = o.optJSONArray("frozen");
        if (fr != null) for (int i = 0; i < fr.length(); i++) frozen.add(fr.optInt(i));
        seed = o.optLong("seed", seed);
        String th = o.optString("theme", "navidad");
        if (Ui.isTheme(th)) theme = th;
        else if ("light".equals(th)) theme = "claro";
        else theme = "navidad"; // "dark" viejo y cualquier valor desconocido
        dark = !"claro".equals(theme);
        sound = o.optInt("sound", 1) != 0;
        remind = o.optInt("remind", 1) != 0;
        remindAsked = o.optInt("remindAsked", 0) != 0;
        pBits = o.optLong("pBits");
        pCorrect = o.optInt("pCorrect"); pTotal = o.optInt("pTotal");
        pStreak = o.optInt("pStreak"); pBest = o.optInt("pBest"); pLevels = o.optInt("pLevels");
        avIdx = o.optInt("avIdx");
        nickname = o.optString("nickname", "");
        myAvatar = o.optInt("myAvatar", 0);
        if (myAvatar < 0 || myAvatar >= Avatars.FILES.length) myAvatar = 0;
        myType = o.optString("myType", "");
        boolean okType = false;
        for (String t : Avatars.TYPES) if (t.equals(myType)) { okType = true; break; }
        if (!okType) myType = "";
        JSONArray pq = o.optJSONArray("pQuad");
        if (pq != null) for (int i = 0; i < Math.min(4, pq.length()); i++) pQuad[i] = pq.optInt(i);
        JSONArray gx = o.optJSONArray("gamesXp");
        if (gx != null) for (int i = 0; i < gx.length(); i++) gamesXp.add(gx.optString(i));
        JSONObject gb = o.optJSONObject("gameBest");
        if (gb != null) for (Iterator<String> it = gb.keys(); it.hasNext(); ) { String k = it.next(); gameBest.put(k, gb.optInt(k)); }
        JSONObject gd = o.optJSONObject("gameDay");
        if (gd != null) for (Iterator<String> it = gd.keys(); it.hasNext(); ) { String k = it.next(); gameDay.put(k, gd.optInt(k)); }
        difficulty = o.optInt("difficulty", 0);
        if (difficulty < 0 || difficulty > 3) difficulty = 0;
        if (cat >= Data.catName.length) cat = -1;
    }

    private static void readLongs(JSONObject o, HashMap<Integer, Long> into) {
        if (o == null) return;
        for (Iterator<String> it = o.keys(); it.hasNext(); ) {
            String k = it.next();
            int id = Integer.parseInt(k);
            if (id >= 0 && id < Data.N) into.put(id, o.optLong(k));
        }
    }

    private static void readStrLongs(JSONObject o, HashMap<String, Long> into) {
        if (o == null) return;
        for (Iterator<String> it = o.keys(); it.hasNext(); ) { String k = it.next(); into.put(k, o.optLong(k)); }
    }

    void clear() {
        read.clear(); saved.clear(); srs.clear(); xp.clear(); met.clear(); lessons.clear(); ach.clear(); docBest.clear(); docDevice = "";
        qa = qc = perfect = best = 0; goal = 50; cat = -1;
        gems = 0; frozen.clear();
        pBits = 0; pCorrect = pTotal = pStreak = pBest = pLevels = 0; avIdx = 0;
        nickname = ""; myAvatar = 0; myType = "";
        gamesXp.clear(); gameBest.clear(); gameDay.clear();
        difficulty = 0;
        for (int i = 0; i < pQuad.length; i++) pQuad[i] = 0;
    }

    /** ¿El usuario escribió un nickname propio (distinto del valor por defecto)? */
    boolean hasCustomNickname() {
        return nickname != null && !nickname.trim().isEmpty();
    }

    /** Nombre que se muestra por defecto («Sin nombre» si no escribió uno). */
    String displayName() {
        return hasCustomNickname() ? nickname.trim() : "Sin nombre";
    }

    /* ---------------- dates ---------------- */
    static int dayOf(long ms) { return (int) Math.floorDiv(ms + TimeZone.getDefault().getOffset(ms), 86_400_000L); }
    static int today() { return dayOf(System.currentTimeMillis()); }

    /* ---------------- derived stats ---------------- */
    boolean isRead(int id) { return read.containsKey(id); }

    int bookRead(int b) {
        int n = 0;
        for (int i = b * Data.PER; i < b * Data.PER + Data.PER; i++) if (read.containsKey(i)) n++;
        return n;
    }

    int booksDone() {
        int n = 0;
        for (int b = 0; b < Data.NB; b++) if (bookRead(b) == Data.PER) n++;
        return n;
    }

    int totalXP() { int t = 0; for (int v : xp.values()) t += v; return t; }
    int xpOn(int day) { Integer v = xp.get(day); return v == null ? 0 : v; }
    int todayXP() { return xpOn(today()); }
    static int level(int xp) { return (int) Math.floor((Math.sqrt(1 + 8.0 * xp / 100) - 1) / 2) + 1; }
    static int levelBase(int l) { return 50 * (l - 1) * l; }

    int streak() {
        int d = today(), n = 0;
        if (!met.contains(d) && !frozen.contains(d)) d--;
        while (met.contains(d) || frozen.contains(d)) { n++; d--; }
        return n;
    }

    List<Integer> due() {
        int t = today();
        ArrayList<Integer> out = new ArrayList<>();
        for (Map.Entry<Integer, int[]> e : srs.entrySet()) if (e.getValue()[1] <= t) out.add(e.getKey());
        Collections.sort(out, (a, b) -> Integer.compare(srs.get(a)[1], srs.get(b)[1]));
        return out;
    }

    boolean lessonDone(int b, int k) { return lessons.containsKey(b + "." + k); }

    /* ---------------- mutations ---------------- */
    void addXP(int n, boolean quiet) {
        int d = today();
        xp.put(d, xpOn(d) + n);
        if (!quiet && ev != null) ev.toast("+" + n + " XP", true);
        if (!met.contains(d) && xpOn(d) >= goal) {
            met.add(d);
            int st = streak();
            best = Math.max(best, st);
            if (ev != null) ev.celebrate("🔥", "¡Meta diaria lograda!", "Ganaste " + xpOn(d) + " XP hoy. Racha: " + st + (st == 1 ? " día." : " días."));
        }
        save();
        checkAch();
        if (ev != null) ev.changed();
    }

    void addGems(int n) { gems += n; save(); }

    /** Minijuegos (v1.3.0): +10 XP a la meta diaria la PRIMERA vez que se acierta un ítem.
     *  @return true si era la primera vez (se dio XP), false si el ítem ya había dado XP. */
    boolean awardGameXP(String itemId) {
        if (!gamesXp.add(itemId)) return false;
        addXP(XP_Q, true);
        return true;
    }

    /** Guarda la mejor puntuación de un minijuego (0..100). */
    void setGameBest(String gameId, int score) {
        Integer cur = gameBest.get(gameId);
        if (cur == null || score > cur) { gameBest.put(gameId, score); save(); }
    }

    int gameBest(String gameId) {
        Integer v = gameBest.get(gameId);
        return v == null ? 0 : v;
    }

    /** Veces que se hizo la tarea/juego `id` HOY (para las misiones de Retos). */
    int gameDay(String id) {
        Integer v = gameDay.get(today() + ":" + id);
        return v == null ? 0 : v;
    }

    /** Suma una unidad de la tarea/juego `id` al día de hoy. */
    void bumpGameDay(String id) {
        String k = today() + ":" + id;
        Integer v = gameDay.get(k);
        gameDay.put(k, v == null ? 1 : v + 1);
        save();
    }

    /** Registra una respuesta de práctica (modo Científico). */
    void recordPractice(boolean ok, int element, int position, int quadra) {
        pTotal++;
        if (ok) {
            pCorrect++;
            pStreak++;
            bumpGameDay("practice"); // v1.3.1: cuenta para la misión de Práctica de Retos
            if (pStreak > pBest) pBest = pStreak;
            pBits |= 1L << (element * 8 + position);
            if (quadra >= 0 && quadra < pQuad.length) pQuad[quadra]++;
        } else {
            pStreak = 0;
        }
        save();
        checkAch();
    }

    /** Marca un nivel de práctica como completado (bit 0 = nivel 1). */
    void completePracticeLevel(int level) {
        if (level >= 1 && level <= PracticeData.LEVELS) {
            pLevels |= 1 << (level - 1);
            save();
            checkAch();
        }
    }

    boolean practiceLevelDone(int level) { return (pLevels & (1 << (level - 1))) != 0; }

    boolean practiceLevelOpen(int level) { return level <= 1 || practiceLevelDone(level - 1); }

    /** @return true if this idea was not read before. */
    boolean markRead(int id, boolean quiet) {
        if (read.containsKey(id)) return false;
        read.put(id, System.currentTimeMillis());
        if (!srs.containsKey(id)) srs.put(id, new int[]{0, today() + 1});
        addXP(XP_READ, quiet);
        int b = Data.book(id);
        if (bookRead(b) == Data.PER && ev != null)
            ev.celebrate("📚", "¡Lección terminada!", "Leíste todas las ideas de “" + Data.bTitle[b] + "”. Haz el quiz en Aprender para dominarla.");
        return true;
    }

    void srsGrade(int id, boolean ok) {
        if (!read.containsKey(id)) return;
        int[] cur = srs.get(id);
        int box = ok ? Math.min((cur == null ? 0 : cur[0]) + 1, SRS_DAYS.length - 1) : 0;
        srs.put(id, new int[]{box, today() + SRS_DAYS[box]});
    }

    boolean toggleSave(int id) {
        boolean on;
        if (saved.containsKey(id)) { saved.remove(id); on = false; } else { saved.put(id, System.currentTimeMillis()); on = true; }
        save();
        checkAch();
        return on;
    }

    void setGoal(int g) {
        goal = g;
        int d = today();
        if (xpOn(d) >= goal && !met.contains(d)) { met.add(d); best = Math.max(best, streak()); }
        save();
    }

    /** Nivel global de dificultad de los juegos (v1.3.6): 0..3, se acota al leer y al poner. */
    void setDifficulty(int d) {
        difficulty = d < 0 ? 0 : d > 3 ? 3 : d;
        save();
    }

    /* ---------------- achievements ---------------- */
    static final String[][] ACH = {
            {"first", "🌱", "Primera idea", "Lee tu primera idea"},
            {"r25", "🔎", "Curioso", "Lee 25 ideas"},
            {"r100", "🐛", "Ratón de biblioteca", "Lee 100 ideas"},
            {"r500", "🎓", "Erudito", "Lee 500 ideas"},
            {"r1200", "🏛️", "Biblioteca", "Lee todas las ideas"},
            {"b1", "📗", "Finalista", "Termina una lección"},
            {"b10", "📚", "Estante", "Termina 10 lecciones"},
            {"s3", "🔥", "En llamas", "Racha de 3 días"},
            {"s7", "⚡", "Guerrero semanal", "Racha de 7 días"},
            {"s30", "🏆", "Imparable", "Racha de 30 días"},
            {"l1", "⭐", "Primera lección", "Completa una lección"},
            {"l25", "🌟", "Dedicado", "Completa 25 lecciones"},
            {"perfect", "💎", "Impecable", "Quiz perfecto"},
            {"q100", "🧠", "Maestro del quiz", "100 respuestas correctas"},
            {"save10", "🔖", "Coleccionista", "Guarda 10 ideas"},
            {"xp1k", "💰", "Cazador de XP", "Gana 1,000 XP"},
            // ---- práctica (modo Científico) ----
            {"p_first", "🕵️", "Primera pista", "Responde tu primer ejercicio de práctica"},
            {"p10", "🔍", "Aprendiz de detective", "10 aciertos en práctica"},
            {"p25", "🧩", "Observador", "25 aciertos en práctica"},
            {"p50", "🔬", "Analista", "50 aciertos en práctica"},
            {"p100", "🎯", "Experto", "100 aciertos en práctica"},
            {"p150", "🏛️", "Maestro tipador", "150 aciertos en práctica"},
            {"p_s3", "🔥", "En racha", "3 aciertos seguidos en práctica"},
            {"p_s5", "⚡", "Imparable", "5 aciertos seguidos en práctica"},
            {"p_s10", "💎", "Perfecto", "10 aciertos seguidos en práctica"},
            {"p_l1", "🌱", "Cimientos", "Completa el Nivel 1 de práctica"},
            {"p_l2", "🪞", "Espejo social", "Completa el Nivel 2 de práctica"},
            {"p_l3", "💭", "Lo que se anhela", "Completa el Nivel 3 de práctica"},
            {"p_l4", "👑", "Maestría", "Completa el Nivel 4 de práctica"},
            {"p_f_ne", "🔮", "Domina Ne", "Acertar Ne en sus 8 posiciones"},
            {"p_f_ni", "🕰️", "Domina Ni", "Acertar Ni en sus 8 posiciones"},
            {"p_f_se", "⚔️", "Domina Se", "Acertar Se en sus 8 posiciones"},
            {"p_f_si", "🍵", "Domina Si", "Acertar Si en sus 8 posiciones"},
            {"p_f_te", "⚙️", "Domina Te", "Acertar Te en sus 8 posiciones"},
            {"p_f_ti", "🧮", "Domina Ti", "Acertar Ti en sus 8 posiciones"},
            {"p_f_fe", "🎭", "Domina Fe", "Acertar Fe en sus 8 posiciones"},
            {"p_f_fi", "💞", "Domina Fi", "Acertar Fi en sus 8 posiciones"},
            {"p_p_base", "🧱", "Domina la base", "Acertar la base en las 8 funciones"},
            {"p_p_cre", "✨", "Domina la creativa", "Acertar la creativa en las 8 funciones"},
            {"p_p_rol", "🎭", "Domina el rol", "Acertar el rol en las 8 funciones"},
            {"p_p_dol", "💔", "Domina la dolorosa", "Acertar la dolorosa en las 8 funciones"},
            {"p_p_sug", "🌱", "Domina la sugestiva", "Acertar la sugestiva en las 8 funciones"},
            {"p_p_act", "🚀", "Domina Mobilizing", "Acertar Mobilizing en las 8 funciones"},
            {"p_p_lim", "🚧", "Domina Observing", "Acertar Observing en las 8 funciones"},
            {"p_p_fon", "🌑", "Domina la Demostrativa", "Acertar la Demostrativa en las 8 funciones"},
            {"p_q_alfa", "🌸", "Alfa completa", "10 aciertos en ejercicios de Alfa"},
            {"p_q_beta", "🌑", "Beta completa", "10 aciertos en ejercicios de Beta"},
            {"p_q_gamma", "💰", "Gamma completa", "10 aciertos en ejercicios de Gamma"},
            {"p_q_delta", "🌿", "Delta completa", "10 aciertos en ejercicios de Delta"},
    };

    /** ¿Acertó las 8 posiciones de esa función? */
    private boolean domFunc(int el) { return ((pBits >>> (el * 8)) & 0xFFL) == 0xFFL; }

    /** ¿Acertó las 8 funciones en esa posición? */
    private boolean domPos(int pos) {
        for (int el = 0; el < 8; el++) if ((pBits & (1L << (el * 8 + pos))) == 0) return false;
        return true;
    }

    private boolean achOk(int i) {
        switch (i) {
            case 0: return read.size() >= 1;
            case 1: return read.size() >= 25;
            case 2: return read.size() >= 100;
            case 3: return read.size() >= 500;
            case 4: return read.size() >= Data.N;
            case 5: return booksDone() >= 1;
            case 6: return booksDone() >= 10;
            case 7: return best >= 3;
            case 8: return best >= 7;
            case 9: return best >= 30;
            case 10: return lessons.size() >= 1;
            case 11: return lessons.size() >= 25;
            case 12: return perfect > 0;
            case 13: return qc >= 100;
            case 14: return saved.size() >= 10;
            case 15: return totalXP() >= 1000;
            // ---- práctica ----
            case 16: return pCorrect >= 1;
            case 17: return pCorrect >= 10;
            case 18: return pCorrect >= 25;
            case 19: return pCorrect >= 50;
            case 20: return pCorrect >= 100;
            case 21: return pCorrect >= 150;
            case 22: return pBest >= 3;
            case 23: return pBest >= 5;
            case 24: return pBest >= 10;
            case 25: return practiceLevelDone(1);
            case 26: return practiceLevelDone(2);
            case 27: return practiceLevelDone(3);
            case 28: return practiceLevelDone(4);
            case 29: return domFunc(0);
            case 30: return domFunc(1);
            case 31: return domFunc(2);
            case 32: return domFunc(3);
            case 33: return domFunc(4);
            case 34: return domFunc(5);
            case 35: return domFunc(6);
            case 36: return domFunc(7);
            case 37: return domPos(0);
            case 38: return domPos(1);
            case 39: return domPos(2);
            case 40: return domPos(3);
            case 41: return domPos(4);
            case 42: return domPos(5);
            case 43: return domPos(6);
            case 44: return domPos(7);
            case 45: return pQuad[0] >= 10;
            case 46: return pQuad[1] >= 10;
            case 47: return pQuad[2] >= 10;
            case 48: return pQuad[3] >= 10;
            default: return false;
        }
    }

    void checkAch() {
        for (int i = 0; i < ACH.length; i++) {
            if (!ach.containsKey(ACH[i][0]) && achOk(i)) {
                ach.put(ACH[i][0], System.currentTimeMillis());
                if (ev != null) ev.toast(ACH[i][1] + " Logro: " + ACH[i][2], false);
                save();
            }
        }
    }
}
