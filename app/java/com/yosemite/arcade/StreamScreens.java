package com.yosemite.arcade;

import android.animation.ObjectAnimator;
import android.animation.ValueAnimator;
import android.app.Activity;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.ClipDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.os.Build;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.animation.LinearInterpolator;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

/**
 * The native player's screens around the picture (canvas "Yosemite Arcade redesign review"): Launch (board Loading:
 * the steps while the server starts the game; board Problem: what went wrong, with buttons), ResumePicker
 * (board Picker: where to start, only when there is a real choice) and StatsOverlay (board Playing).
 * Sizes are the boards' 1920 x 1080 design pixels, scaled to the screen. The game menu is PlayMenu.
 */
final class StreamScreens {
    // the redesign's palette (Look)
    static final int BG = Look.PAGE, CARD = Look.CARD, KEY = Look.KEY, TEXT = Look.TEXT,
            SOFT = Look.SOFT, MUTED = Look.MUTED, DIM = Look.DIM, OK = Look.GREEN; // (the accent family is read from Look where it is used: it follows the setting)
    // the boards' dark purple surfaces over the blurred art
    private static final int STEPS_CARD = 0xE6170B26, PROBLEM_CARD = 0xF2150C22, CHIP_BG = 0xCC23143A,
            PILL_BG = 0xD1120420, PICK_CARD = 0xFF1A1026, BAR_TRACK = 0xFF2A1F3A, STAT_KEY = 0xFFB7A8D1;

    private StreamScreens() { }

    // ---- shared helpers -------------------------------------------------------------------------

    static float scale(Activity a) { return Look.k(a); }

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

    static void blur(ImageView v, float k) {
        if (Build.VERSION.SDK_INT >= 31) {
            v.setRenderEffect(android.graphics.RenderEffect.createBlurEffect(60 * k, 60 * k, android.graphics.Shader.TileMode.CLAMP));
        }
    }

