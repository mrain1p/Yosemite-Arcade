package com.yosemite.arcade;

import android.app.Activity;
import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * Short messages in the lower left ("Saved", "Sam let you in"): the redesign's toast pill, one at a time. It sits on
 * the window (screens that rebuild their content don't wipe it), above an open dialog, and follows you to the next of
 * our screens when one was shown just before the screen changed. With none of our screens in front (a background
 * service, a screen that just closed) Android's own toast is used. A phone's game or controller screen shows it in its
 * message strip instead (PhoneNotes), never over the controller.
 */
final class Toasts {
    static final int INFO = 0, OK = 1, WARN = 2;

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

    static void show(final Context c, final CharSequence text, final int kind, final long ms) {
        if (Looper.myLooper() != Looper.getMainLooper()) { MAIN.post(() -> show(c, text, kind, ms)); return; }
        Activity a = activity(c);
        if (a == null && c instanceof Activity && Ui.alive((Activity) c)) { keep(c, text, kind, ms); return; }
        if (a == null) { system(c, text, ms); return; }
        UiSounds.popup(a, false);
        place(a, null, text, kind, null, 0, ms);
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
        keptMs = ms;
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
        place(a, null, text, INFO, name, color, 3000);
    }

    /** On a given layer of a screen (Overlays.notice: the website and stream screens). */
    static void show(Activity a, FrameLayout root, CharSequence text, long ms, int kind) {
        if (!Ui.alive(a)) { system(a, text, ms); return; }
        UiSounds.popup(a, false);
        place(a, root, text, kind, null, 0, ms);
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
     */
    private static Activity activity(Context c) {
        Activity f = PlayingWatch.front();
        if (f != null && !Ui.alive(f)) f = null;
        if (c instanceof Activity) {
            Activity a = (Activity) c;
            if (Ui.alive(a) && (a == f || a.hasWindowFocus() || Dlg.topFor(a) != null)) return a;
        }
        return f;
    }

    private static void system(Context c, CharSequence text, long ms) {
        Context app = c != null ? c.getApplicationContext() : PlayingWatch.front() != null ? PlayingWatch.front().getApplicationContext() : null;
        if (app == null) return;
        android.widget.Toast.makeText(app, text, ms > 2500 ? android.widget.Toast.LENGTH_LONG : android.widget.Toast.LENGTH_SHORT).show();
    }

    private static void hide() {
        MAIN.removeCallbacks(hide);
        MAIN.removeCallbacks(late); // (one at a time: a newer toast replaces one still waiting for a screen)
        keptFor = null;
        carriedFrom = null;
        View v = view;
        view = null;
        if (v != null && v.getParent() instanceof ViewGroup) ((ViewGroup) v.getParent()).removeView(v);
    }

    private static void place(Activity a, FrameLayout on, CharSequence t, int k, String who, int whoColor, long ms) {
        FrameLayout root = on;
        Dlg d = Dlg.topFor(a);
        if (d != null) root = d.root(); // readable above the dialog
        else if (a instanceof PhoneNotes.Owner && ((PhoneNotes.Owner) a).notes() != null) {
            // a phone's game or controller screen: its one message strip, never over the controller or its bar
            hide();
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
        hide();
        text = t;
        kind = k;
        person = who;
        personColor = whoColor;
        endsAt = System.currentTimeMillis() + ms;
        view = pill(a, t, k, who, whoColor);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM | Gravity.START);
        lp.leftMargin = Look.px(a, Look.edge(a));
        lp.bottomMargin = Look.px(a, Look.noticeBottom(a));
        root.addView(view, lp);
        MAIN.postDelayed(hide, ms);
    }

    /** 58 high (grows for a second line), raised, a disc with what kind of news it is, then the text. */
    private static View pill(Activity a, CharSequence t, int k, String who, int whoColor) {
        LinearLayout p = new LinearLayout(a);
        p.setGravity(Gravity.CENTER_VERTICAL);
        p.setFocusable(false);
        p.setMinimumHeight(Look.px(a, 58));
        p.setPadding(Look.px(a, 10), Look.px(a, 9), Look.px(a, 22), Look.px(a, 9));
        p.setBackground(Look.round(a, Look.RAISED, 29));
        p.setElevation(Look.px(a, 10));
        View disc;
        if (who != null) {
            TextView initial = new TextView(a);
            String n = who.trim();
            initial.setText(n.isEmpty() ? "?" : n.substring(0, 1).toUpperCase(java.util.Locale.ROOT));
            initial.setTextColor(Look.WHITE);
            initial.setTextSize(TypedValue.COMPLEX_UNIT_PX, Look.px(a, Look.text(a, 17))); // (upright: the text floor)
            initial.setTypeface(Look.font(700));
            initial.setGravity(Gravity.CENTER);
            initial.setIncludeFontPadding(false);
            initial.setBackground(Look.oval(whoColor));
            disc = initial;
        } else {
            ImageView iv = new ImageView(a);
            Icons.Icon icon = k == OK ? Icons.I.SAVE : k == WARN ? Icons.I.WIFI : Icons.I.INFO;
            int color = k == OK ? Look.GREEN : k == WARN ? Look.AMBER : Look.LAVENDER;
            iv.setImageDrawable(Icons.draw(icon, color));
            int pad = Look.px(a, 9);
            iv.setPadding(pad, pad, pad, pad);
            iv.setBackground(Look.oval(k == OK ? Look.GREEN_BG : k == WARN ? Look.AMBER_BG : Look.KEY));
            disc = iv;
        }
        p.addView(disc, new LinearLayout.LayoutParams(Look.px(a, 40), Look.px(a, 40)));
        TextView tv = new TextView(a);
        tv.setText(t);
        tv.setTextColor(Look.TEXT);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_PX, Look.px(a, Look.text(a, 19)));
        tv.setTypeface(Look.font(400));
        tv.setIncludeFontPadding(false);
        tv.setMaxLines(2);
        tv.setEllipsize(TextUtils.TruncateAt.END);
        float most = 1100 - 10 - 40 - 12 - 22;
        if (Device.touch(a)) most = Math.min(most, Look.designWidth(a) - 2 * Look.edge(a) - (10 + 40 + 12 + 22)); // an upright screen is narrower
        tv.setMaxWidth(Look.px(a, most));
        LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tl.leftMargin = Look.px(a, 12);
        p.addView(tv, tl);
        return p;
    }
}
