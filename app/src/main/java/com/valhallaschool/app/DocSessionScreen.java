package com.valhallaschool.app;

import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.Locale;

import static com.valhallaschool.app.Ui.*;

/** Sesión de una lección del documento: intro, flashcards y preguntas con
 *  retroalimentación del propio documento. Mismo estilo que SessionScreen,
 *  con el compañero incluido. Las evaluaciones muestran solucionario. */
final class DocSessionScreen extends MainActivity.Screen {
    private static final int INTRO = 0, CARD = 1, ASK = 2, FEEDBACK = 3, END = 4;

    private final int moduleIdx, unitIdx;
    private final DocData.Lesson lesson;
    private final ArrayDeque<Object> queue = new ArrayDeque<>();
    private final HashSet<DocData.Q> missed = new HashSet<>(), graded = new HashSet<>();
    private final long t0 = System.currentTimeMillis();
    private final int total;
    private int done, combo, firstOk, answered, cardsKnown, sel = -1, phase;
    private boolean flipped;
    private Object item;
    private TextView[] opts;
    private int[] perm;

    private final Views.Bar bar;
    private final TextView comboTx, fbTitle, fbText, btn;
    private final LinearLayout main, foot;
    private final View divider;
    private final ScrollView sc;
    private Companion companion;

    static void open(MainActivity a, int moduleIdx, int unitIdx) {
        DocData.load(a);
        a.push(new DocSessionScreen(a, moduleIdx, unitIdx));
    }

    private DocSessionScreen(MainActivity a, int moduleIdx, int unitIdx) {
        super(a);
        up = true;
        this.moduleIdx = moduleIdx;
        this.unitIdx = unitIdx;
        lesson = DocData.MODULES.get(moduleIdx).unit(unitIdx);
        queue.add("intro");
        queue.addAll(lesson.cards);
        ArrayList<DocData.Q> qs = new ArrayList<>(lesson.questions);
        Collections.shuffle(qs, Quiz.R);
        queue.addAll(qs);
        total = queue.size();

        LinearLayout col = col(a);
        LinearLayout top = row(a);
        top.setPadding(dp(6), dp(8), dp(14), dp(6));
        top.addView(iconBtn(a, R.drawable.ic_close, MUTED, x -> close()));
        bar = new Views.Bar(a);
        LinearLayout.LayoutParams bl = lpm(0, dp(14), 6, 0, 10, 0);
        bl.weight = 1;
        top.addView(bar, bl);
        comboTx = tv(a, "", 14, ACCENT, BLACK);
        comboTx.setGravity(Gravity.END);
        top.addView(comboTx, lp(dp(52), W));
        col.addView(top, lp(M, W));

        sc = new ScrollView(a);
        main = col(a);
        main.setPadding(dp(18), dp(12), dp(18), dp(20));
        sc.addView(main);
        col.addView(sc, lp(M, 0, 1));

        divider = new View(a);
        divider.setBackgroundColor(LINE);
        col.addView(divider, lp(M, dp(2)));
        foot = col(a);
        foot.setPadding(dp(18), dp(16), dp(18), dp(18));
        fbTitle = tv(a, "", 20, GREEN, BLACK);
        fbText = tv(a, "", 15, TEXT, REG);
        fbText.setLineSpacing(0, 1.25f);
        foot.addView(fbTitle);
        foot.addView(fbText, lpm(M, W, 0, 4, 0, 0));
        btn = Ui.btn(a, "Continuar", B_GREEN, x -> onBtn());
        foot.addView(btn, lpm(M, W, 0, 14, 0, 0));
        col.addView(foot, lp(M, W));
        v = col;
        next();
    }

    private void close() {
        if (phase == END) { onBtn(); return; }
        a.ask("¿Salir de la lección?", "Pierdes el avance de esta sesión.", "Salir", a::back, true);
    }

    @Override boolean onBack() { close(); return true; }

    private void updateBar() {
        bar.set(total == 0 ? 1f : done / (float) total, GREEN);
        comboTx.setText(combo >= 2 ? combo + "×🔥" : "");
    }

