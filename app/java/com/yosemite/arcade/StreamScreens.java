package com.yosemite.arcade;

import android.app.Activity;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.os.Build;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

/**
 * The native player's screens before the picture (design canvas "Arcade TV redesign", row "Streams:
 * starting a game"): Launch (loading steps, or a problem with buttons) and ResumePicker (where to start).
 * Sizes are the boards' 1920x1080 design pixels, scaled to the screen like the Home screen.
 */
final class StreamScreens {
    // the redesign's palette (Look)
    static final int BG = Look.PAGE, CARD = Look.CARD, CHIP = Look.RAISED, KEY = Look.KEY, TEXT = Look.TEXT,
            SOFT = Look.SOFT, MUTED = Look.MUTED, DIM = Look.DIM, EYEBROW = Look.LAVENDER, OK = Look.GREEN,
            RING_OFF = Look.DEEP, WARN_BG = Look.AMBER_BG, WARN = Look.AMBER;

    private StreamScreens() { }

    // ---- shared helpers -------------------------------------------------------------------------

    static float scale(Activity a) { return a.getResources().getDisplayMetrics().widthPixels / 1920f; }

    static TextView text(Activity a, float k, String s, float px, int color, boolean bold) {
        TextView t = new TextView(a);
        t.setText(s);
        t.setTextColor(color);
        t.setTextSize(TypedValue.COMPLEX_UNIT_PX, px * k);
        t.setIncludeFontPadding(false);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }

