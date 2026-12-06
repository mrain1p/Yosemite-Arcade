package com.yosemite.arcade;

import android.app.Activity;
import android.content.Context;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.graphics.Point;
import android.graphics.Rect;
import android.os.Build;
import android.util.DisplayMetrics;
import android.view.Window;
import android.view.WindowManager;

/**
 * What Yosemite Arcade runs on, asked here and nowhere else: a TV (a remote or a controller, one fixed picture)
 * or something held in the hand (a phone or a tablet: fingers, a screen that turns, folds and has edges).
 *
 * On a TV nothing in this class does anything: sizes come from the display as they always have.
 * In the hand, every screen of ours calls {@link #enter} before it builds its views. That keeps the screen
 * sideways (upright comes screen by screen, as each gets an upright layout), takes the whole display (no
 * system bars, the camera cut-out's side included) and measures the window, which is what a design pixel is
 * worked out from ({@link Look#k}).
 */
final class Device {
    private Device() { }

    private static Boolean tv; // decided once: it cannot change while the app runs
    private static int w, h;   // in the hand: our window in px (0 = not measured yet)

    /**
     * A TV, a TV box or a stick. Anything without a real touch screen counts as one: Android reports "finger" only
     * when a touch screen is there, where many TV boxes running a tablet build declare the touch-screen feature
     * without having one.
     */
    static boolean tv(Context c) {
        Boolean t = tv;
        if (t == null) {
            PackageManager pm = c.getPackageManager();
            Configuration cf = c.getResources().getConfiguration();
            tv = t = (cf.uiMode & Configuration.UI_MODE_TYPE_MASK) == Configuration.UI_MODE_TYPE_TELEVISION
                    || pm.hasSystemFeature(PackageManager.FEATURE_LEANBACK)
                    || pm.hasSystemFeature("amazon.hardware.fire_tv")
                    || cf.touchscreen != Configuration.TOUCHSCREEN_FINGER;
        }
        return t;
    }

    /** A phone or a tablet: used by finger. */
    static boolean touch(Context c) { return !tv(c); }

    /** The device the app runs on, as the player calls it: "this TV", "this tablet" or "this phone". */
    static String here(Context c) { return tv(c) ? "this TV" : tablet(c) ? "this tablet" : "this phone"; }

    /** {@link #here} at the start of a sentence, and the name of the This TV screen: "This TV", "This phone". */
    static String hereCap(Context c) { String h = here(c); return Character.toUpperCase(h.charAt(0)) + h.substring(1); }

    /** "TV", "tablet" or "phone": the noun alone, for text read on ANOTHER device ("the TV", "the phone"). */
    static String kind(Context c) { return tv(c) ? "TV" : tablet(c) ? "tablet" : "phone"; }

    /** A tablet, or a folding phone while it is open (it changes as it folds: ask each time). */
    static boolean tablet(Context c) {
        return touch(c) && c.getResources().getConfiguration().smallestScreenWidthDp >= 600;
    }

    /**
     * The width a screen lays itself out in, in px: the window's, except on a screen of ours built for another
     * width (a Fold opened or closed since), which keeps its own and is scaled to the window (TvActivity.fit).
     * What it builds later then matches what it built first.
     */
    static int width(Context c) {
        int b = built(c);
        return b > 0 ? b : windowWidth(c);
    }

    /**
     * A screen that turns while it runs and keeps its design pixels the size they are sideways when held upright
     * (the game screen: what is drawn over a running game stays readable upright).
     */
    interface LongSide { }

    /**
     * The width design pixels are counted from ({@link Look#k}): {@link #width}, except on a phone or tablet held
     * upright on a {@link LongSide} screen, where it is the window's long side, so a notice, a card or a dialog over
     * the game is the size it is sideways. Sideways and on a TV it is width itself.
     */
    static int unitWidth(Context c) {
        int wd = width(c);
        if (tv(c) || !(activity(c) instanceof LongSide)) return wd;
        int ww = windowWidth(c), wh = windowHeight(c);
        return wh > ww ? wh : wd;
    }

    /** The screen a context belongs to (a dialog's context wraps its screen), or null. */
    private static Activity activity(Context c) {
        for (int i = 0; i < 8 && c != null; i++) {
            if (c instanceof Activity) return (Activity) c;
            if (!(c instanceof android.content.ContextWrapper)) return null;
            c = ((android.content.ContextWrapper) c).getBaseContext();
        }
        return null;
    }