    private void setFoot(int state) {
        foot.setBackgroundColor(state == 1 ? mix(GREEN, BG, 0.16f) : state == 2 ? mix(RED, BG, 0.14f) : BG);
        divider.setVisibility(state == 0 ? View.VISIBLE : View.INVISIBLE);
        fbTitle.setVisibility(state == 0 ? View.GONE : View.VISIBLE);
        fbText.setVisibility(state == 2 ? View.VISIBLE : View.GONE);
    }

    private void setBtn(String label, int style) {
        btn.setText(label.toUpperCase(Locale.ROOT));
        styleBtn(btn, style);
    }

    private void next() {
        updateBar();
        setFoot(0);
        sc.scrollTo(0, 0);
        main.removeAllViews();
        item = queue.poll();
        if (item == null) { finish(); return; }
        companion = new Companion(a);
        main.addView(companion.root(), lpm(M, W, 0, 0, 0, 4));
        companion.next();

        if (item instanceof String) {
            phase = INTRO;
            DocData.Module m = DocData.MODULES.get(moduleIdx);
            TextView tag = tv(a, ("MÓDULO " + m.n + " · " + m.title).toUpperCase(Locale.ROOT), 12, BLUE, BLACK);
            tag.setLetterSpacing(0.08f);
            main.addView(tag, lpm(M, W, 0, 6, 0, 8));
            main.addView(tv(a, lesson.eval ? lesson.title : "Lección " + lesson.n + " · " + lesson.title, 24, TEXT, BLACK), lpm(M, W, 0, 0, 0, 14));
            if (lesson.intro != null && !lesson.intro.trim().isEmpty()) {
                LinearLayout ctx = col(a);
                ctx.setBackground(round(SURF, 18, LINE, 2));
                ctx.setPadding(dp(16), dp(16), dp(16), dp(16));
                TextView bd = tv(a, lesson.intro.trim(), 16, mix(TEXT, BG, 0.88f), REG);
                bd.setLineSpacing(0, 1.3f);
                ctx.addView(bd);
                main.addView(ctx, lp(M, W));
            }
            setBtn(lesson.cards.isEmpty() ? "Empezar" : "A las flashcards", B_GREEN);
            return;
        }

        if (item instanceof String[]) {
            phase = CARD;
            flipped = false;
            String[] card = (String[]) item;
            TextView tag = tv(a, "FLASHCARD · TOCA PARA VOLTEAR", 12, BLUE, BLACK);
            tag.setLetterSpacing(0.08f);
            main.addView(tag, lpm(M, W, 0, 6, 0, 12));
            LinearLayout ctx = col(a);
            ctx.setBackground(round(SURF, 18, LINE, 2));
            ctx.setPadding(dp(18), dp(22), dp(18), dp(22));
            ctx.setMinimumHeight(dp(300));
            ctx.setGravity(Gravity.CENTER_VERTICAL);
            TextView bd = tv(a, card[0], 20, TEXT, BOLD);
            bd.setLineSpacing(0, 1.3f);
            ctx.addView(bd);
            ctx.setOnClickListener(x -> {
                flipped = !flipped;
                bd.setText(flipped ? card[1] : card[0]);
                bd.setTypeface(flipped ? REG : BOLD);
                bd.setTextSize(flipped ? 17 : 20);
            });
            main.addView(ctx, lp(M, W));
            LinearLayout bs = row(a);
            bs.addView(btn(a, "A repasar", B_GHOST, x -> { done++; next(); }), lp(0, W, 1));
            LinearLayout.LayoutParams p2 = lpm(0, W, 10, 0, 0, 0);
            p2.weight = 1;
            bs.addView(btn(a, "La sabía", B_GREEN, x -> { cardsKnown++; done++; next(); }), p2);
            main.addView(bs, lpm(M, W, 0, 16, 0, 0));
            setBtn("Continuar", B_OFF);
            return;
        }

        phase = ASK;
        sel = -1;
        DocData.Q q = (DocData.Q) item;
        main.addView(tv(a, q.prompt, 21, TEXT, BLACK), lpm(M, W, 0, 6, 0, 16));
        perm = Quiz.shuffled(q.opts.length);
        LinearLayout ol = col(a);
        opts = new TextView[q.opts.length];
        for (int i = 0; i < q.opts.length; i++) {
            final int idx = i;
            TextView o = tv(a, q.opts[perm[i]], 16, TEXT, MEDIUM);
            o.setPadding(dp(16), dp(14), dp(16), dp(17));
            optStyle(o, 0);
            o.setOnClickListener(x -> {
                if (phase != ASK) return;
                sel = idx;
                for (int k = 0; k < opts.length; k++) optStyle(opts[k], k == idx ? 1 : 0);
                setBtn("Comprobar", B_GREEN);
            });
            opts[i] = o;
            ol.addView(o, lpm(M, W, 0, 0, 0, 10));
        }
        main.addView(ol, lp(M, W));
        setBtn("Comprobar", B_OFF);
    }