    /** The hints bar of these screens: Look.HINTS_H high (LibraryUi.hints), fading into the page from above. */
    static View hintsBar(LibraryUi ui, String... pairs) {
        View bar = ui.hints(pairs);
        GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, new int[]{0x000C0B0F, 0xE00C0B0F, 0xF20C0B0F});
        bar.setBackground(g);
        return bar;
    }

    /** A card with the amber stripe down its left edge (the Problem card, the picker's warning card). */
    static Drawable stripeCard(Activity a, int fill, float radius) {
        GradientDrawable stripe = Look.round(a, Look.AMBER, radius);
        GradientDrawable body = Look.round(a, fill, radius);
        LayerDrawable l = new LayerDrawable(new Drawable[]{stripe, body});
        l.setLayerInset(1, Look.px(a, 6), 0, 0, 0);
        return l;
    }

    /** False when the system's animations are off (developer options, accessibility): nothing loops then. */
    static boolean moves(Activity a) {
        try {
            return android.provider.Settings.Global.getFloat(a.getContentResolver(), android.provider.Settings.Global.ANIMATOR_DURATION_SCALE, 1f) > 0;
        } catch (Exception e) { return true; }
    }

    /** The running step's ring: a faint circle and a short bright arc. The view it is on turns (Launch.motion). */
    private static final class Ring extends Drawable {
        private final Paint track = new Paint(Paint.ANTI_ALIAS_FLAG), arc = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF box = new RectF();

        Ring(float stroke) {
            for (Paint p : new Paint[]{track, arc}) { p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(stroke); }
            arc.setStrokeCap(Paint.Cap.ROUND);
            track.setColor(Look.ACCENT & 0x00FFFFFF | 0x47000000); // the accent at about 28 %
            arc.setColor(Look.LAVENDER);                           // the accent's light tint (follows the accent setting)
        }

        @Override public void draw(Canvas c) {
            float h = track.getStrokeWidth() / 2;
            box.set(getBounds());
            box.inset(h, h);
            c.drawOval(box, track);
            c.drawArc(box, -90, 110, false, arc);
        }

        @Override public void setAlpha(int alpha) { track.setAlpha(alpha * 0x47 / 255); arc.setAlpha(alpha); }
        @Override public void setColorFilter(ColorFilter cf) { track.setColorFilter(cf); arc.setColorFilter(cf); }
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }

    // ---- Launch ---------------------------------------------------------------------------------

    /**
     * Loading steps while the server starts the game (board Loading); or a problem with buttons (board Problem). Not
     * final: tests/unit/StartRig stands in for it to read what the start shows.
     */
    static class Launch extends FrameLayout {
        private final Activity a;
        private final LibraryUi ui;
        private final float k;
        private final ImageView backdrop, cover, pCover;
        private final TextView chip1, chip2, title, sub, statusText, pEyebrow, pTitle;
        private final View loading, problemView, statusPill, loadHints, problemHints;
        private final LinearLayout stepList, problemCard;
        private final Drawable barFill;
        // by finger: what moves when the screen turns (arrange)
        private final View coverBox, col, stepsCard, pBox, pCol;
        private LinearLayout problemRow;
        private int[] buttonW = new int[0]; // the problem buttons' own widths (a stacked row upright stretches them)
        private int laidW;          // the design width the pages were last arranged for (0: as built, sideways)
        private boolean narrow;     // arranged for a phone held upright
        private String[] labels = new String[0];
        private final List<long[]> times = new ArrayList<>(); // per step: started, ended
        private int current = -1;
        private long firstAt;
        private boolean problem;
        private String console = "", where = "";
        // the running step's motion: its ring turns, its note counts its own seconds (motion, tick)
        private final boolean moves;
        private boolean winShown = true;
        private View ring;
        private TextView nowNote;
        private ObjectAnimator spin;
        // the line under the steps: a light travelling along it while a step runs; the fill glides to each step
        private final View barBox, shimmer;
        private ValueAnimator sweep, glide;
        // a line under the steps once one has run LONG_WAIT ms (null: none, e.g. once the game runs). The last step
        // ("Starting the game") ends by itself 15 s after the first picture (connected time; StreamActivity.waitForGame shows the game
        // then), so there it comes after LAST_WAIT: seen on a Fire TV, a Switch game spent all 15 s there.
        static final long LONG_WAIT = 15_000, LAST_WAIT = 6_000;
        private final TextView longNote;
        private String longWait;

        Launch(Activity a) {
            super(a);
            final FrameLayout coverBox, pBox;
            final LinearLayout col, steps, pCol;
            this.a = a;
            ui = new LibraryUi(a);
            k = scale(a);
            moves = moves(a);
            setBackgroundColor(BG);
            setClickable(true);
            backdrop = new ImageView(a);
            backdrop.setScaleType(ImageView.ScaleType.CENTER_CROP);
            backdrop.setAlpha(Build.VERSION.SDK_INT >= 31 ? .25f : .12f); // unblurred art (older Android) stays fainter
            blur(backdrop, k);
            addView(backdrop, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));

            // ---- loading
            FrameLayout load = new FrameLayout(a);
            loading = load;
            addView(load, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
            LinearLayout pill = new LinearLayout(a);
            pill.setGravity(Gravity.CENTER_VERTICAL);
            pill.setPadding(px(24), 0, px(24), 0);
            pill.setBackground(round(PILL_BG, px(30)));
            View dot = new View(a);
            dot.setBackground(Look.oval(Look.AMBER));
            pill.addView(dot, new LinearLayout.LayoutParams(px(12), px(12)));
            statusText = ui.text("", 21, TEXT, 400);
            LinearLayout.LayoutParams stl = LibraryUi.wrap();
            stl.leftMargin = px(12);
            pill.addView(statusText, stl);
            statusPill = pill;
            load.addView(pill, at(LayoutParams.WRAP_CONTENT, px(62), 96, Look.safeY(a, 40))); // (a TV: inside its safe area)

            coverBox = new FrameLayout(a);
            this.coverBox = coverBox;
            coverBox.setBackground(round(CARD, px(18)));
            coverBox.setOutlineProvider(ui.outline(18));
            coverBox.setClipToOutline(true);
            coverBox.setElevation(px(24));
            cover = new ImageView(a);
            cover.setScaleType(ImageView.ScaleType.CENTER_CROP);
            coverBox.addView(cover, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
            load.addView(coverBox, at(px(300), px(420), 96, 196));

            col = new LinearLayout(a);
            this.col = col;
            col.setOrientation(LinearLayout.VERTICAL);
            load.addView(col, at(px(Device.tv(a) ? 1920 - Look.SAFE_X - 444 : 1400), LayoutParams.WRAP_CONTENT, 444, 150));
            LinearLayout chips = new LinearLayout(a);
            chip1 = chip();
            chip2 = chip();
            chips.addView(chip1, new LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, px(52)));
            LinearLayout.LayoutParams c2 = new LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, px(52));
            c2.leftMargin = px(14);
            chips.addView(chip2, c2);
            col.addView(chips);
            title = ui.text("", 64, TEXT, 700);
            title.setMaxLines(2);
            title.setEllipsize(TextUtils.TruncateAt.END);
            title.setPadding(0, px(18), 0, 0);
            col.addView(title);
            sub = ui.text("", 22, MUTED, 400);
            sub.setPadding(0, px(14), 0, 0);
            col.addView(sub);
            // under the title, above the steps: the game's own description from RomM, to read while it starts (setAbout)
            about = ui.text("", 20, MUTED, 400);
            Look.lineHeight(about, 1.45f);
            about.setMaxLines(3);
            about.setEllipsize(TextUtils.TruncateAt.END);
            about.setVisibility(GONE);
            LinearLayout.LayoutParams abl = new LinearLayout.LayoutParams(px(820), LayoutParams.WRAP_CONTENT);
            abl.topMargin = px(16);
            col.addView(about, abl);
            steps = new LinearLayout(a);
            stepsCard = steps;
            steps.setOrientation(LinearLayout.VERTICAL);
            steps.setBackground(round(STEPS_CARD, px(24)));
            steps.setPadding(px(32), px(22), px(32), px(28));
            stepList = new LinearLayout(a);
            stepList.setOrientation(LinearLayout.VERTICAL);
            steps.addView(stepList);
            GradientDrawable track = round(BAR_TRACK, px(4)), fill = round(Look.ACCENT, px(4));
            barFill = new LayerDrawable(new Drawable[]{track, new ClipDrawable(fill, Gravity.START, ClipDrawable.HORIZONTAL)});
            // the line, and a soft light that travels along it while a step runs (motion), clipped to its round ends
            FrameLayout barBox = new FrameLayout(a);
            barBox.setOutlineProvider(ui.outline(4));
            barBox.setClipToOutline(true);
            View bar = new View(a);
            bar.setBackground(barFill);
            barBox.addView(bar, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
            shimmer = new View(a);
            shimmer.setBackground(new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
                    new int[]{0x00FFFFFF, 0x66FFFFFF, 0x00FFFFFF}));
            shimmer.setVisibility(INVISIBLE);
            barBox.addView(shimmer, new LayoutParams(px(220), LayoutParams.MATCH_PARENT));
            this.barBox = barBox;
            LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, px(8));
            bp.topMargin = px(18);
            steps.addView(barBox, bp);
            // under the line, once a step has taken long: what is known about the wait (longWait)
            longNote = ui.text("", 20, MUTED, 400);
            Look.lineHeight(longNote, 1.4f);
            longNote.setVisibility(GONE);
            LinearLayout.LayoutParams lnp = new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
            lnp.topMargin = px(18);
            steps.addView(longNote, lnp);
            LinearLayout.LayoutParams sl = new LinearLayout.LayoutParams(px(820), LayoutParams.WRAP_CONTENT);
            sl.topMargin = px(36);
            col.addView(steps, sl);

            // (no "Hold Select · Game menu" here: the game menu opens once the game runs)
            loadHints = hintsBar(ui, "Back", "Cancel, nothing saved");
            load.addView(loadHints, new LayoutParams(LayoutParams.MATCH_PARENT, px(Look.HINTS_H), Gravity.BOTTOM));

            // ---- problem
            FrameLayout prob = new FrameLayout(a);
            problemView = prob;
            prob.setVisibility(GONE);
            addView(prob, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
            pBox = new FrameLayout(a);
            this.pBox = pBox;
            pBox.setBackground(round(CARD, px(16)));
            pBox.setOutlineProvider(ui.outline(16));
            pBox.setClipToOutline(true);
            pBox.setElevation(px(24));
            pCover = new ImageView(a);
            pCover.setScaleType(ImageView.ScaleType.CENTER_CROP);
            pBox.addView(pCover, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
            prob.addView(pBox, at(px(260), px(364), 96, 120));
            pCol = new LinearLayout(a);
            this.pCol = pCol;
            pCol.setOrientation(LinearLayout.VERTICAL);
            pCol.setClipChildren(false);
            pCol.setClipToPadding(false);
            prob.addView(pCol, at(px(1420), LayoutParams.WRAP_CONTENT, 404, 120));
            pEyebrow = ui.text("", 18, Look.LAVENDER, 700);
            Look.caps(pEyebrow, .14f);
            pCol.addView(pEyebrow);
            pTitle = ui.text("", 60, TEXT, 700);
            pTitle.setMaxLines(2);
            pTitle.setEllipsize(TextUtils.TruncateAt.END);
            pTitle.setPadding(0, px(12), 0, 0);
            pCol.addView(pTitle);
            problemCard = new LinearLayout(a);
            problemCard.setOrientation(LinearLayout.VERTICAL);
            problemCard.setClipChildren(false);
            problemCard.setClipToPadding(false);
            problemCard.setBackground(stripeCard(a, PROBLEM_CARD, 24));
            problemCard.setPadding(px(46), px(36), px(40), px(36));
            LinearLayout.LayoutParams pl = new LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
            pl.topMargin = px(40);
            pCol.addView(problemCard, pl);
            problemHints = hintsBar(ui, "OK", "Choose", "Back", "Back");
            prob.addView(problemHints, new LayoutParams(LayoutParams.MATCH_PARENT, px(Look.HINTS_H), Gravity.BOTTOM));
        }

        private int px(float v) { return Math.round(v * k); }

        private LayoutParams at(int w, int h, float x, float y) {
            LayoutParams lp = new LayoutParams(w, h, Gravity.TOP | Gravity.START);
            lp.leftMargin = px(x);
            lp.topMargin = px(y);
            return lp;
        }

        private TextView chip() {
            TextView t = ui.text("", 20, TEXT, 400);
            t.setGravity(Gravity.CENTER_VERTICAL);
            t.setSingleLine(true);
            t.setPadding(px(22), 0, px(22), 0);
            t.setBackground(round(CHIP_BG, px(26)));
            t.setVisibility(GONE);
            return t;
        }

        private TextView about;

        /** The game's description (RomM's summary), shown under the title while it starts; null or empty: none. */
        void setAbout(String text) {
            String t = text == null ? "" : text.replaceAll("\\s+", " ").trim();
            about.setText(t);
            about.setVisibility(t.isEmpty() ? GONE : VISIBLE);
        }

        private String gameName = "";

        void setGame(String name, String chipA, String chipB, String subline) {
            gameName = name == null ? "" : name;
            title.setText(name);
            pTitle.setText(name);
            chip1.setText(chipA == null ? "" : chipA);
            chip1.setVisibility(chipA == null || chipA.isEmpty() ? GONE : VISIBLE);
            chip2.setText(chipB == null ? "" : chipB);
            chip2.setVisibility(chipB == null || chipB.isEmpty() ? GONE : VISIBLE);
            console = chipA == null ? "" : chipA;
            int s = chipB == null ? -1 : chipB.indexOf("streamed from");
            where = s >= 0 ? chipB.substring(s) : chipB == null ? "" : chipB;
            String eb = console + (console.isEmpty() || where.isEmpty() ? "" : " · ") + where;
            pEyebrow.setText(eb);
            pEyebrow.setVisibility(eb.isEmpty() ? GONE : VISIBLE);
            setSub(subline);
        }

        void setSub(String s) { sub.setText(s == null ? "" : s); sub.setVisibility(s == null || s.isEmpty() ? GONE : VISIBLE); }

        /**
         * The game's box art, once it was asked for (after setGame): null when it has none or it couldn't be loaded,
         * and the stand-in shows (CoverStandIn, slug: the game's console, or ""). Until then the box stays plain.
         */
        void setCover(Bitmap b, String slug) {
            if (b == null) {
                cover.setImageDrawable(CoverStandIn.of(a, gameName, slug, console));
                pCover.setImageDrawable(CoverStandIn.of(a, gameName, slug, console));
                return;
            }
            cover.setImageBitmap(Library.whole(b, px(300), px(420)));
            pCover.setImageBitmap(Library.whole(b, px(260), px(364)));
            backdrop.setImageBitmap(b);
        }

        void setSteps(String... names) {
            labels = names;
            times.clear();
            for (int i = 0; i < names.length; i++) times.add(new long[]{0, 0});
            current = -1;
            firstAt = 0;
            askedAt = 0;
            lastNote = null;
            noteSaysWhy = false;
            longWait(null);
            render();
        }

        /**
         * What to say under the steps once one has run long (LONG_WAIT, LAST_WAIT; shown from then until this start is over); null
         * takes it away (the game runs, or the start isn't one this applies to).
         */
        void longWait(String text) {
            longWait = text;
            longNote.setText(text == null ? "" : text);
            if (text == null) longNote.setVisibility(GONE);
        }

        /**
         * The start waits on the player (a question over the steps): the long-wait note goes (it speaks of the
         * server), and the step's seconds start over when it goes on (step).
         */
        void asking() {
            if (askedAt == 0) askedAt = System.currentTimeMillis();
            asking = true;
            longWait(null);
        }

        private boolean asking;
        // when a question or a problem screen ("Your other game is running") came up: the time the player spends on
        // it isn't the start's, so the pill's total skips it when a step goes on (0: none up)
        private long askedAt;

        /**
         * Step i is under way (earlier ones are done); note: a line beside it (null: none for a new step, the same one
         * for the step already under way). Asked again with nothing new (the room's wait does, twice a second), it
         * draws nothing again, so the ring keeps turning smoothly. A step run again (an earlier one than the running
         * one: a reconnect, a drop before the picture; or the same one after a question or a problem) counts its
         * seconds, and the later steps theirs, from now, not from the first time round. So does a step whose wait
         * with its own reason (stepWaits) ends with the step still under way (waitEnds).
         */
        void step(int i, String note) { step(i, note, false); }

        private void step(int i, String note, boolean waits) {
            boolean waitOver = waitEnds(noteSaysWhy, i == current, waits, note);
            if (i != current || note != null) noteSaysWhy = false;
            long now = System.currentTimeMillis();
            if (firstAt == 0) firstAt = now;
            else if (askedAt > 0) firstAt = Math.min(now, firstAt + (now - askedAt)); // (not "Reserving · 12 s" right after the answer)
            askedAt = 0;
            if (waitOver && i < times.size()) times.get(i)[0] = now; // what it waited for is over: the step starts now
            boolean again = i >= 0 && (i < current || i == current && (problem || asking));
            asking = false;
            if (again) {
                for (int j = i; j < times.size(); j++) { times.get(j)[0] = 0; times.get(j)[1] = 0; }
                if (i < times.size()) times.get(i)[0] = now;
                longNote.setVisibility(GONE); // (back once this run of the step is long)
            }
            boolean fresh = problem || again || i != current || note != null && !note.equals(lastNote);
            if (i != current) {
                for (int j = 0; j < Math.min(i, times.size()); j++) {
                    if (times.get(j)[0] == 0) times.get(j)[0] = now;
                    if (times.get(j)[1] == 0) times.get(j)[1] = now;
                }
                if (i < times.size() && times.get(i)[0] == 0) times.get(i)[0] = now;
                current = i;
                lastNote = note; // (an earlier step's note never stays beside the next one)
            } else if (note != null) lastNote = note;
            if (problem) {
                problem = false;
                problemView.setVisibility(GONE);
                loading.setVisibility(VISIBLE);
            }
            if (fresh) render();
            removeCallbacks(tick);
            post(tick);
        }

        /**
         * Step i waits for a reason its note names ("Closing <game>", "Waiting for the console to free up"): the
         * long-wait line ("Still waiting for <server>. Some games take longer to start.") stays away while it does, as
         * it would only say the same thing less well. Until the step changes or gets another note.
         */
        void stepWaits(int i, String note) {
            step(i, note, true);
            noteSaysWhy = true;
            if (longNote.getVisibility() == VISIBLE) longNote.setVisibility(GONE);
        }

        private boolean noteSaysWhy;

        /**
         * Does the step's clock start over? Yes when a wait with its own reason ("Closing <game>") ends with a new
         * note on the same step: the seconds it waited were not the server being slow, so the "Still waiting for
         * <server>" line counts its LONG_WAIT from here, not from when the wait began. Not for the wait's own
         * repeats (waits), nor a step asked again with nothing new (note null).
         */
        static boolean waitEnds(boolean noteSaysWhy, boolean sameStep, boolean waits, String note) {
            return noteSaysWhy && sameStep && !waits && note != null;
        }

        /**
         * Does the long-wait line show now? It has words, the step under way doesn't say why it waits itself, and that
         * step has run LONG_WAIT (the last step LAST_WAIT). ranMs: how long the step has run (-1: not started).
         */
        static boolean showLongWait(boolean hasText, boolean noteSaysWhy, boolean lastStep, long ranMs) {
            return hasText && !noteSaysWhy && ranMs >= 0 && ranMs >= (lastStep ? LAST_WAIT : LONG_WAIT);
        }

        /** Rename a step (e.g. "Unpacking the game" once the server says so). */
        void rename(int i, String label) {
            if (i < labels.length) { labels[i] = label; render(); }
        }

        private String lastNote;

        /**
         * "Connecting · 2.3 s": the step under way in a word, and the time since the first step. The running step's
         * own note counts its seconds too (nowText).
         */
        private final Runnable tick = new Runnable() {
            @Override public void run() {
                if (problem || getVisibility() != VISIBLE || current < 0 || current >= labels.length) return;
                String w = labels[current];
                int sp = w.indexOf(' ');
                String word = sp > 0 ? w.substring(0, sp) : w;
                statusText.setText(String.format(java.util.Locale.ROOT, "%s · %.1f s", word, (System.currentTimeMillis() - firstAt) / 1000.0));
                if (nowNote != null) {
                    String n = nowText();
                    if (!n.equals(nowNote.getText().toString())) nowNote.setText(n); // (once a second)
                }
                long ran = current < times.size() && times.get(current)[0] > 0 ? System.currentTimeMillis() - times.get(current)[0] : -1;
                if (longNote.getVisibility() == VISIBLE) {
                    if (noteSaysWhy) longNote.setVisibility(GONE); // the step's own note says why it waits
                } else if (showLongWait(longWait != null, noteSaysWhy, current == labels.length - 1, ran)) {
                    longNote.setVisibility(VISIBLE);
                }
                postDelayed(this, 100);
            }
        };

        /**
         * Beside the running step: its note for its first 3 s, then its own seconds. A note that only says how long it
         * usually takes ("Usually …") gives way to them; any other ("Unpacking the game…") stays in front of them.
         */
        private String nowText() {
            long t0 = current >= 0 && current < times.size() ? times.get(current)[0] : 0;
            long s = t0 == 0 ? 0 : (System.currentTimeMillis() - t0) / 1000;
            if (s < 3) return lastNote == null ? "" : lastNote;
            String secs = s + " s";
            return lastNote == null || lastNote.startsWith("Usually") ? secs : lastNote + " · " + secs;
        }

        @Override public void setVisibility(int v) {
            super.setVisibility(v);
            if (v == VISIBLE && !problem) { removeCallbacks(tick); post(tick); }
            motion();
        }

        @Override protected void onAttachedToWindow() {
            super.onAttachedToWindow();
            motion();
        }

        @Override protected void onDetachedFromWindow() {
            removeCallbacks(tick);
            if (glide != null) { glide.cancel(); glide = null; }
            super.onDetachedFromWindow();
            motion(); // (detached: everything stops)
        }

        @Override protected void onWindowVisibilityChanged(int v) {
            super.onWindowVisibilityChanged(v);
            winShown = v == VISIBLE;
            motion();
        }

        /**
         * The running step moves only while it can be seen: on screen, no problem showing, the app in front, and the
         * system's animations on. Everything stops when the picture arrives (hidden), on Back (detached), on a problem;
         * a turn of the phone only moves views (arrange), so it carries on as it was. Each loop moves one small view
         * (a rotation, a slide along the line): no layout, no new drawing of the card.
         */
        private void motion() {
            boolean on = moves && !problem && winShown && getVisibility() == VISIBLE && isAttachedToWindow() && ring != null;
            if (on && (spin == null || spin.getTarget() != ring)) {
                stopSpin();
                float from = ring.getRotation();
                spin = ObjectAnimator.ofFloat(ring, View.ROTATION, from, from + 360);
                spin.setDuration(1000);
                spin.setInterpolator(new LinearInterpolator());
                spin.setRepeatCount(ValueAnimator.INFINITE);
                spin.start();
            } else if (!on) stopSpin();
            if (on && sweep == null) {
                // the light crosses the whole line in 1.4 s, rests 0.6 s off its end, and comes round again; the
                // widths are read on each frame, so a turn of the phone (a longer or shorter line) needs nothing
                sweep = ValueAnimator.ofFloat(0, 1.3f);
                sweep.setDuration(2000);
                sweep.setInterpolator(new LinearInterpolator());
                sweep.setRepeatCount(ValueAnimator.INFINITE);
                sweep.addUpdateListener(an -> {
                    float f = Math.min(1f, (Float) an.getAnimatedValue());
                    float s = shimmer.getWidth();
                    shimmer.setTranslationX(-s + f * (barBox.getWidth() + s));
                });
                shimmer.setTranslationX(-shimmer.getWidth());
                shimmer.setVisibility(VISIBLE);
                sweep.start();
            } else if (!on) stopSweep();
        }

        private void stopSpin() {
            if (spin != null) { spin.cancel(); spin = null; }
        }

        private void stopSweep() {
            if (sweep != null) { sweep.cancel(); sweep = null; }
            shimmer.setVisibility(INVISIBLE);
        }

        /** The line's fill to where the steps are: a short glide on a new step (straight there without animations). */
        private void fillTo(int level, boolean glideThere) {
            if (glide != null) { glide.cancel(); glide = null; }
            int from = barFill.getLevel();
            if (!glideThere || !moves || from == level || !isAttachedToWindow()) { barFill.setLevel(level); return; }
            glide = ValueAnimator.ofInt(from, level);
            glide.setDuration(450);
            glide.addUpdateListener(an -> barFill.setLevel((Integer) an.getAnimatedValue()));
            glide.start();
        }

        private void render() {
            float angle = ring == null ? 0 : ring.getRotation() % 360; // a new row's ring carries on from the old one
            stopSpin();
            ring = null;
            nowNote = null;
            stepList.removeAllViews();
            for (int i = 0; i < labels.length; i++) {
                boolean done = i < current, now = i == current;
                LinearLayout r = new LinearLayout(a);
                r.setGravity(Gravity.CENTER_VERTICAL);
                TextView disc = ui.text(done ? "✓" : String.valueOf(i + 1), done ? 18 : 17, done ? Look.GREEN_TEXT : now ? Look.WHITE : DIM, 700);
                disc.setGravity(Gravity.CENTER);
                if (done) disc.setBackground(Look.oval(Look.GREEN));
                else if (now) disc.setBackground(Look.oval(Look.ACCENT));
                else {
                    GradientDrawable o = Look.oval(0x1FFFFFFF);
                    disc.setBackground(o);
                }
                // the badge: the number's disc, and around the running one a turning ring (motion)
                FrameLayout badge = new FrameLayout(a);
                badge.addView(disc, new LayoutParams(px(30), px(30), Gravity.CENTER));
                if (now) {
                    View rv = new View(a);
                    rv.setBackground(new Ring(px(3)));
                    rv.setRotation(angle);
                    badge.addView(rv, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
                    ring = rv;
                }
                r.addView(badge, new LinearLayout.LayoutParams(px(42), px(42)));
                TextView l = ui.text(labels[i], 22, done || now ? TEXT : DIM, 400);
                l.setSingleLine(true);
                l.setEllipsize(TextUtils.TruncateAt.END);
                LinearLayout.LayoutParams ll = new LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1);
                ll.leftMargin = px(12);
                r.addView(l, ll);
                String n = "";
                if (done) {
                    long[] t = times.get(i);
                    if (t[0] > 0 && t[1] >= t[0]) n = String.format(java.util.Locale.ROOT, "%.1f s", (t[1] - t[0]) / 1000.0);
                } else if (now) n = nowText();
                TextView tn = ui.text(n, 19, DIM, 400);
                tn.setSingleLine(true);
                LinearLayout.LayoutParams tl = LibraryUi.wrap();
                tl.leftMargin = px(16);
                r.addView(tn, tl);
                if (now) nowNote = tn;
                stepList.addView(r, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, px(54)));
            }
            float pct = labels.length == 0 ? 0 : (Math.max(0, current) + 0.5f) / labels.length;
            fillTo(Math.round(Math.min(1f, pct) * 10000), current >= 0);
            motion();
        }

        /** Shows what went wrong and buttons (the first one is the main action and gets focus). */
        void showProblem(String heading, String message, String[] buttons, Runnable[] actions) {
            problem = true;
            if (askedAt == 0) askedAt = System.currentTimeMillis();
            removeCallbacks(tick);
            loading.setVisibility(GONE);
            problemCard.removeAllViews();
            // both as wide as their words (never the card's default "as wide as the card"): the card takes its width
            // from them too, so a long message wraps inside it whole instead of being cut at the buttons' width
            LinearLayout.LayoutParams wrap = new LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
            problemCard.addView(ui.text(heading, 30, TEXT, 700), wrap);
            TextView m = ui.text(message, 22, Look.MUTED, 400);
            Look.lineHeight(m, 1.45f);
            m.setMaxWidth(px(920));
            m.setPadding(0, px(14), 0, 0);
            problemCard.addView(m, new LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT));
            LinearLayout row = new LinearLayout(a);
            row.setClipChildren(false);
            row.setClipToPadding(false);
            int in = Look.inset(a);
            View first = null;
            for (int i = 0; i < buttons.length; i++) {
                final Runnable act = actions[i];
                TextView b = ui.button(i == 0 ? LibraryUi.PRIMARY : LibraryUi.SECONDARY, buttons[i], null, LibraryUi.S_76, act);
                LinearLayout.LayoutParams lp = (LinearLayout.LayoutParams) b.getLayoutParams();
                if (i > 0) lp.leftMargin = px(14) - 2 * in;
                row.addView(b, lp);
                if (first == null) first = b;
            }
            LinearLayout.LayoutParams rl = new LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
            rl.topMargin = px(28) - in;
            rl.leftMargin = -in;
            problemCard.addView(row, rl);
            problemRow = row;
            buttonW = new int[row.getChildCount()];
            for (int i = 0; i < buttonW.length; i++) buttonW[i] = row.getChildAt(i).getLayoutParams().width;
            if (Device.touch(a)) stackButtons(); // a phone or tablet: buttons that don't fit side by side go one under another (a TV keeps its row)
            problemCard.setVisibility(VISIBLE);
            problemHints.setVisibility(Device.touch(a) ? GONE : VISIBLE); // (a legend of keys says nothing to a finger)
            problemView.setVisibility(VISIBLE);
            setVisibility(VISIBLE);
            if (first != null) first.requestFocus();
        }

        /**
         * Only the game: its art, console and name, nothing to press. What a card sits on once a game others were in
         * has ended (the end card, StreamEndCard). Nothing runs or steps any more.
         */
        void backdrop() {
            problem = true;
            removeCallbacks(tick);
            loading.setVisibility(GONE);
            problemCard.removeAllViews();
            problemRow = null;
            problemCard.setVisibility(GONE);
            problemHints.setVisibility(GONE);
            problemView.setVisibility(VISIBLE);
            setVisibility(VISIBLE);
        }

        boolean showingProblem() { return problem; }

        /**
         * Phone or tablet: the pages for the way the phone is held, designW design px wide. Upright: one column with
         * the cover art above the steps (or above the problem), the problem's buttons one under another across the
         * card. Sideways: as built. Only views move: no step, claim or save runs again. Does nothing when unchanged.
         */
        void arrange(boolean up, int designW) {
            if (up == narrow && (!up || designW == laidW)) return;
            narrow = up;
            laidW = up ? designW : 0;
            View[] parts = {statusPill, coverBox, col, pBox, pCol};
            float[][] places = Device.launchPlaces(up, designW);
            for (int i = 0; i < parts.length; i++) {
                float[] p = places[i];
                parts[i].setLayoutParams(at(p[0] < 0 ? (int) p[0] : px(p[0]), p[1] < 0 ? (int) p[1] : px(p[1]), p[2], p[3]));
            }
            title.setTextSize(TypedValue.COMPLEX_UNIT_PX, px(up ? 48 : 64));
            pTitle.setTextSize(TypedValue.COMPLEX_UNIT_PX, px(up ? 44 : 60));
            LinearLayout.LayoutParams sl = (LinearLayout.LayoutParams) stepsCard.getLayoutParams();
            sl.width = up ? LayoutParams.MATCH_PARENT : px(820);
            stepsCard.setLayoutParams(sl);
            LinearLayout.LayoutParams al = (LinearLayout.LayoutParams) about.getLayoutParams();
            al.width = up ? LayoutParams.MATCH_PARENT : px(820);
            about.setLayoutParams(al);
            about.setMaxLines(up ? 5 : 3);
            LinearLayout.LayoutParams pl = (LinearLayout.LayoutParams) problemCard.getLayoutParams();
            pl.width = up ? LayoutParams.MATCH_PARENT : LayoutParams.WRAP_CONTENT;
            problemCard.setLayoutParams(pl);
            stackButtons();
        }

        /**
         * Phone or tablet: the problem's buttons side by side when they fit beside the cover (a TV keeps its row), else
         * one under another; upright always one under another, each across the card.
         */
        private void stackButtons() {
            LinearLayout row = problemRow;
            if (row == null) return;
            int in = Look.inset(a), n = row.getChildCount();
            row.setOrientation(LinearLayout.HORIZONTAL);
            for (int i = 0; i < n; i++) {
                LinearLayout.LayoutParams lp = (LinearLayout.LayoutParams) row.getChildAt(i).getLayoutParams();
                lp.width = i < buttonW.length ? buttonW[i] : LayoutParams.WRAP_CONTENT;
                lp.leftMargin = i > 0 ? px(14) - 2 * in : 0;
                lp.topMargin = 0;
            }
            boolean stack = narrow;
            if (!stack) {
                row.measure(MeasureSpec.UNSPECIFIED, MeasureSpec.UNSPECIFIED);
                int room = Math.min(px(1420), Device.width(a) - px(404) - px(40)) - px(46) - px(40) + 2 * in;
                stack = row.getMeasuredWidth() > room;
            }
            if (stack) {
                row.setOrientation(LinearLayout.VERTICAL);
                for (int i = 0; i < n; i++) {
                    LinearLayout.LayoutParams lp = (LinearLayout.LayoutParams) row.getChildAt(i).getLayoutParams();
                    lp.leftMargin = 0;
                    if (i > 0) lp.topMargin = px(14) - 2 * in;
                    if (narrow) lp.width = LayoutParams.MATCH_PARENT;
                }
            }
            LinearLayout.LayoutParams rl = (LinearLayout.LayoutParams) row.getLayoutParams();
            rl.width = narrow ? LayoutParams.MATCH_PARENT : LayoutParams.WRAP_CONTENT;
            rl.rightMargin = narrow ? -in : 0;
            row.setLayoutParams(rl);
        }
    }

    // ---- ResumePicker -----------------------------------------------------------------------------

    /** One way to start: a save state, an in-game save, or a fresh start. */
    static final class Choice {
        String title, line, when, picUrl;
        Bitmap picture;
        /** A state with no picture of its own: picture is the game's (null: its cover stands in), shown darkened. */
        boolean standIn;
        Integer stateId, saveId;
        long time; // ms, for "newer" checks
    }

    interface Picked { void onPick(Choice c); }

    /**
     * Where do you want to start? (board Picker) Shown only when there is a real choice; the amber note at the top
     * right says why. Continue (newest save state) is focused; OK on a card starts from it.
     */
    static final class ResumePicker extends FrameLayout {
        private final Activity a;
        private final LibraryUi ui;
        private final float k;
        private View first;
        // what it was made from, to make it again for the other way up (again)
        private final String game, line, why, warning, slug;
        private final Bitmap coverArt;
        private final Choice cont, inGameSave, fresh;
        private final List<Choice> others;
        private final int totalStates;
        private final Picked picked;
        /** Laid out for a phone held upright: one column, each choice across the page (board Picker is sideways). */
        private final boolean up;

        /** coverArt: the game's box art, null when it has none (its stand-in shows, with slug: its console, or ""). */
        ResumePicker(Activity a, String game, String line, Bitmap coverArt, String slug, Choice cont, Choice inGameSave, Choice fresh,
                     List<Choice> others, int totalStates, String why, String warning, Picked picked) {
            this(a, game, line, coverArt, slug, cont, inGameSave, fresh, others, totalStates, why, warning, picked,
                    Device.touch(a) && Device.windowHeight(a) > Device.windowWidth(a));
        }

        private ResumePicker(Activity a, String game, String line, Bitmap coverArt, String slug, Choice cont, Choice inGameSave, Choice fresh,
                     List<Choice> others, int totalStates, String why, String warning, Picked picked, boolean up) {
            super(a);
            this.a = a;
            this.game = game;
            this.line = line;
            this.coverArt = coverArt;
            this.slug = slug == null ? "" : slug;
            this.cont = cont;
            this.inGameSave = inGameSave;
            this.fresh = fresh;
            this.others = others;
            this.totalStates = totalStates;
            this.why = why;
            this.warning = warning;
            this.picked = picked;
            this.up = up;
            ui = new LibraryUi(a);
            k = scale(a);
            setBackgroundColor(BG);
            setClickable(true);
            LinearLayout page = new LinearLayout(a);
            page.setOrientation(LinearLayout.VERTICAL);
            page.setClipChildren(false);
            page.setClipToPadding(false);
            if (up) { // upright: the page scrolls (the others' strip can be below the fold)
                page.setPadding(px(40), px(48), px(40), px(48));
                android.widget.ScrollView sv = new android.widget.ScrollView(a);
                sv.setVerticalScrollBarEnabled(false);
                sv.setClipChildren(false);
                sv.addView(page, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
                addView(sv, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
            } else {
                page.setPadding(px(96), px(66), px(96), 0);
                addView(page, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
            }

            // head: cover, eyebrow, title, line; the reason this screen shows, at the right
            LinearLayout head = new LinearLayout(a);
            head.setGravity(Gravity.CENTER_VERTICAL);
            ImageView c = new ImageView(a);
            c.setScaleType(ImageView.ScaleType.CENTER_CROP);
            c.setBackground(round(CARD, px(12)));
            c.setOutlineProvider(ui.outline(12));
            c.setClipToOutline(true);
            if (coverArt != null) c.setImageBitmap(Library.whole(coverArt, px(110), px(154)));
            else c.setImageDrawable(CoverStandIn.of(a, game, slug, ""));
            head.addView(c, new LinearLayout.LayoutParams(px(110), px(154)));
            LinearLayout names = new LinearLayout(a);
            names.setOrientation(LinearLayout.VERTICAL);
            names.setPadding(px(28), 0, px(24), 0);
            TextView eb = ui.text("Where do you want to start?", 18, Look.LAVENDER, 700);
            Look.caps(eb, .14f);
            names.addView(eb);
            TextView t = ui.text(game, up ? 40 : 56, TEXT, 700);
            t.setPadding(0, px(8), 0, 0);
            if (up) t.setMaxLines(2);
            else t.setSingleLine(true);
            t.setEllipsize(TextUtils.TruncateAt.END);
            names.addView(t);
            if (line != null && !line.isEmpty()) {
                TextView l = ui.text(line, 20, MUTED, 400);
                l.setPadding(0, px(10), 0, 0);
                if (up) l.setMaxLines(2);
                else l.setSingleLine(true);
                l.setEllipsize(TextUtils.TruncateAt.END);
                names.addView(l);
            }
            head.addView(names, new LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1));
            page.addView(head, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, up ? LayoutParams.WRAP_CONTENT : px(154)));
            if (why != null) {
                LinearLayout note = new LinearLayout(a);
                View stripe = new View(a);
                stripe.setBackground(round(Look.AMBER, px(3)));
                note.addView(stripe, new LinearLayout.LayoutParams(px(6), LayoutParams.MATCH_PARENT));
                TextView w = ui.text(why, 19, SOFT, 400);
                Look.lineHeight(w, 1.4f);
                w.setPadding(px(18), px(6), 0, px(6));
                if (up) { // upright: under the head, across the page
                    note.addView(w, new LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1));
                    LinearLayout.LayoutParams nl = new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
                    nl.topMargin = px(28);
                    page.addView(note, nl);
                } else {
                    note.addView(w, new LinearLayout.LayoutParams(px(530), LayoutParams.WRAP_CONTENT));
                    LinearLayout.LayoutParams nl = new LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
                    nl.gravity = Gravity.BOTTOM; // the board lines the note up with the cover's foot
                    head.addView(note, nl);
                }
            }

            // the cards: Continue (newest state), Start fresh, Load in-game save
            int in = Look.inset(a);
            LinearLayout cards = new LinearLayout(a);
            cards.setClipChildren(false);
            cards.setClipToPadding(false);
            if (up) cards.setOrientation(LinearLayout.VERTICAL);
            LinearLayout.LayoutParams cl = new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, up ? LayoutParams.WRAP_CONTENT : px(400) + 2 * in);
            cl.topMargin = px(30) - in;
            cl.leftMargin = -in;
            if (up) cl.rightMargin = -in;
            page.addView(cards, cl);
            if (cont != null) {
                View big = continueCard(cont, picked);
                cards.addView(big, up ? new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
                        : new LinearLayout.LayoutParams(px(900) + 2 * in, LayoutParams.MATCH_PARENT));
                first = big;
            }
            View save = inGameSave == null ? null : saveCard(inGameSave, warning, picked);
            if (save != null && cont == null) { add(cards, save); first = save; }
            View freshCard = freshCard(fresh, picked);
            add(cards, freshCard);
            if (first == null) first = freshCard;
            if (save != null && cont != null) add(cards, save);

            // other save states
            if (others != null && !others.isEmpty()) {
                LinearLayout titleRow = new LinearLayout(a);
                titleRow.setGravity(Gravity.CENTER_VERTICAL);
                ImageView tile = new ImageView(a);
                tile.setImageDrawable(Icons.draw(Icons.I.SAVE, Look.GREEN, px(24)));
                tile.setScaleType(ImageView.ScaleType.FIT_CENTER);
                tile.setPadding(px(10), px(10), px(10), px(10)); // 24 in 44: icons have no size of their own
                tile.setBackground(round(Look.GREEN_BG, px(12)));
                titleRow.addView(tile, new LinearLayout.LayoutParams(px(44), px(44)));
                TextView h = ui.text("Other save states", 30, TEXT, 700);
                LinearLayout.LayoutParams hl = LibraryUi.wrap();
                hl.leftMargin = px(18);
                titleRow.addView(h, hl);
                // the other states only: the newest is the Continue card above (with more than the row holds, the
                // number says how many there are)
                TextView n = ui.text((totalStates - 1) + " in all", 19, DIM, 400);
                LinearLayout.LayoutParams nl = LibraryUi.wrap();
                nl.leftMargin = px(16);
                titleRow.addView(n, nl);
                LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
                tl.topMargin = px(56) - in;
                page.addView(titleRow, tl);
                HorizontalScrollView hs = new HorizontalScrollView(a);
                hs.setHorizontalScrollBarEnabled(false);
                hs.setClipToPadding(false);
                hs.setClipChildren(false);
                LinearLayout strip = new LinearLayout(a);
                strip.setClipChildren(false);
                for (Choice o : others) {
                    View th = thumb(o, picked);
                    LinearLayout.LayoutParams thl = new LinearLayout.LayoutParams(px(226) + 2 * in, LayoutParams.WRAP_CONTENT);
                    if (strip.getChildCount() > 0) thl.leftMargin = px(24) - 2 * in;
                    strip.addView(th, thl);
                }
                View last = strip.getChildAt(strip.getChildCount() - 1); // Right at the row's end stays (it jumped up to the cards)
                last.setId(View.generateViewId());
                last.setNextFocusRightId(last.getId());
                hs.addView(strip);
                LinearLayout.LayoutParams hsl = new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
                hsl.topMargin = px(24) - in;
                hsl.leftMargin = -in;
                page.addView(hs, hsl);
            }
            addView(hintsBar(ui, "OK", "Choose", "Back", "Go back"), new LayoutParams(LayoutParams.MATCH_PARENT, px(Look.HINTS_H), Gravity.BOTTOM));
        }

        private int px(float v) { return Math.round(v * k); }

        void focusFirst() { if (first != null) first.requestFocus(); }

        /** Whether it is laid out for a phone held upright. */
        boolean upright() { return up; }

        /** The same choices laid out for the other way up (the phone turned while it shows): nothing is picked or asked again. */
        ResumePicker again(boolean upright) {
            return new ResumePicker(a, game, line, coverArt, slug, cont, inGameSave, fresh, others, totalStates, why, warning, picked, upright);
        }

        private void add(LinearLayout cards, View card) {
            int in = Look.inset(a);
            if (up) { // upright: across the page, as tall as its words, never shorter than a finger needs
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
                if (cards.getChildCount() > 0) lp.topMargin = px(20) - 2 * in;
                card.setPadding(card.getPaddingLeft(), px(28) + in, card.getPaddingRight(), px(28) + in);
                card.setMinimumHeight(px(Look.TAP_N) + 2 * in);
                cards.addView(card, lp);
                return;
            }
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(px(390) + 2 * in, LayoutParams.MATCH_PARENT);
            if (cards.getChildCount() > 0) lp.leftMargin = px(24) - 2 * in;
            cards.addView(card, lp);
        }

        private <T extends View> T focusable(T v, Drawable face, float radius, Choice c, Picked picked) {
            v.setBackground(Look.control(a, face, radius));
            Look.noShadow(v);
            ui.clickable(v, () -> picked.onPick(c));
            Look.lift(v, 1f);
            return v;
        }

        /**
         * A state's picture. One with none of its own shows the game's instead (Choice.standIn), darkened, the green
         * floppy small in a corner; with no screenshot of the game either, its cover whole on its blurred art, made for
         * the box once its size is known (never cut, as Library.cover).
         */
        private View picture(Choice c) {
            ImageView img = new ImageView(a);
            img.setScaleType(ImageView.ScaleType.CENTER_CROP);
            img.setBackground(round(Look.RAISED, px(14)));
            img.setOutlineProvider(ui.outline(14));
            img.setClipToOutline(true);
            if (c.picture != null) img.setImageBitmap(c.picture);
            if (!c.standIn) return img;
            if (c.picture == null && coverArt != null) {
                img.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
                    final int w = r - l, h = b - t;
                    if (w <= 0 || h <= 0 || w == or - ol && h == ob - ot) return;
                    v.post(() -> img.setImageBitmap(Library.whole(coverArt, w, h)));
                });
            }
            FrameLayout box = new FrameLayout(a);
            box.addView(img, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
            ui.standIn(box, img, 0, Icons.I.SAVE, Look.GREEN); // as "Other save states" above them
            return box;
        }

        private View continueCard(Choice c, Picked picked) {
            int in = Look.inset(a);
            GradientDrawable face = round(PICK_CARD, px(28));
            face.setStroke(Math.max(1, px(1)), KEY);
            LinearLayout f = focusable(new LinearLayout(a), face, 28, c, picked);
            if (up) f.setOrientation(LinearLayout.VERTICAL); // upright: the picture on top, the words under it
            else f.setGravity(Gravity.CENTER_VERTICAL);
            f.setPadding(px(28) + in, px(28) + in, px(28) + in, px(28) + in);
            f.addView(picture(c), up ? new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, px(360)) : new LinearLayout.LayoutParams(px(520), px(344)));
            LinearLayout words = new LinearLayout(a);
            words.setOrientation(LinearLayout.VERTICAL);
            TextView eb = ui.text("Continue", 18, Look.LAVENDER, 700);
            Look.caps(eb, .14f);
            words.addView(eb);
            TextView t = ui.text("Your newest save state", 34, TEXT, 700);
            Look.lineHeight(t, 1.15f);
            t.setPadding(0, px(14), 0, 0);
            words.addView(t);
            TextView b = ui.text((c.when == null ? "" : c.when) + (c.line == null || c.line.isEmpty() ? "" : "\n" + c.line), 22, MUTED, 400);
            Look.lineHeight(b, 1.45f);
            b.setPadding(0, px(14), 0, 0);
            words.addView(b);
            TextView go = ui.button(LibraryUi.PRIMARY, "Continue", Icons.I.PLAY, LibraryUi.S_60P, null);
            go.setFocusable(false); // the card is the control: the button shows what OK does
            go.setClickable(false);
            LinearLayout.LayoutParams gl = (LinearLayout.LayoutParams) go.getLayoutParams();
            gl.topMargin = px(26) - in;
            gl.leftMargin = -in;
            words.addView(go, gl);
            LinearLayout.LayoutParams wl = up ? new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
                    : new LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1);
            if (up) wl.topMargin = px(24);
            else wl.leftMargin = px(30);
            f.addView(words, wl);
            return f;
        }

        private View freshCard(Choice c, Picked picked) {
            int in = Look.inset(a);
            LinearLayout f = focusable(new LinearLayout(a), round(PICK_CARD, px(28)), 28, c, picked);
            f.setOrientation(LinearLayout.VERTICAL);
            f.setGravity(Gravity.CENTER);
            f.setPadding(px(30) + in, in, px(30) + in, in);
            ImageView plus = new ImageView(a);
            plus.setImageDrawable(Icons.draw(Icons.I.PLUS, TEXT, px(40)));
            plus.setScaleType(ImageView.ScaleType.FIT_CENTER);
            plus.setPadding(px(22), px(22), px(22), px(22)); // 40 in 84: icons have no size of their own
            plus.setBackground(Look.oval(Look.RAISED));
            f.addView(plus, new LinearLayout.LayoutParams(px(84), px(84)));
            TextView t = ui.text(c.title == null ? "Start fresh" : c.title, 28, TEXT, 700);
            t.setGravity(Gravity.CENTER); // the card centres its words (the text view spans the card)
            t.setPadding(0, px(16), 0, 0);
            f.addView(t);
            TextView b = ui.text(c.line == null ? "" : c.line, 19, MUTED, 400);
            b.setGravity(Gravity.CENTER);
            Look.lineHeight(b, 1.45f);
            b.setPadding(0, px(14), 0, 0);
            f.addView(b);
            return f;
        }

        private View saveCard(Choice c, String warning, Picked picked) {
            int in = Look.inset(a);
            LinearLayout f = focusable(new LinearLayout(a), stripeCard(a, PICK_CARD, 28), 28, c, picked);
            f.setOrientation(LinearLayout.VERTICAL);
            f.setGravity(Gravity.CENTER);
            f.setPadding(px(36) + in, in, px(30) + in, in);
            TextView t = ui.text(c.title != null ? c.title : "Load in-game save", 28, TEXT, 700);
            t.setGravity(Gravity.CENTER);
            f.addView(t);
            TextView b = ui.text(c.line == null ? "" : c.line, 19, MUTED, 400);
            b.setGravity(Gravity.CENTER);
            Look.lineHeight(b, 1.45f);
            b.setPadding(0, px(14), 0, 0);
            f.addView(b);
            if (warning != null) {
                TextView w = ui.text(warning, 17, Look.AMBER, 400);
                w.setGravity(Gravity.CENTER);
                Look.lineHeight(w, 1.45f);
                w.setPadding(0, px(16), 0, 0);
                f.addView(w);
            }
            return f;
        }

        private View thumb(Choice c, Picked picked) {
            int in = Look.inset(a);
            LinearLayout f = focusable(new LinearLayout(a), new GradientDrawable(), 14, c, picked);
            f.setOrientation(LinearLayout.VERTICAL);
            f.setPadding(in, in, in, in);
            f.addView(picture(c), new LinearLayout.LayoutParams(px(226), px(124)));
            TextView w = ui.text(c.when == null ? "" : c.when, 18, TEXT, 700);
            w.setSingleLine(true);
            w.setEllipsize(TextUtils.TruncateAt.END);
            w.setPadding(0, px(12), 0, 0);
            f.addView(w);
            TextView s = ui.text(c.line == null ? "Save state" : c.line, 16, MUTED, 400);
            s.setSingleLine(true);
            s.setEllipsize(TextUtils.TruncateAt.END);
            s.setPadding(0, px(4), 0, px(4));
            f.addView(s);
            return f;
        }
    }

    /**
     * Stream stats over the game (board Playing): simple = one pill (quality dot, fps, sound delay, Mbps, the network
     * delay (upright on a phone in the Mbps' place), the connection in a word); detailed = a card with Picture / Game /
     * Sound / Network rows. StreamStats.show words them.
     */
    static final class StatsOverlay extends LinearLayout {
        private final float k;
        private final LibraryUi ui;
        private int level = -1;
        private final View dot;
        private final TextView line, heading;
        private final LinearLayout head, rows;
        private final TextView[] values = new TextView[4], subs = new TextView[4];

        StatsOverlay(Activity a) {
            super(a);
            k = scale(a);
            ui = new LibraryUi(a);
            setOrientation(VERTICAL);
            head = new LinearLayout(a);
            head.setGravity(Gravity.CENTER_VERTICAL);
            dot = new View(a);
            head.addView(dot, new LayoutParams(px(14), px(14)));
            line = ui.text("", 21, TEXT, 400);
            line.setSingleLine(true);
            heading = ui.text("", 24, TEXT, 700);
            LayoutParams lp = new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
            lp.leftMargin = px(12);
            head.addView(line, lp);
            head.addView(heading, new LayoutParams(lp));
            addView(head);
            rows = new LinearLayout(a);
            rows.setOrientation(VERTICAL);
            String[] keys = { "Picture", "Game", "Sound", "Network" };
            // as drawn: the key on the left, the value on the right, one line each; the finer detail (Detailed
            // is the level for it) follows small under the value
            for (int i = 0; i < 4; i++) {
                LinearLayout r = new LinearLayout(a);
                TextView kv = ui.text(keys[i], 20, STAT_KEY, 400);
                r.addView(kv, new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT));
                LinearLayout col = new LinearLayout(a);
                col.setOrientation(VERTICAL);
                col.setGravity(Gravity.END);
                values[i] = ui.text("", 20, TEXT, 400);
                values[i].setGravity(Gravity.END);
                subs[i] = ui.text("", 16, DIM, 400);
                subs[i].setGravity(Gravity.END);
                col.addView(values[i]);
                LayoutParams sl = new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
                sl.topMargin = px(2);
                col.addView(subs[i], sl);
                LayoutParams cl = new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1);
                cl.leftMargin = px(20);
                r.addView(col, cl);
                LayoutParams rl = new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
                rl.topMargin = px(14);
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
                setBackground(round(PILL_BG, px(24)));
                setPadding(px(28), px(24), px(28), px(26));
                setMinimumWidth(px(560));
                head.setMinimumHeight(0);
            } else {
                setBackground(round(PILL_BG, px(31)));
                setPadding(px(24), 0, px(24), 0);
                setMinimumWidth(0);
                head.setMinimumHeight(px(62));
            }
        }

        int level() { return level; }

        /**
         * net, sound: 0 good, 1 uneven, 2 poor (StatsVerdict); the dot shows the worse of the two, the
         * words say which. detail = {value, sub} for Picture, Game, Sound, Network.
         */
        void show(int net, int sound, String simple, String[][] detail) {
            int quality = Math.max(net, sound);
            dot.setBackground(Look.oval(quality == 0 ? OK : quality == 1 ? Look.AMBER : Look.RED));
            if (level == 1) {
                String all = simple + "  ·  " + StatsVerdict.verdict(net, sound);
                // the dots between the parts are dimmer than the numbers
                android.text.SpannableString s = new android.text.SpannableString(all);
                for (int i = all.indexOf('·'); i >= 0; i = all.indexOf('·', i + 1)) {
                    s.setSpan(new android.text.style.ForegroundColorSpan(DIM), i, i + 1, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                }
                line.setText(s);
            } else if (level == 2) {
                heading.setText(StatsVerdict.heading(net, sound));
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
        int days = (int) LibraryFeed.calendarDaysAgo(t);
        if (days == 0) return "Today, " + time;
        if (days == 1) return (c.get(java.util.Calendar.HOUR_OF_DAY) >= 18 && now.get(java.util.Calendar.HOUR_OF_DAY) < 12
                ? "Last night, " : "Yesterday, ") + time;
        return new java.text.SimpleDateFormat("MMM d, h:mm a", java.util.Locale.getDefault()).format(c.getTime());
    }

    /** "8:40 PM". */
    static String clock(long t) {
        return t <= 0 ? "" : new java.text.SimpleDateFormat("h:mm a", java.util.Locale.getDefault()).format(new java.util.Date(t));
    }

    /** "12 min", "1 h 12 min". */
    static String duration(long ms) {
        long min = Math.max(1, ms / 60_000); // a game just started reads "1 min", not "0 min"
        return min < 60 ? min + " min" : (min / 60) + " h " + (min % 60) + " min";
    }

    /**
     * RomM's UTC times ("2026-11-29T23:46:26+00:00" or without zone) to ms; 0 when unreadable. A zone offset is not
     * read: the time is taken as UTC whatever it says (RomM sends +00:00).
     */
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

    /** " tonight" / " today": "1 h 12 min tonight". */
    static String partOfDay(long now) {
        java.util.Calendar c = java.util.Calendar.getInstance();
        c.setTimeInMillis(now);
        int h = c.get(java.util.Calendar.HOUR_OF_DAY);
        return h >= 18 || h < 4 ? " tonight" : " today";
    }

    /** The parts that say something, with " · " between them (a game menu's lines). */
    static String joinWords(String... parts) {
        StringBuilder b = new StringBuilder();
        for (String p : parts) if (p != null && !p.isEmpty()) { if (b.length() > 0) b.append(" · "); b.append(p); }
        return b.toString();
    }
}