    static GradientDrawable round(int color, float radius) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(radius);
        return g;
    }

    /** White ring when focused (drawn over a card as its foreground, or around a pill). */
    static Drawable ring(float k, float radius) {
        GradientDrawable on = new GradientDrawable();
        on.setColor(Color.TRANSPARENT);
        on.setCornerRadius(radius);
        on.setStroke(Math.round(5 * k), Color.WHITE);
        StateListDrawable s = new StateListDrawable();
        s.addState(new int[]{android.R.attr.state_focused}, on);
        s.addState(new int[0], new ColorDrawable(Color.TRANSPARENT));
        return s;
    }

    /** A pill button: filled, white ring when focused. */
    static TextView pill(Activity a, float k, String label, boolean primary, Runnable onPress) {
        TextView b = text(a, k, label, primary ? 26 : 24, primary ? Color.WHITE : TEXT, primary);
        b.setGravity(Gravity.CENTER);
        b.setPadding(Math.round(40 * k), 0, Math.round(40 * k), 0);
        GradientDrawable fill = round(primary ? Ui.ACCENT : CHIP, 40 * k);
        GradientDrawable focused = round(primary ? Ui.ACCENT : CHIP, 40 * k);
        focused.setStroke(Math.round(5 * k), Color.WHITE);
        StateListDrawable s = new StateListDrawable();
        s.addState(new int[]{android.R.attr.state_focused}, focused);
        s.addState(new int[0], fill);
        b.setBackground(s);
        b.setFocusable(true);
        b.setClickable(true);
        b.setOnClickListener(v -> onPress.run());
        return b;
    }

    static TextView keyHint(Activity a, float k, String key) {
        TextView t = text(a, k, key, 18, TEXT, true);
        t.setGravity(Gravity.CENTER);
        t.setPadding(Math.round(16 * k), 0, Math.round(16 * k), 0);
        t.setBackground(round(KEY, 20 * k));
        return t;
    }

    static void blur(ImageView v, float k) {
        if (Build.VERSION.SDK_INT >= 31) {
            v.setRenderEffect(android.graphics.RenderEffect.createBlurEffect(60 * k, 60 * k, android.graphics.Shader.TileMode.CLAMP));
        }
    }

    // ---- Launch ---------------------------------------------------------------------------------

    /** Loading steps while the server starts the game; or a problem (busy, error) with buttons. */
    static final class Launch extends FrameLayout {
        private final Activity a;
        private final float k;
        private final ImageView backdrop, cover;
        private final TextView chip1, chip2, title, sub, backHint;
        private final LinearLayout body, stepList, problem;
        private final ProgressBar bar;
        private String[] labels = new String[0];
        private final List<long[]> times = new ArrayList<>(); // per step: started, ended
        private int current = -1;

        Launch(Activity a) {
            super(a);
            this.a = a;
            k = scale(a);
            setBackgroundColor(BG);
            backdrop = new ImageView(a);
            backdrop.setScaleType(ImageView.ScaleType.CENTER_CROP);
            backdrop.setAlpha(0.35f);
            blur(backdrop, k);
            addView(backdrop, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
            View dim = new View(a);
            dim.setBackgroundColor(0xB80C0B0F);
            addView(dim, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));

            LinearLayout page = new LinearLayout(a);
            page.setOrientation(LinearLayout.VERTICAL);
            page.setPadding(px(160), px(96), px(160), px(72));
            addView(page, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));

            LinearLayout row = new LinearLayout(a);
            row.setGravity(Gravity.CENTER_VERTICAL);
            page.addView(row, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, 0, 1));
            cover = new ImageView(a);
            cover.setScaleType(ImageView.ScaleType.CENTER_CROP);
            cover.setBackground(round(CARD, 28 * k));
            cover.setClipToOutline(true);
            cover.setElevation(px(24));
            row.addView(cover, new LinearLayout.LayoutParams(px(400), px(600)));

            body = new LinearLayout(a);
            body.setOrientation(LinearLayout.VERTICAL);
            LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1);
            bl.leftMargin = px(120);
            row.addView(body, bl);

            LinearLayout chips = new LinearLayout(a);
            chip1 = chip(); chip2 = chip();
            chips.addView(chip1, new LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, px(44)));
            LinearLayout.LayoutParams c2 = new LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, px(44));
            c2.leftMargin = px(12);
            chips.addView(chip2, c2);
            body.addView(chips);
            title = text(a, k, "", 96, TEXT, true);
            title.setPadding(0, px(18), 0, px(18));
            title.setMaxLines(2);
            body.addView(title);
            sub = text(a, k, "", 24, MUTED, false);
            body.addView(sub);

            stepList = new LinearLayout(a);
            stepList.setOrientation(LinearLayout.VERTICAL);
            LinearLayout.LayoutParams sl = new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
            sl.topMargin = px(40);
            body.addView(stepList, sl);
            bar = new ProgressBar(a, null, android.R.attr.progressBarStyleHorizontal);
            bar.setMax(100);
            bar.setProgressTintList(android.content.res.ColorStateList.valueOf(Ui.ACCENT));
            bar.setProgressBackgroundTintList(android.content.res.ColorStateList.valueOf(CHIP));
            LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(px(980), px(10));
            bp.topMargin = px(28);
            body.addView(bar, bp);

            problem = new LinearLayout(a);
            problem.setOrientation(LinearLayout.VERTICAL);
            problem.setBackground(round(CARD, 32 * k));
            problem.setPadding(px(48), px(44), px(48), px(44));
            problem.setVisibility(GONE);
            LinearLayout.LayoutParams pl = new LinearLayout.LayoutParams(px(1060), LayoutParams.WRAP_CONTENT);
            pl.topMargin = px(40);
            body.addView(problem, pl);

            LinearLayout foot = new LinearLayout(a);
            foot.setGravity(Gravity.CENTER_VERTICAL);
            foot.addView(keyHint(a, k, "Back"), new LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, px(40)));
            backHint = text(a, k, "Cancel and go back", 20, MUTED, false);
            backHint.setPadding(px(14), 0, px(46), 0);
            foot.addView(backHint);
            foot.addView(keyHint(a, k, "Hold Select"), new LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, px(40)));
            TextView sel = text(a, k, "Game menu once it's running", 20, MUTED, false);
            sel.setPadding(px(14), 0, 0, 0);
            foot.addView(sel);
            page.addView(foot);
        }

        private int px(float v) { return Math.round(v * k); }

        private TextView chip() {
            TextView t = text(a, k, "", 19, SOFT, true);
            t.setGravity(Gravity.CENTER_VERTICAL);
            t.setPadding(px(20), 0, px(20), 0);
            t.setBackground(round(CHIP, 22 * k));
            t.setVisibility(GONE);
            return t;
        }

        void setGame(String name, String chipA, String chipB, String subline) {
            title.setText(name);
            chip1.setText(chipA == null ? "" : chipA);
            chip1.setVisibility(chipA == null || chipA.isEmpty() ? GONE : VISIBLE);
            chip2.setText(chipB == null ? "" : chipB);
            chip2.setVisibility(chipB == null || chipB.isEmpty() ? GONE : VISIBLE);
            setSub(subline);
        }

        void setSub(String s) { sub.setText(s == null ? "" : s); sub.setVisibility(s == null || s.isEmpty() ? GONE : VISIBLE); }

        void setCover(Bitmap b) {
            if (b == null) return;
            cover.setImageBitmap(b);
            backdrop.setImageBitmap(b);
        }

        void setSteps(String... names) {
            labels = names;
            times.clear();
            for (int i = 0; i < names.length; i++) times.add(new long[]{0, 0});
            current = -1;
            render(null);
        }

        /** Step i is under way (earlier ones are done); note: a line beside it. */
        void step(int i, String note) {
            long now = System.currentTimeMillis();
            if (i != current) {
                for (int j = 0; j < Math.min(i, times.size()); j++) {
                    if (times.get(j)[0] == 0) times.get(j)[0] = now;
                    if (times.get(j)[1] == 0) times.get(j)[1] = now;
                }
                if (i < times.size() && times.get(i)[0] == 0) times.get(i)[0] = now;
                current = i;
            }
            problem.setVisibility(GONE);
            stepList.setVisibility(VISIBLE);
            bar.setVisibility(VISIBLE);
            backHint.setText("Cancel and go back");
            render(note);
        }

        /** Rename a step (e.g. "Unpacking the game" once the server says so). */
        void rename(int i, String label) {
            if (i < labels.length) { labels[i] = label; render(null); }
        }

        private String lastNote;

        private void render(String note) {
            if (note != null) lastNote = note;
            stepList.removeAllViews();
            for (int i = 0; i < labels.length; i++) {
                boolean done = i < current, now = i == current;
                LinearLayout r = new LinearLayout(a);
                r.setGravity(Gravity.CENTER_VERTICAL);
                TextView dot = text(a, k, done ? "✓" : "", 24, BG, true);
                dot.setGravity(Gravity.CENTER);
                GradientDrawable d = round(done ? OK : now ? Ui.ACCENT : Color.TRANSPARENT, 22 * k);
                if (!done && !now) d.setStroke(px(3), RING_OFF);
                dot.setBackground(d);
                r.addView(dot, new LinearLayout.LayoutParams(px(44), px(44)));
                TextView l = text(a, k, labels[i], 30, done ? MUTED : now ? TEXT : DIM, now);
                l.setPadding(px(22), 0, px(22), 0);
                r.addView(l);
                String n = "";
                if (done) {
                    long[] t = times.get(i);
                    if (t[0] > 0 && t[1] >= t[0]) n = String.format(java.util.Locale.ROOT, "%.1f s", (t[1] - t[0]) / 1000.0);
                } else if (now && lastNote != null) n = lastNote;
                r.addView(text(a, k, n, 20, DIM, false));
                LinearLayout.LayoutParams rl = new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, px(56));
                rl.bottomMargin = px(22);
                stepList.addView(r, rl);
            }
            int pct = labels.length == 0 ? 0 : Math.round((Math.max(0, current) + 0.5f) / labels.length * 100);
            bar.setProgress(Math.min(100, pct));
        }

        /** Replaces the steps with a message and buttons; the first button gets focus. */
        void showProblem(String heading, String message, String[] buttons, Runnable[] actions) {
            stepList.setVisibility(GONE);
            bar.setVisibility(GONE);
            problem.removeAllViews();
            problem.addView(text(a, k, heading, 44, TEXT, true));
            TextView m = text(a, k, message, 26, SOFT, false);
            m.setLineSpacing(0, 1.3f);
            m.setPadding(0, px(22), 0, px(34));
            problem.addView(m);
            LinearLayout row = new LinearLayout(a);
            View first = null;
            for (int i = 0; i < buttons.length; i++) {
                TextView b = pill(a, k, buttons[i], i == 0, actions[i]);
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, px(80));
                if (i > 0) lp.leftMargin = px(18);
                row.addView(b, lp);
                if (first == null) first = b;
            }
            problem.addView(row);
            problem.setVisibility(VISIBLE);
            backHint.setText("Back to the game page");
            setVisibility(VISIBLE);
            if (first != null) first.requestFocus();
        }

        boolean showingProblem() { return problem.getVisibility() == VISIBLE; }
    }

    // ---- ResumePicker -----------------------------------------------------------------------------

    /** One way to start: a save state, an in-game save, or a fresh start. */
    static final class Choice {
        String title, line, when, picUrl;
        String joinPlatform, joinContainer; // set on "Join <host>'s game"
        Bitmap picture;
        Integer stateId, saveId;
        long time; // ms, for "newer" checks
    }

    interface Picked { void onPick(Choice c); }

    /** Where do you want to start? Continue (latest state) is focused; OK on it plays. */
    static final class ResumePicker extends LinearLayout {
        private final float k;
        private View first;
        boolean multiplayer; // "Play with others": the session can be joined from RomM

        ResumePicker(Activity a, String game, Bitmap coverArt, Choice cont, Choice inGameSave, Choice fresh,
                     List<Choice> others, int totalStates, String warning, Choice join, boolean multiplayerOn, Picked picked) {
            super(a);
            k = scale(a);
            setOrientation(VERTICAL);
            setBackgroundColor(BG);
            setPadding(px(96), px(64), px(96), px(56));

            LinearLayout head = new LinearLayout(a);
            head.setGravity(Gravity.CENTER_VERTICAL);
            ImageView c = new ImageView(a);
            c.setScaleType(ImageView.ScaleType.CENTER_CROP);
            c.setBackground(round(CARD, 10 * k));
            c.setClipToOutline(true);
            if (coverArt != null) c.setImageBitmap(coverArt);
            head.addView(c, new LayoutParams(px(72), px(108)));
            LinearLayout names = new LinearLayout(a);
            names.setOrientation(VERTICAL);
            names.setPadding(px(28), 0, 0, 0);
            TextView eb = text(a, k, "WHERE DO YOU WANT TO START?", 18, EYEBROW, true);
            eb.setLetterSpacing(0.15f);
            names.addView(eb);
            TextView t = text(a, k, game, 60, TEXT, true);
            t.setPadding(0, px(8), 0, 0);
            t.setSingleLine(true);
            t.setEllipsize(android.text.TextUtils.TruncateAt.END);
            names.addView(t);
            head.addView(names, new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1));
            multiplayer = multiplayerOn;
            final TextView mp = pill(a, k, "", false, () -> { });
            mp.setTextSize(TypedValue.COMPLEX_UNIT_PX, 20 * k);
            mp.setPadding(px(26), 0, px(26), 0);
            mp.setText("Others can join: " + (multiplayer ? "On" : "Off"));
            mp.setOnClickListener(v -> { multiplayer = !multiplayer; mp.setText("Others can join: " + (multiplayer ? "On" : "Off")); });
            LayoutParams mpl = new LayoutParams(LayoutParams.WRAP_CONTENT, px(60));
            mpl.rightMargin = px(28);
            head.addView(mp, mpl);
            head.addView(text(a, k, "B or Back: go back", 20, MUTED, false));
            addView(head);

            LinearLayout main = new LinearLayout(a);
            LayoutParams ml = new LayoutParams(LayoutParams.MATCH_PARENT, px(500));
            ml.topMargin = px(40);
            addView(main, ml);

            Choice big = cont != null ? cont : fresh;
            FrameLayout bigCard = bigCard(a, big, coverArt, cont != null ? "Continue" : "Start", picked);
            main.addView(bigCard, new LayoutParams(px(980), LayoutParams.MATCH_PARENT));
            first = bigCard;

            LinearLayout side = new LinearLayout(a);
            side.setOrientation(VERTICAL);
            LayoutParams sl = new LayoutParams(0, LayoutParams.MATCH_PARENT, 1);
            sl.leftMargin = px(36);
            main.addView(side, sl);
            if (warning != null) {
                TextView w = text(a, k, "⚠  " + warning, 20, WARN, false);
                w.setLineSpacing(0, 1.3f);
                w.setPadding(px(26), px(22), px(26), px(22));
                w.setBackground(round(WARN_BG, 24 * k));
                LayoutParams wl = new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
                wl.bottomMargin = px(24);
                side.addView(w, wl);
            }
            if (join != null) side.addView(option(a, join.title, join.line, join, picked,
                    "M9 11a4 4 0 1 0 0-8 4 4 0 0 0 0 8zM2 21a7 7 0 0 1 14 0M17 3.5a4 4 0 0 1 0 7.5M22 21a7 7 0 0 0-5-6.7"), optionLp(true));
            if (inGameSave != null) side.addView(option(a, "Load in-game save", inGameSave.line, inGameSave, picked, "M5 3h11l3 3v13a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2V5a2 2 0 0 1 2-2z"), optionLp(true));
            if (cont != null) side.addView(option(a, "Start fresh", fresh.line, fresh, picked, "M12 5v14M5 12h14"), optionLp(inGameSave == null));

            if (others != null && !others.isEmpty()) {
                LinearLayout titleRow = new LinearLayout(a);
                titleRow.setGravity(Gravity.BOTTOM);
                TextView h = text(a, k, "OTHER SAVE STATES", 22, EYEBROW, true);
                h.setLetterSpacing(0.1f);
                titleRow.addView(h);
                TextView n = text(a, k, totalStates + " in all", 20, DIM, false);
                n.setPadding(px(16), 0, 0, 0);
                titleRow.addView(n);
                LayoutParams tl = new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
                tl.topMargin = px(40);
                addView(titleRow, tl);
                HorizontalScrollView hs = new HorizontalScrollView(a);
                hs.setHorizontalScrollBarEnabled(false);
                hs.setClipToPadding(false);
                LinearLayout strip = new LinearLayout(a);
                strip.setPadding(px(8), px(8), px(8), px(8));
                for (Choice o : others) {
                    FrameLayout card = thumb(a, o, picked);
                    LayoutParams cl = new LayoutParams(px(330), px(220));
                    cl.rightMargin = px(24);
                    strip.addView(card, cl);
                }
                hs.addView(strip);
                LayoutParams hl = new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
                hl.topMargin = px(10);
                addView(hs, hl);
            }
        }

        private int px(float v) { return Math.round(v * k); }

        void focusFirst() { if (first != null) first.requestFocus(); }

        private LayoutParams optionLp(boolean grow) {
            LayoutParams l = new LayoutParams(LayoutParams.MATCH_PARENT, 0, 1);
            l.bottomMargin = px(24);
            return l;
        }

        private FrameLayout focusCard(Activity a, float radius, Choice c, Picked picked) {
            FrameLayout f = new FrameLayout(a);
            f.setBackground(round(CARD, radius * k));
            f.setClipToOutline(true);
            f.setForeground(ring(k, radius * k));
            f.setFocusable(true);
            f.setClickable(true);
            f.setOnClickListener(v -> picked.onPick(c));
            return f;
        }

        private FrameLayout bigCard(Activity a, Choice c, Bitmap fallbackArt, String action, Picked picked) {
            FrameLayout f = focusCard(a, 32, c, picked);
            LinearLayout col = new LinearLayout(a);
            col.setOrientation(VERTICAL);
            ImageView img = new ImageView(a);
            img.setScaleType(ImageView.ScaleType.CENTER_CROP);
            img.setImageBitmap(c.picture != null ? c.picture : fallbackArt);
            col.addView(img, new LayoutParams(LayoutParams.MATCH_PARENT, px(380)));
            LinearLayout label = new LinearLayout(a);
            label.setGravity(Gravity.CENTER_VERTICAL);
            label.setPadding(px(36), 0, px(36), 0);
            TextView go = text(a, k, "▶  " + action, 26, Color.WHITE, true);
            go.setGravity(Gravity.CENTER);
            go.setPadding(px(28), 0, px(28), 0);
            go.setBackground(round(Ui.ACCENT, 30 * k));
            label.addView(go, new LayoutParams(LayoutParams.WRAP_CONTENT, px(60)));
            LinearLayout words = new LinearLayout(a);
            words.setOrientation(VERTICAL);
            words.setPadding(px(22), 0, 0, 0);
            words.addView(text(a, k, c.title, 26, TEXT, true));
            TextView l2 = text(a, k, c.line == null ? "" : c.line, 19, MUTED, false);
            l2.setPadding(0, px(6), 0, 0);
            words.addView(l2);
            label.addView(words);
            col.addView(label, new LayoutParams(LayoutParams.MATCH_PARENT, 0, 1));
            f.addView(col);
            return f;
        }

        private FrameLayout option(Activity a, String heading, String line, Choice c, Picked picked, String iconPath) {
            FrameLayout f = focusCard(a, 28, c, picked);
            LinearLayout r = new LinearLayout(a);
            r.setGravity(Gravity.CENTER_VERTICAL);
            r.setPadding(px(36), 0, px(36), 0);
            Drawable d = Icons.line(iconPath, Look.LAVENDER, 1.8f);
            d.setBounds(0, 0, px(32), px(32));
            TextView icon = new TextView(a);
            icon.setCompoundDrawables(d, null, null, null);
            icon.setGravity(Gravity.CENTER);
            icon.setPadding(px(20), 0, 0, 0);
            icon.setBackground(round(CHIP, 36 * k));
            r.addView(icon, new LayoutParams(px(72), px(72)));
            LinearLayout words = new LinearLayout(a);
            words.setOrientation(VERTICAL);
            words.setPadding(px(24), 0, 0, 0);
            words.addView(text(a, k, heading, 28, TEXT, true));
            TextView l2 = text(a, k, line == null ? "" : line, 19, MUTED, false);
            l2.setPadding(0, px(6), 0, 0);
            words.addView(l2);
            r.addView(words);
            f.addView(r);
            return f;
        }

        private FrameLayout thumb(Activity a, Choice c, Picked picked) {
            FrameLayout f = focusCard(a, 22, c, picked);
            LinearLayout col = new LinearLayout(a);
            col.setOrientation(VERTICAL);
            ImageView img = new ImageView(a);
            img.setScaleType(ImageView.ScaleType.CENTER_CROP);
            if (c.picture != null) img.setImageBitmap(c.picture);
            col.addView(img, new LayoutParams(LayoutParams.MATCH_PARENT, px(160)));
            TextView w = text(a, k, c.when, 20, TEXT, false);
            w.setGravity(Gravity.CENTER_VERTICAL);
            w.setPadding(px(20), 0, px(20), 0);
            col.addView(w, new LayoutParams(LayoutParams.MATCH_PARENT, 0, 1));
            f.addView(col);
            return f;
        }
    }

    // ---- GameMenu -----------------------------------------------------------------------------------

    /**
     * The in-game menu over the stream (board "Stream · In-game menu"): big tiles, then pills, then a status
     * line with Quit without saving / Save and quit. A sub-view (discs, invites) can replace the middle;
     * Back returns from it. Built by StreamActivity from what the server says this game supports.
     */
    static final class GameMenu extends FrameLayout {
        private final Activity a;
        private final float k;
        private final LinearLayout card, middle;
        private final TextView eyebrowView, backView;
        private final LinearLayout tiles, bottom;
        private LinearLayout pillRow; // the row pills are added to; a new one starts when the next pill won't fit
        private float pillRowUsed;
        private final TextView statusView;
        private View firstTile, sub;
        private String eyebrow, backHint;
        Runnable onClose;

        GameMenu(Activity a, String title, String eyebrow, String backHint) {
            super(a);
            this.a = a;
            k = scale(a);
            this.eyebrow = eyebrow;
            this.backHint = backHint;
            setBackgroundColor(0xBD0C0B0F);
            setClickable(true); // nothing behind it gets touched
            card = new LinearLayout(a);
            card.setOrientation(LinearLayout.VERTICAL);
            card.setBackground(round(Look.CARD, 36 * k));
            card.setPadding(px(56), px(48), px(56), px(48));
            addView(card, new LayoutParams(px(1400), LayoutParams.WRAP_CONTENT, Gravity.CENTER));

            LinearLayout head = new LinearLayout(a);
            head.setGravity(Gravity.BOTTOM);
            LinearLayout names = new LinearLayout(a);
            names.setOrientation(LinearLayout.VERTICAL);
            eyebrowView = text(a, k, eyebrow.toUpperCase(java.util.Locale.getDefault()), 20, EYEBROW, true);
            eyebrowView.setLetterSpacing(0.15f);
            names.addView(eyebrowView);
            TextView t = text(a, k, title, 56, TEXT, true);
            t.setPadding(0, px(10), 0, 0);
            t.setSingleLine(true);
            t.setEllipsize(android.text.TextUtils.TruncateAt.END);
            names.addView(t);
            head.addView(names, new LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1));
            backView = text(a, k, backHint, 20, MUTED, false);
            head.addView(backView);
            card.addView(head);

            middle = new LinearLayout(a);
            middle.setOrientation(LinearLayout.VERTICAL);
            LinearLayout.LayoutParams ml = new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
            ml.topMargin = px(36);
            card.addView(middle, ml);
            tiles = new LinearLayout(a);
            middle.addView(tiles, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, px(180)));

            bottom = new LinearLayout(a);
            bottom.setGravity(Gravity.CENTER_VERTICAL);
            statusView = text(a, k, "", 18, DIM, false);
            bottom.addView(statusView, new LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1));
            LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, px(76));
            bl.topMargin = px(36);
            card.addView(bottom, bl);
        }

        private int px(float v) { return Math.round(v * k); }

        /** A big tile; the first one added gets focus when the menu opens. */
        GameMenu tile(String label, String note, String icon, Runnable onPress) {
            LinearLayout t = new LinearLayout(a);
            t.setOrientation(LinearLayout.VERTICAL);
            t.setPadding(px(30), px(28), px(30), px(24));
            GradientDrawable on = round(Ui.ACCENT, 26 * k);
            on.setStroke(px(5), Color.WHITE);
            StateListDrawable s = new StateListDrawable();
            s.addState(new int[]{android.R.attr.state_focused}, on);
            s.addState(new int[0], round(Look.CARD, 26 * k));
            t.setBackground(s);
            t.setFocusable(true);
            t.setClickable(true);
            t.setOnClickListener(v -> onPress.run());
            Drawable d = Icons.line(icon, TEXT, 1.8f);
            d.setBounds(0, 0, px(44), px(44));
            TextView ic = new TextView(a);
            ic.setCompoundDrawables(d, null, null, null);
            t.addView(ic, new LinearLayout.LayoutParams(px(44), 0, 1));
            t.addView(text(a, k, label, 26, TEXT, true));
            TextView n = text(a, k, note == null ? "" : note, 17, SOFT, false);
            n.setPadding(0, px(6), 0, 0);
            n.setSingleLine(true);
            n.setEllipsize(android.text.TextUtils.TruncateAt.END);
            t.addView(n);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, LayoutParams.MATCH_PARENT, 1);
            if (tiles.getChildCount() > 0) lp.leftMargin = px(18);
            tiles.addView(t, lp);
            if (firstTile == null) firstTile = t;
            return this;
        }

        /** A pill; returns its text view so the caller can update the label (Volume: 75%...). */
        TextView pill(String label, Runnable onPress) {
            TextView b = StreamScreens.pill(a, k, label, false, onPress);
            b.setTextSize(TypedValue.COMPLEX_UNIT_PX, 21 * k);
            b.setPadding(px(28), 0, px(28), 0);
            b.setSingleLine(true);
            // as many as fit on a line (1288 design px inside the card), then the next line; room for a longer
            // label later (Volume: 100%, "(next game)")
            float w = b.getPaint().measureText(label) + px(56) + px(14) + px(40);
            if (pillRow == null || pillRowUsed + w > px(1288)) {
                pillRow = new LinearLayout(a);
                LinearLayout.LayoutParams rl = new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, px(68));
                rl.topMargin = px(middle.getChildCount() == 1 ? 36 : 14);
                middle.addView(pillRow, rl);
                pillRowUsed = 0;
            }
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.MATCH_PARENT);
            if (pillRow.getChildCount() > 0) lp.leftMargin = px(14);
            pillRow.addView(b, lp);
            pillRowUsed += w;
            return b;
        }

        GameMenu status(String s) { statusView.setText(s); return this; }

        /** Quit without saving (outline) and Save and quit (white). */
        GameMenu quitButtons(Runnable quit, Runnable saveQuit) {
            TextView q = text(a, k, "Quit without saving", 22, SOFT, true);
            q.setGravity(Gravity.CENTER);
            q.setPadding(px(32), 0, px(32), 0);
            GradientDrawable off = round(Color.TRANSPARENT, 38 * k);
            off.setStroke(px(2), Look.KEY);
            GradientDrawable on = round(Color.TRANSPARENT, 38 * k);
            on.setStroke(px(5), Color.WHITE);
            q.setBackground(states(on, off));
            q.setFocusable(true);
            q.setClickable(true);
            q.setOnClickListener(v -> quit.run());
            bottom.addView(q, new LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.MATCH_PARENT));
            TextView sq = text(a, k, "Save and quit", 22, Look.PAGE_DARK_TEXT, true);
            sq.setGravity(Gravity.CENTER);
            sq.setPadding(px(36), 0, px(36), 0);
            GradientDrawable w = round(TEXT, 38 * k);
            GradientDrawable wf = round(TEXT, 38 * k);
            wf.setStroke(px(5), Ui.ACCENT);
            sq.setBackground(states(wf, w));
            sq.setFocusable(true);
            sq.setClickable(true);
            sq.setOnClickListener(v -> saveQuit.run());
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.MATCH_PARENT);
            lp.leftMargin = px(16);
            bottom.addView(sq, lp);
            return this;
        }

        /** For someone who joined another player's game: one "Leave session" button (the host keeps playing). */
        GameMenu leaveButton(Runnable leave) {
            TextView q = text(a, k, "Leave session", 22, Look.PAGE_DARK_TEXT, true);
            q.setGravity(Gravity.CENTER);
            q.setPadding(px(36), 0, px(36), 0);
            GradientDrawable w = round(TEXT, 38 * k), wf = round(TEXT, 38 * k);
            wf.setStroke(px(5), Ui.ACCENT);
            q.setBackground(states(wf, w));
            q.setFocusable(true);
            q.setClickable(true);
            q.setOnClickListener(v -> leave.run());
            bottom.addView(q, new LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.MATCH_PARENT));
            return this;
        }

        private static StateListDrawable states(Drawable focused, Drawable normal) {
            StateListDrawable s = new StateListDrawable();
            s.addState(new int[]{android.R.attr.state_focused}, focused);
            s.addState(new int[0], normal);
            return s;
        }

        void focusFirst() { if (firstTile != null) firstTile.requestFocus(); }

        /** Replaces tiles and pills with a sub-view (disc list, invites); Back returns. */
        void showSub(String subEyebrow, View content) {
            if (sub != null) middle.removeView(sub);
            sub = content;
            for (int i = 0; i < middle.getChildCount(); i++) middle.getChildAt(i).setVisibility(GONE);
            middle.addView(content);
            bottom.setVisibility(GONE);
            eyebrowView.setText(subEyebrow.toUpperCase(java.util.Locale.getDefault()));
            backView.setText("B or Back: back to the menu");
            content.requestFocus();
        }

        /** Back: leaves a sub-view if one is open (true), else false (the caller closes the menu). */
        boolean back() {
            if (sub == null) return false;
            middle.removeView(sub);
            sub = null;
            for (int i = 0; i < middle.getChildCount(); i++) middle.getChildAt(i).setVisibility(VISIBLE);
            bottom.setVisibility(VISIBLE);
            eyebrowView.setText(eyebrow.toUpperCase(java.util.Locale.getDefault()));
            backView.setText(backHint);
            focusFirst();
            return true;
        }

        void close() {
            ViewGroup p = (ViewGroup) getParent();
            if (p != null) p.removeView(this);
            if (onClose != null) onClose.run();
        }

        /** A row of pill buttons for a sub-view (e.g. one per disc). */
        LinearLayout choiceRow(String[] labels, Runnable[] actions) {
            LinearLayout col = new LinearLayout(a);
            col.setOrientation(LinearLayout.VERTICAL);
            for (int i = 0; i < labels.length; i++) {
                TextView b = StreamScreens.pill(a, k, labels[i], false, actions[i]);
                b.setGravity(Gravity.CENTER_VERTICAL | Gravity.START);
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, px(76));
                if (i > 0) lp.topMargin = px(14);
                col.addView(b, lp);
            }
            col.setFocusable(false);
            return col;
        }

        /** Lines of text (who is in the party, its last chat lines) above a sub-view's buttons. */
        LinearLayout withLines(String[] lines, View below) {
            LinearLayout col = new LinearLayout(a);
            col.setOrientation(LinearLayout.VERTICAL);
            LinearLayout box = new LinearLayout(a);
            box.setOrientation(LinearLayout.VERTICAL);
            box.setPadding(px(28), px(20), px(28), px(20));
            box.setBackground(round(Look.CARD, 26 * k));
            for (int i = 0; i < lines.length; i++) {
                TextView l = text(a, k, lines[i], i == 0 ? 22 : 19, i == 0 ? TEXT : SOFT, i == 0);
                l.setSingleLine(true);
                l.setEllipsize(android.text.TextUtils.TruncateAt.END);
                if (i > 0) l.setPadding(0, px(8), 0, 0);
                box.addView(l);
            }
            col.addView(box);
            LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
            bl.topMargin = px(18);
            col.addView(below, bl);
            return col;
        }

        /** Invite QR codes side by side (player / viewer) with a line under each. */
        LinearLayout qrRow(Bitmap[] codes, String[] titles, String[] lines) {
            LinearLayout row = new LinearLayout(a);
            row.setGravity(Gravity.CENTER_HORIZONTAL);
            for (int i = 0; i < codes.length; i++) {
                LinearLayout col = new LinearLayout(a);
                col.setOrientation(LinearLayout.VERTICAL);
                col.setGravity(Gravity.CENTER_HORIZONTAL);
                col.setPadding(px(30), px(24), px(30), px(24));
                col.setBackground(round(Look.CARD, 26 * k));
                ImageView q = new ImageView(a);
                q.setImageBitmap(codes[i]);
                q.setBackground(round(Color.WHITE, 16 * k));
                q.setPadding(px(14), px(14), px(14), px(14));
                col.addView(q, new LinearLayout.LayoutParams(px(300), px(300)));
                TextView tt = text(a, k, titles[i], 26, TEXT, true);
                tt.setPadding(0, px(18), 0, px(6));
                col.addView(tt);
                TextView l = text(a, k, lines[i], 18, MUTED, false);
                l.setGravity(Gravity.CENTER_HORIZONTAL);
                col.addView(l, new LinearLayout.LayoutParams(px(380), LayoutParams.WRAP_CONTENT));
                col.setFocusable(true);
                col.setForeground(ring(k, 26 * k));
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
                if (i > 0) lp.leftMargin = px(36);
                row.addView(col, lp);
            }
            return row;
        }
    }

    /**
     * Stream stats over the game (board "Stream · Stats overlay"): simple = one pill (quality dot, fps, sound
     * delay, Mbps, connection word); detailed = a panel with Picture / Game / Sound / Network rows.
     */
    static final class StatsOverlay extends LinearLayout {
        private final float k;
        private int level = -1;
        private final View dot;
        private final TextView line, heading;
        private final LinearLayout head, rows;
        private final TextView[] values = new TextView[4], subs = new TextView[4];

        StatsOverlay(Activity a) {
            super(a);
            k = scale(a);
            setOrientation(VERTICAL);
            head = new LinearLayout(a);
            head.setGravity(Gravity.CENTER_VERTICAL);
            dot = new View(a);
            head.addView(dot, new LayoutParams(px(14), px(14)));
            line = text(a, k, "", 20, TEXT, false);
            heading = text(a, k, "", 24, TEXT, true);
            LayoutParams lp = new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
            lp.leftMargin = px(14);
            head.addView(line, lp);
            head.addView(heading, new LayoutParams(lp));
            addView(head);
            rows = new LinearLayout(a);
            rows.setOrientation(VERTICAL);
            String[] keys = { "PICTURE", "GAME", "SOUND", "NETWORK" };
            for (int i = 0; i < 4; i++) {
                LinearLayout r = new LinearLayout(a);
                TextView kv = text(a, k, keys[i], 15, EYEBROW, true);
                kv.setLetterSpacing(0.07f);
                kv.setPadding(0, px(3), 0, 0);
                r.addView(kv, new LayoutParams(px(126), LayoutParams.WRAP_CONTENT));
                LinearLayout col = new LinearLayout(a);
                col.setOrientation(VERTICAL);
                values[i] = text(a, k, "", 19, TEXT, false);
                subs[i] = text(a, k, "", 16, DIM, false);
                col.addView(values[i]);
                LayoutParams sl = new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
                sl.topMargin = px(4);
                col.addView(subs[i], sl);
                r.addView(col);
                LayoutParams rl = new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
                rl.topMargin = px(16);
                rows.addView(r, rl);
            }
            addView(rows);
            setLevel(0);
        }

        private int px(float v) { return Math.round(v * k); }

        /** 0 off, 1 simple, 2 detailed. */
        void setLevel(int l) {
            if (l == level) return;
            level = l;
            setVisibility(l == 0 ? GONE : VISIBLE);
            boolean detailed = l == 2;
            line.setVisibility(detailed ? GONE : VISIBLE);
            heading.setVisibility(detailed ? VISIBLE : GONE);
            rows.setVisibility(detailed ? VISIBLE : GONE);
            if (detailed) {
                setBackground(round(0xD60C0B0F, 26 * k));
                setPadding(px(28), px(24), px(28), px(24));
                setMinimumWidth(px(560));
                head.setMinimumHeight(0);
            } else {
                setBackground(round(0xC70C0B0F, 26 * k));
                setPadding(px(22), 0, px(22), 0);
                setMinimumWidth(0);
                head.setMinimumHeight(px(52));
            }
        }

        int level() { return level; }

        /** quality: 0 good, 1 uneven, 2 poor. detail = {value, sub} for Picture, Game, Sound, Network. */
        void show(int quality, String simple, String[][] detail) {
            dot.setBackground(round(quality == 0 ? OK : quality == 1 ? Look.AMBER : Look.RED, 7 * k));
            if (level == 1) {
                line.setText(simple + "  ·  " + (quality == 0 ? "Connection good" : quality == 1 ? "Connection uneven" : "Connection poor"));
            } else if (level == 2) {
                heading.setText("Stream " + (quality == 0 ? "running well" : quality == 1 ? "a little uneven" : "struggling"));
                for (int i = 0; i < 4 && i < detail.length; i++) {
                    values[i].setText(detail[i][0]);
                    subs[i].setText(detail[i][1]);
                }
            }
        }
    }

    /** "Today, 4:10 PM", "Last night, 11:46 PM", "Yesterday, 2:32 PM", "Nov 28, 9:15 PM". */
    static String when(long t) {
        if (t <= 0) return "";
        java.util.Calendar now = java.util.Calendar.getInstance(), c = java.util.Calendar.getInstance();
        c.setTimeInMillis(t);
        String time = new java.text.SimpleDateFormat("h:mm a", java.util.Locale.getDefault()).format(c.getTime());
        int days = (int) ((startOfDay(now) - startOfDay(c)) / 86_400_000L);
        if (days == 0) return "Today, " + time;
        if (days == 1) return (c.get(java.util.Calendar.HOUR_OF_DAY) >= 18 && now.get(java.util.Calendar.HOUR_OF_DAY) < 12
                ? "Last night, " : "Yesterday, ") + time;
        return new java.text.SimpleDateFormat("MMM d, h:mm a", java.util.Locale.getDefault()).format(c.getTime());
    }

    private static long startOfDay(java.util.Calendar c) {
        java.util.Calendar d = (java.util.Calendar) c.clone();
        d.set(java.util.Calendar.HOUR_OF_DAY, 0);
        d.set(java.util.Calendar.MINUTE, 0);
        d.set(java.util.Calendar.SECOND, 0);
        d.set(java.util.Calendar.MILLISECOND, 0);
        return d.getTimeInMillis();
    }

    /** RomM's UTC times ("2026-11-29T23:46:26+00:00" or without zone) to ms; 0 when unreadable. */
    static long isoTime(String iso) {
        if (iso == null || iso.length() < 19) return 0;
        try {
            java.text.SimpleDateFormat f = new java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", java.util.Locale.ROOT);
            f.setTimeZone(java.util.TimeZone.getTimeZone("UTC"));
            return f.parse(iso.substring(0, 19)).getTime();
        } catch (Exception e) {
            return 0;
        }
    }
}