    private static void optStyle(TextView o, int s) {
        int border = s == 1 ? BLUE : s == 2 ? GREEN : s == 3 ? RED : LINE;
        int fill = s == 1 ? mix(BLUE, SURF, 0.12f) : s == 2 ? mix(GREEN, SURF, 0.14f) : s == 3 ? mix(RED, SURF, 0.12f) : SURF;
        o.setBackground(raised(fill, border, 16, 3, border));
    }

    private int correctIdx(DocData.Q q) {
        for (int i = 0; i < perm.length; i++) if (perm[i] == q.answer) return i;
        return 0;
    }

    private void onBtn() {
        switch (phase) {
            case INTRO: done++; next(); break;
            case ASK: if (sel >= 0) check(); break;
            case FEEDBACK: next(); break;
            case END: a.back(); break;
            default: break;
        }
    }

    private void check() {
        DocData.Q q = (DocData.Q) item;
        int correct = correctIdx(q);
        boolean ok = sel == correct;
        if (companion != null) companion.react(ok);
        for (int k = 0; k < opts.length; k++) optStyle(opts[k], k == correct ? 2 : (k == sel && !ok) ? 3 : 0);
        if (graded.add(q)) {
            answered++;
            Store.I.qa++;
            if (ok) { Store.I.qc++; firstOk++; }
        }
        if (ok) {
            combo++;
            done++;
            fbTitle.setText(Companion.winLine());
            fbTitle.setTextColor(GREEN);
            setFoot(1);
            if (q.explain != null && !q.explain.trim().isEmpty()) {
                fbText.setText(q.explain.trim());
                fbText.setVisibility(View.VISIBLE);
            }
            setBtn("Continuar", B_GREEN);
        } else {
            combo = 0;
            missed.add(q);
            queue.add(q);
            v.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
            fbTitle.setText(Companion.failLine());
            fbTitle.setTextColor(RED);
            fbText.setText("Respuesta correcta: " + q.opts[q.answer]
                    + (q.explain != null && !q.explain.trim().isEmpty() ? "\n\n" + q.explain.trim() : ""));
            setFoot(2);
            setBtn("Continuar", B_RED);
        }
        phase = FEEDBACK;
        updateBar();
        Store.I.save();
    }