    /** The height a screen lays itself out in, in px (the window's, in the screen's own px when it is scaled). */
    static int height(Context c) {
        int b = built(c), ww = windowWidth(c);
        return b > 0 && b != ww ? Math.round(windowHeight(c) * (float) b / ww) : windowHeight(c);
    }

    /**
     * Real px per px of this screen's own layout: 1, or the window's width over the one it was built for. A
     * position read from the screen (getLocationOnScreen) divided by it is a position in the layout.
     */
    static float scale(Context c) {
        int b = built(c);
        return b > 0 ? windowWidth(c) / (float) b : 1f;
    }

    /**
     * How far a scaled screen (TvActivity.fit) moves up (negative) or back down so the text field being typed in
     * shows whole above the keyboard. Android's own pan works from the field's unscaled place, so on a screen built
     * for another width it stops short (the keyboard covers the field's foot) or goes too far. All in real px on
     * screen, as they are without this move (Android's pan included): the field's top and height, the screen's top,
     * and the part the keyboard leaves visible. The field's foot goes margin above the keyboard; its top never above
     * the visible part; and the screen is never moved down past the visible top (no gap above it).
     */
    static int keyboardPan(float fieldTop, float fieldHeight, float contentTop, int visTop, int visBottom, int margin) {
        float t = visBottom - margin - (fieldTop + fieldHeight); // the foot just above the keyboard
        t = Math.min(t, Math.max(0, visTop - contentTop));     // down only as far as Android moved it up
        t = Math.max(t, visTop - fieldTop);                      // a field taller than the room: its top shows
        return Math.round(t);
    }

    /** Our window's width in real px. */
    static int windowWidth(Context c) {
        return tv(c) || w == 0 ? c.getResources().getDisplayMetrics().widthPixels : w;
    }

    /** Our window's height in real px. */
    static int windowHeight(Context c) {
        return tv(c) || h == 0 ? c.getResources().getDisplayMetrics().heightPixels : h;
    }

    /** In the hand: the window width the screen c was built for, or 0 (a TV, or not one of our screens). */
    private static int built(Context c) {
        return c instanceof TvActivity && touch(c) ? ((TvActivity) c).builtWidth() : 0;
    }

    /** First thing in onCreate of every screen of ours, before any view is built. Does nothing on a TV. */
    static void enter(Activity a) {
        if (tv(a)) return;
        try {
            a.setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE); // sideways, either way up
        } catch (IllegalStateException e) { /* Android 8.0 refuses this for a see-through window: stays as declared */ }
        edges(a.getWindow());
        measure(a);
    }

    /**
     * In the hand, a window of ours takes the whole display: no status or gesture bar (a swipe from the edge
     * shows them for a moment), and the side with the camera cut-out is used too. Pages keep a margin wider
     * than a cut-out is deep. Called again when a window gets the focus back: the bars return with the keyboard.
     */
    static void edges(Window win) {
        if (win == null || tv(win.getContext())) return;
        if (Build.VERSION.SDK_INT >= 28) {
            WindowManager.LayoutParams lp = win.getAttributes();
            if (lp.layoutInDisplayCutoutMode != WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES) {
                lp.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
                win.setAttributes(lp);
            }
        }
        Ui.immersive(win);
    }

    /**
     * A screen of ours was told its configuration changed. On a phone or tablet: measured again, and true when the
     * window is another size now (a folding phone opened or closed, split screen resized). Screens built in one go
     * (the library and the rest) are built again for it; the game screens keep running and size what they open next
     * from the new numbers.
     */
    static boolean resized(Activity a) { return touch(a) && measure(a); }

    /**
     * Measures our window again (a folding phone opened or closed, the window was resized).
     * True: the size is another one now, so a screen built for the old size has to be built again.
     */
    @SuppressWarnings("deprecation")
    static boolean measure(Activity a) {
        if (tv(a)) return false;
        int nw, nh;
        if (Build.VERSION.SDK_INT >= 30) {
            Rect b = a.getWindowManager().getCurrentWindowMetrics().getBounds();
            nw = b.width();
            nh = b.height();
        } else if (a.isInMultiWindowMode()) {
            DisplayMetrics m = a.getResources().getDisplayMetrics();
            nw = m.widthPixels;
            nh = m.heightPixels;
        } else {
            Point p = new Point();
            a.getWindowManager().getDefaultDisplay().getRealSize(p);
            nw = p.x;
            nh = p.y;
        }
        if (nw <= 0 || nh <= 0 || (nw == w && nh == h)) return false;
        boolean first = w == 0;
        w = nw;
        h = nh;
        return !first;
    }
}
