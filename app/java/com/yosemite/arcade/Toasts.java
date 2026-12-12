package com.yosemite.arcade;

import android.app.Activity;
import android.content.Context;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * Short notes ("Saved", "Sam let you in"): a pill in the bottom right corner, the corner everything that comes to you
 * shares (PlayingWatch's cards; the pill sits above a card that is up), one at a time. What happened is its first
 * line; what to do about it, when the words say so, a quieter second line (split). It fades in rising into place and
 * fades out (Motion), and stays long enough to be read (NoteWords). It sits on
 * the window (screens that rebuild their content don't wipe it), above an open dialog, and follows you to the next of
 * our screens when one was shown just before the screen changed. With none of our screens in front (a background
 * service, a screen that just closed) Android's own toast is used. A phone's game or controller screen shows it in its
 * message strip instead (PhoneNotes), never over the controller.
 */
final class Toasts {
    static final int INFO = 0, OK = 1, WARN = 2, PAD = 3; // PAD: about a controller (its battery, it dropped out)

    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static View view;
    private static CharSequence text;
    private static int kind;
    private static String person;
    private static int personColor;
    private static long endsAt;
    private static final Runnable hide = Toasts::hide;

    private Toasts() { }

    static void show(Context c, CharSequence text) { show(c, text, INFO, 3000); }

    static void show(Context c, CharSequence text, int kind) { show(c, text, kind, 3000); }

    /** How long a note stays at least (NoteWords.readMs). */
    static long readMs(CharSequence text, long asked) { return NoteWords.readMs(text, asked); }

    static void show(final Context c, final CharSequence text, final int kind, final long ms) {
        if (Looper.myLooper() != Looper.getMainLooper()) { MAIN.post(() -> show(c, text, kind, ms)); return; }
        Activity a = activity(c);
        if (a == null && c instanceof Activity && Ui.alive((Activity) c)) { keep(c, text, kind, ms); return; }
        if (a == null) { system(c, text, ms); return; }
        UiSounds.popup(a, false);
        place(a, null, text, kind, null, 0, readMs(text, ms));
    }

    /**
     * A toast from a screen that is alive but covered: Android gives a permission question's answer before the screen
     * is back in front, so "Without Nearby devices..." had no screen to sit on and went to Android's own toast, which
     * a TV may not show. It waits for the screen of ours that comes to the front next (reattach, from every onResume);
     * when none does within a moment the player really left, and Android's toast says it.
     */
    private static void keep(Context c, CharSequence t, int k, long ms) {
        hide();
        MAIN.removeCallbacks(late);
        text = t;
        kind = k;
        person = null;
        keptMs = readMs(t, ms);
        keptFor = c.getApplicationContext();
        MAIN.postDelayed(late, KEEP_MS);
    }

    /** How long a kept toast waits for one of our screens before Android's own toast says it. */
    private static final long KEEP_MS = 1000;
    private static Context keptFor; // not null: a toast is waiting for a screen
    private static long keptMs;
    private static final Runnable late = () -> {
        Context app = keptFor;
        keptFor = null;
        if (app != null) system(app, text, keptMs);
    };

    /** A toast about a person: their initial in their colour instead of an icon. */
    static void person(final Context c, final CharSequence text, final String name, final int color) {
        if (Looper.myLooper() != Looper.getMainLooper()) { MAIN.post(() -> person(c, text, name, color)); return; }
        Activity a = activity(c);
        if (a == null) { system(c, text, 3000); return; }
        UiSounds.popup(a, false);
        place(a, null, text, INFO, name, color, readMs(text, 3000));
    }

    /** About a person, on a given layer of a screen (Overlays.person: over a game). */
    static void person(Activity a, FrameLayout root, CharSequence text, String name, long ms) {
        if (!Ui.alive(a)) { system(a, text, ms); return; }
        UiSounds.popup(a, false);
        place(a, root, text, INFO, name, Look.face(name), readMs(text, ms));
    }

    /** On a given layer of a screen (Overlays.notice: the website and stream screens). */
    static void show(Activity a, FrameLayout root, CharSequence text, long ms, int kind) {
        if (!Ui.alive(a)) { system(a, text, ms); return; }
        UiSounds.popup(a, false);
        place(a, root, text, kind, null, 0, readMs(text, ms));
    }

    /** Puts the toast that is still up (more than half a second left) on this screen, or on its open dialog. */
    static void reattach(Activity a) {
        if (keptFor != null) { // one that waited for a screen: this is the screen
            if (a == null) a = PlayingWatch.front();
            if (!Ui.alive(a)) return;
            keptFor = null;
            MAIN.removeCallbacks(late);
            UiSounds.popup(a, false);
            place(a, null, text, kind, null, 0, keptMs);
            return;
        }
        if (view == null && carriedFrom == null) return;
        long left = endsAt - System.currentTimeMillis();
        if (left <= 500) { hide(); return; }
        if (a == null) a = PlayingWatch.front();
        if (!Ui.alive(a)) return;
        if (carriedFrom != null && carriedFrom.get() == a) return; // (still in that screen's own strip)
        place(a, null, text, kind, person, personColor, left);
    }

    /**
     * A toast a phone's game or controller screen took into its message strip (PhoneNotes), so it can follow to the
     * next screen as any toast does: the screen it is in (its strip shows it there), null for none.
     */
    private static java.lang.ref.WeakReference<Activity> carriedFrom;

    /**
     * The screen to show it on: the caller's, while it is the one in front (or its dialog is); else the screen of ours
     * in front; else none (Android's toast). A late answer to a screen you already left would land unseen behind.
     * A screen is in front from the start of its own onResume (TvActivity.front), before it has the window's focus
     * and before PlayingWatch hears of it: a note it gives there (a setup tip, how a held game ended) is its own.
     */
    private static Activity activity(Context c) {
        Activity f = PlayingWatch.front();
        if (f != null && !Ui.alive(f)) f = null;
        if (c instanceof Activity) {
            Activity a = (Activity) c;
            if (Ui.alive(a) && (a == f || a == TvActivity.front() || a.hasWindowFocus() || Dlg.topFor(a) != null)) return a;
        }
        return f;
    }

    private static void system(Context c, CharSequence text, long ms) {
        Context app = c != null ? c.getApplicationContext() : PlayingWatch.front() != null ? PlayingWatch.front().getApplicationContext() : null;
        if (app == null) return;
        android.widget.Toast.makeText(app, text, ms > 2500 ? android.widget.Toast.LENGTH_LONG : android.widget.Toast.LENGTH_SHORT).show();
    }

    /** Its time is up: it fades out. */
    private static void hide() { hide(true); }

    /** What holding OK does while this note is up (undo), or null. It goes with the note. */
    private static Runnable offer;

    /**
     * A note that can be taken back: holding OK (or Select) while it is up runs undo; by finger, a tap on it does.
     * words: what happened ("Removed from favorites"); the note adds how to undo. Main thread.
     */
    static void undoable(final Activity a, String words, final Runnable undo) {
        if (!Ui.alive(a)) return;
        show(a, words + "  \u00b7  " + (Device.touch(a) ? "tap to undo" : "hold OK to undo"), OK, 6000);
        if (!upOn(a)) return; // (it went somewhere a key cannot answer: a phone's strip, Android's own toast)
        offer = undo;
        tapTakes(a);
    }

    /** By finger, a tap on the note takes its offer: set again each time the note is placed (it moved: a new pill). */
    private static void tapTakes(Activity a) {
        final View v = view;
        final Runnable undo = offer;
        if (v == null || undo == null || !Device.touch(a)) return;
        v.setOnClickListener(x -> { if (v == view && offer == undo) { hide(); undo.run(); } });
    }

    /** The undo of the note on this screen now, or null. */
    static Runnable offerOn(Activity a) { return a != null && upOn(a) ? offer : null; }

    /** The offer was taken: the note goes. */
    static void taken() { hide(); }

    /** fade false: gone at once (a newer note takes its place, or it moves to another screen). */
    private static void hide(boolean fade) {
        offer = null;
        MAIN.removeCallbacks(hide);
        MAIN.removeCallbacks(late); // (one at a time: a newer toast replaces one still waiting for a screen)
        keptFor = null;
        carriedFrom = null;
        View v = view;
        view = null;
        Activity was = on;
        on = null;
        if (v != null) {
            if (fade) Motion.out(v, null);
            else if (v.getParent() instanceof ViewGroup) ((ViewGroup) v.getParent()).removeView(v);
        }
        cornerChanged(was);
    }

    /** The screen the pill is on (null: none). */
    private static Activity on;

    /** A note is up on this screen (its corner is taken: PlayingWatch.cardsOn). */
    static boolean upOn(Activity a) { return view != null && on == a && view.getParent() != null; }

    private static void cornerChanged(Activity a) {
        if (a instanceof PlayingWatch.Corner && Ui.alive(a)) MAIN.post(((PlayingWatch.Corner) a)::cornerChanged);
    }

    /** A card came or went in the corner (PlayingWatch): the pill moves to sit above the cards that are up. */
    static void restack() {
        View v = view;
        Activity a = on;
        if (v == null || a == null || !(v.getLayoutParams() instanceof FrameLayout.LayoutParams)) return;
        FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) v.getLayoutParams();
        int y = Look.px(a, Look.noticeBottom(a)) + PlayingWatch.stackHeight(a);
        if (lp.bottomMargin == y) return;
        int from = lp.bottomMargin;
        lp.bottomMargin = y;
        v.setLayoutParams(lp);
        Motion.moved(v, y - from); // it glides from where it was
    }

    private static void place(Activity a, FrameLayout layer, CharSequence t, int k, String who, int whoColor, long asked) {
        final long ms = asked;
        FrameLayout root = layer;
        Dlg d = Dlg.topFor(a);
        if (d != null) root = d.root(); // readable above the dialog
        else if (a instanceof PhoneNotes.Owner && ((PhoneNotes.Owner) a).notes() != null) {
            // a phone's game or controller screen: its one message strip, never over the controller or its bar
            hide(false);
            text = t;
            kind = k;
            person = who;
            personColor = whoColor;
            endsAt = System.currentTimeMillis() + ms;
            carriedFrom = new java.lang.ref.WeakReference<>(a);
            ((PhoneNotes.Owner) a).notes().notice(t, ms, k == WARN, null);
            MAIN.postDelayed(hide, ms);
            return;
        }
        else if (root == null && a.getWindow().getDecorView() instanceof FrameLayout) root = (FrameLayout) a.getWindow().getDecorView();
        if (root == null) { system(a, t, ms); return; }
        // the same note moving to another screen or onto a dialog (reattach) is simply there, and what it offers goes
        // with it (its words still say "hold OK to undo"); one that takes another's place fades in where that was; a
        // new one rises into the corner
        boolean same = view != null && t != null && t.equals(text), replaces = view != null;
        Runnable carried = same ? offer : null;
        hide(false);
        text = t;
        kind = k;
        person = who;
        personColor = whoColor;
        endsAt = System.currentTimeMillis() + ms;
        view = pill(a, t, k, who, whoColor);
        on = a;
        // the corner the cards use, on their line (Look.noticeBottom), above the ones that are up
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM | Gravity.END);
        lp.rightMargin = Look.px(a, Look.narrow(a) ? Look.edge(a) : Look.safeX(a, 48));
        lp.bottomMargin = Look.px(a, Look.noticeBottom(a)) + PlayingWatch.stackHeight(a);
        root.addView(view, lp);
        offer = carried;
        tapTakes(a);
        if (!same) Motion.in(view, !replaces);
        cornerChanged(a);
        MAIN.postDelayed(hide, ms);
    }

    /**
     * 58 high (grows with its lines), raised, as wide as its words up to the cards' width: a disc with what kind of
     * news it is (a tick: it worked; "!": it didn't; a person's initial), what happened, and under it, quieter, what
     * to do or what follows (NoteWords.split).
     */
    private static View pill(Activity a, CharSequence t, int k, String who, int whoColor) {
        String[] parts = NoteWords.split(t);
        boolean two = parts[1] != null;
        LinearLayout p = new LinearLayout(a);
        p.setGravity(Gravity.CENTER_VERTICAL);
        p.setFocusable(false);
        p.setMinimumHeight(Look.px(a, 58));
        p.setPadding(Look.px(a, two ? 14 : 10), Look.px(a, two ? 12 : 9), Look.px(a, 24), Look.px(a, two ? 12 : 9));
        GradientDrawable bg = Look.round(a, Look.RAISED, two ? 22 : 29);
        bg.setStroke(Math.max(1, Look.px(a, 1)), Look.KEY);
        p.setBackground(bg);
        p.setElevation(Look.px(a, 14));
        TextView disc = new TextView(a);
        disc.setTextColor(Look.WHITE);
        disc.setTextSize(TypedValue.COMPLEX_UNIT_PX, Look.px(a, Look.text(a, who != null ? 17 : 22)));
        disc.setTypeface(Look.font(who != null ? 700 : 800));
        disc.setGravity(Gravity.CENTER);
        disc.setIncludeFontPadding(false);
        if (who != null) {
            String n = who.trim();
            disc.setText(n.isEmpty() ? "?" : n.substring(0, 1).toUpperCase(java.util.Locale.ROOT));
            disc.setBackground(Look.oval(whoColor));
        } else if (k == PAD) { // a controller's own mark, in the warning's colour
            int pad = Look.px(a, 9);
            disc.setBackground(new android.graphics.drawable.LayerDrawable(new android.graphics.drawable.Drawable[]{
                    Look.oval(Look.AMBER_BG), Icons.draw(Icons.I.PAD, Look.AMBER)}));
            ((android.graphics.drawable.LayerDrawable) disc.getBackground()).setLayerInset(1, pad, pad, pad, pad);
        } else if (k == WARN) {
            disc.setText("!");
            disc.setTextColor(Look.AMBER);
            disc.setBackground(Look.oval(Look.AMBER_BG));
        } else {
            int pad = Look.px(a, 10);
            Icons.Icon icon = k == OK ? Icons.I.CHECK : Icons.I.INFO;
            disc.setBackground(new android.graphics.drawable.LayerDrawable(new android.graphics.drawable.Drawable[]{
                    Look.oval(k == OK ? Look.GREEN_BG : Look.KEY), Icons.draw(icon, k == OK ? Look.GREEN : Look.LAVENDER)}));
            ((android.graphics.drawable.LayerDrawable) disc.getBackground()).setLayerInset(1, pad, pad, pad, pad);
        }
        p.addView(disc, new LinearLayout.LayoutParams(Look.px(a, 40), Look.px(a, 40)));
        float most = WIDTH - 14 - 40 - 12 - 24;
        if (Device.touch(a)) most = Math.min(most, Look.designWidth(a) - 2 * Look.edge(a) - (14 + 40 + 12 + 24)); // an upright screen is narrower
        LinearLayout col = new LinearLayout(a);
        col.setOrientation(LinearLayout.VERTICAL);
        TextView tv = line(a, parts[0], 19, Look.TEXT, two ? 700 : 400, most);
        tv.setMaxLines(2);
        col.addView(tv);
        if (two) {
            TextView more = line(a, parts[1], 17, Look.MUTED, 400, most);
            more.setMaxLines(3);
            Look.lineHeight(more, 1.25f);
            more.setPadding(0, Look.px(a, 3), 0, 0);
            col.addView(more);
        }
        LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tl.leftMargin = Look.px(a, 12);
        p.addView(col, tl);
        return p;
    }

    /** As wide as a corner card at most (PlayingWatch.CARD_W), design px. */
    private static final int WIDTH = 600;

    private static TextView line(Activity a, String s, float size, int color, int weight, float most) {
        TextView tv = new TextView(a);
        tv.setText(s);
        tv.setTextColor(color);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_PX, Look.px(a, Look.text(a, size)));
        tv.setTypeface(Look.font(weight));
        tv.setIncludeFontPadding(false);
        tv.setEllipsize(TextUtils.TruncateAt.END);
        tv.setMaxWidth(Look.px(a, most));
        return tv;
    }
}