    private void finish() {
        Store S = Store.I;
        phase = END;
        boolean perfect = answered > 0 && missed.isEmpty();
        int sessionXp = cardsKnown * 2 + firstOk * 10;
        String key = DocData.key(moduleIdx, unitIdx);
        int prevBest = S.docBest.containsKey(key) ? S.docBest.get(key) : 0;
        int gain = Math.max(0, sessionXp - prevBest);
        if (sessionXp > prevBest) S.docBest.put(key, sessionXp);
        boolean firstTime = !S.lessons.containsKey(key);
        S.lessons.put(key, System.currentTimeMillis());
        if (perfect) S.perfect++;
        long secs = (System.currentTimeMillis() - t0) / 1000;
        int acc = answered > 0 ? Math.round(firstOk * 100f / answered) : 100;

        LinearLayout fin = col(a);
        fin.setGravity(Gravity.CENTER_HORIZONTAL);
        fin.setPadding(0, dp(40), 0, 0);
        fin.addView(tv(a, perfect ? "💎" : "🏆", 84, TEXT, REG));
        fin.addView(tv(a, perfect ? "¡Perfecto! ¿Casualidad?" : lesson.eval ? "¡Evaluación completada!" : "¡Lección completada!",
                28, ACCENT, BLACK), lpm(W, W, 0, 10, 0, 0));
        TextView p = tv(a, missed.isEmpty() ? "Todo correcto a la primera."
                : missed.size() + (missed.size() == 1 ? " pregunta falló" : " preguntas fallaron") + " a la primera.", 15, MUTED, REG);
        p.setGravity(Gravity.CENTER);
        fin.addView(p, lpm(W, W, 0, 10, 0, 24));
        LinearLayout tiles = row(a);
        tiles.addView(tile("XP", String.valueOf(gain), ACCENT), lp(0, W, 1));
        LinearLayout.LayoutParams p2 = lpm(0, W, 10, 0, 0, 0), p3 = lpm(0, W, 10, 0, 0, 0);
        p2.weight = 1; p3.weight = 1;
        tiles.addView(tile("PRECISIÓN", acc + "%", GREEN), p2);
        tiles.addView(tile("TIEMPO", (secs / 60) + ":" + String.format(Locale.ROOT, "%02d", secs % 60), BLUE), p3);
        fin.addView(tiles, lp(M, W));
        main.addView(fin, lp(M, W));

        if (lesson.eval) {
            main.addView(section(a, "Solucionario"), lpm(M, W, 0, 24, 0, 8));
            int i = 1;
            for (DocData.Q q : lesson.questions) {
                LinearLayout ctx = col(a);
                ctx.setBackground(round(SURF, 16, LINE, 1));
                ctx.setPadding(dp(14), dp(12), dp(14), dp(12));
                ctx.addView(tv(a, i++ + ". " + q.prompt, 15, TEXT, BOLD));
                ctx.addView(tv(a, "✓ " + q.opts[q.answer], 15, GREEN, MEDIUM), lpm(M, W, 0, 6, 0, 0));
                if (q.explain != null && !q.explain.trim().isEmpty())
                    ctx.addView(tv(a, q.explain.trim(), 14, MUTED, REG), lpm(M, W, 0, 4, 0, 0));
                main.addView(ctx, lpm(M, W, 0, 0, 0, 10));
            }
        }

        setFoot(0);
        setBtn("Continuar", B_GREEN);
        updateBar();
        Sfx.play(Sfx.WIN);
        a.confetti();
        if (firstTime) S.addGems(10 + (perfect ? 5 : 0));
        if (gain > 0) S.addXP(gain, true); else S.save();
        S.checkAch();
        if (gain > 0) a.toast("+" + gain + " XP", true);
        a.dirty();
        RankingSync.submit(a);
    }

    private LinearLayout tile(String label, String value, int color) {
        LinearLayout t = col(a);
        t.setBackground(round(SURF, 16, color, 2));
        TextView l = tv(a, label, 11, 0xff111111, BLACK);
        l.setGravity(Gravity.CENTER);
        l.setLetterSpacing(0.06f);
        l.setPadding(0, dp(5), 0, dp(5));
        android.graphics.drawable.GradientDrawable g = new android.graphics.drawable.GradientDrawable();
        g.setColor(color);
        float r = dp(14);
        g.setCornerRadii(new float[]{r, r, r, r, 0, 0, 0, 0});
        l.setBackground(g);
        t.addView(l, lp(M, W));
        TextView v = tv(a, value, 20, TEXT, BLACK);
        v.setGravity(Gravity.CENTER);
        v.setPadding(0, dp(12), 0, dp(12));
        t.addView(v, lp(M, W));
        return t;
    }
}
