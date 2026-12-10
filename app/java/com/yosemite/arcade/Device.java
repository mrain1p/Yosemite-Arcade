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
 * sideways, or lets it turn with the phone when it has an upright layout ({@link Turning}) or the window is near
 * square (an open folding phone: {@link #square}), takes the whole
 * display (no system bars, the camera cut-out's side included) and measures the window, which is what a design
 * pixel is worked out from ({@link Look#k}).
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

    /**
     * Words that tell how to do something: the remote's or controller's keys on a TV, the finger's in the hand
     * ("OK opens it" / "Tap it to open it"). The one place a page's own text picks between the two.
     */
    static String say(Context c, String keys, String finger) { return tv(c) ? keys : finger; }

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
        TvActivity t = built(c);
        return t != null ? t.layoutWidth() : windowWidth(c);
    }

    /**
     * A screen of ours that may turn with the phone (one with an upright layout): it says so, and in the hand
     * {@link #enter} then lets the phone's own rotation decide. Its design pixel is a fixed size on the glass
     * ({@link #kFor}), so a turn never makes it bigger or smaller: it re-arranges instead (TvActivity.onResize).
     */
    interface Turning { boolean turns(); }

    /** On a phone or tablet: one design pixel is this many dp on a screen that turns (one knob, set by hand). */
    static final float HAND_DP = 0.5f;

    /** The two forms a screen lays itself out in: upright on a phone, and everything else (a TV always). */
    static final int NARROW = 0, WIDE = 2;

    /** Below this many design px wide a screen that turns takes its upright (narrow) form. */
    static final int NARROW_BELOW = 1100;

    /**
     * One design px in real px. On a TV and on a screen that stays sideways: the width over 1920, as always. On a
     * screen that turns: a fixed size on the glass (density x HAND_DP), the same held either way, but never so
     * small that the long side holds more than 1920 design px (a big tablet).
     */
    static float kFor(boolean tv, boolean turns, int w, int h, float density) {
        if (tv || !turns) return w / 1920f;
        return Math.max(density * HAND_DP, Math.max(w, h) / 1920f);
    }

    /** Upright on a phone: a text size from 15 up to 28 design px comes up between 24 and 28 (12 to 14 dp), in the same order (Look.text). */
    static float handText(float size) {
        if (size < 15 || size >= 28) return size;
        return 24 + (size - 15) * 4 / 13f;
    }

    /** The form for a window this many design px wide, whatever its height (a dialog's card or sheet). */
    static int formFor(float designWidth) { return designWidth < NARROW_BELOW ? NARROW : WIDE; }

    /**
     * A window at least this many design px high, and not yet FULL_WIDTH across, also takes the upright form: an
     * open folding phone, a tablet held upright. The TV's layout shown there was the whole 1920 squeezed into
     * 700 to 850 dp, everything a fifth smaller than on a phone held sideways; the upright layouts count their
     * tiles from the width (Device.grid), so they fill it instead. A phone held sideways is wide but short, and
     * keeps the TV's layout.
     */
    static final int TALL_FROM = 1100, FULL_WIDTH = 1900;

    /** The form for a window this many design px wide and high: upright on a phone, and on a window that is tall too. */
    static int formFor(float designWidth, float designHeight) {
        if (designWidth < NARROW_BELOW) return NARROW;
        return designHeight >= TALL_FROM && designWidth < FULL_WIDTH ? NARROW : WIDE;
    }

    /**
     * The width in px a screen lays itself out in, for its form: narrow takes the window as it is; wide is always
     * 1920 design px (the TV's layouts assume it), shown scaled to the window (TvActivity.fit).
     */
    static int layoutWidth(int form, int windowW, float k) {
        return form == NARROW ? windowW : Math.round(1920 * k);
    }

    /**
     * Upright on a phone, the few tile families every grid and line of tiles is counted with: {narrowest a tile
     * may be, the gap between two, fewest to a line}, in design px. COVER: a game's cover (three to a line on any
     * phone); WIDE_COVER: a console's own grid whose boxes are wider than tall (N64, SNES: two); CARD: a console,
     * a collection's banner (two); WIDE_CARD: a card laid out sideways, art beside words and buttons (one).
     */
    static final int[] COVER = {170, 24, 3}, WIDE_COVER = {260, 24, 2}, CARD = {280, 24, 2}, WIDE_CARD = {560, 24, 1};

    /** The cover family for a grid of boxes this shape (width / height): wide boxes two to a line, others three. */
    static int[] coverFamily(float shape) { return shape >= 1.2f ? WIDE_COVER : COVER; }

    /**
     * A line of tiles across room (any unit): {how many, each one's width}. As many as fit at least minW wide, gap
     * apart, never fewer than minCols, sharing the line, so they fill it and never overlap. The one rule for every
     * count of tiles by width: the upright grids and lines of tiles, and a grid by finger held sideways (minCols 2,
     * its tiles keep their own width there and the spare room goes between them).
     */
    static int[] grid(int room, int minW, int gap, int minCols) {
        int cols = Math.max(Math.max(1, minCols), (room + gap) / Math.max(1, minW + gap));
        return new int[]{cols, Math.max(1, (room - (cols - 1) * gap) / cols)};
    }

    /** The same for a tile family (COVER, CARD, ...) at s px per design px. */
    static int[] grid(int room, int[] family, float s) {
        return grid(room, Math.round(family[0] * s), Math.round(family[1] * s), family[2]);
    }

    /**
     * A list page's grid by finger (BrowseUi.AutoGrid), room px across inside its padding: {columns, each column's
     * width, the space between two columns, the tiles' width (-1: sideways, the owner's own)}. Sideways (family
     * null): as many colW columns as fit gap apart, at least two. Upright: tiles of the family fill the line at s px
     * per design px (grid), each column the tile plus ring px of room on each side, so the family's gap lies
     * between the tiles themselves.
     */
    static int[] cells(int room, int colW, int gap, int[] family, int ring, float s) {
        if (family == null) return new int[]{grid(room, colW, gap, 2)[0], colW, gap, -1};
        int[] g = grid(room - 2 * ring, family, s);
        return new int[]{g[0], g[1] + 2 * ring, Math.round(family[1] * s) - 2 * ring, g[1]};
    }

    /**
     * A finger's move across a page of pages (a manual, screenshots), from where it went down, in px: 1 (it went
     * left: the next one), -1 (it went right: the one before), or 0 (shorter than min, or more up and down than across).
     */
    static int swipeStep(float dx, float dy, float min) {
        if (Math.abs(dx) < min || Math.abs(dx) < 1.5f * Math.abs(dy)) return 0;
        return dx < 0 ? 1 : -1;
    }

    /**
     * Which of a page's marked views a turn keeps in sight (Look.anchor): the first whose foot is below the top
     * of what shows (scrollY), in the order given (top to bottom). -1 when none is, and at the very top (scrollY 0):
     * a page at its top stays at its top, whatever is above its first marked view (the Consoles tab's Sort and Filter
     * are taller upright, so keeping its first card in place scrolled them half under the top bar).
     */
    static int anchorOf(int[] tops, int[] bottoms, int scrollY) {
        if (scrollY <= 0) return -1;
        int best = -1;
        for (int i = 0; i < tops.length; i++) {
            if (bottoms[i] <= scrollY) continue;
            if (best < 0 || tops[i] < tops[best]) best = i;
        }
        return best;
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
        TvActivity t = built(c);
        int b = t != null ? t.layoutWidth() : 0, ww = windowWidth(c);
        // (upright on a phone, a screen's Back bar along the top and the tabs it keeps along the bottom are not the
        // page's room: TvActivity.backRoom, tabRoom)
        return b > 0 && b != ww ? Math.round(windowHeight(c) * (float) b / ww) : windowHeight(c) - (t != null ? t.backRoom() + t.tabRoom() : 0);
    }

    /**
     * Real px per px of this screen's own layout: 1, or the window's width over the one it was built for. A
     * position read from the screen (getLocationOnScreen) divided by it is a position in the layout.
     */
    static float scale(Context c) {
        TvActivity t = built(c);
        return t != null ? windowWidth(c) / (float) t.layoutWidth() : 1f;
    }

    /**
     * In the hand: the design pixel of a screen that turns (and of a dialog over one), or 0 for every other
     * context (a TV, a screen that stays sideways, the game screen), which counts from its width (Look.k).
     */
    static float turningK(Context c) {
        if (tv(c)) return 0;
        Activity a = c instanceof Activity ? (Activity) c : activity(c);
        if (!(a instanceof TvActivity) || !((TvActivity) a).turns()) return 0;
        if (a == c) return ((TvActivity) a).builtK();
        return kFor(false, true, windowWidth(c), windowHeight(c), c.getResources().getDisplayMetrics().density);
    }

    /**
     * The design pixel a dialog decides its shape by (Dlg's sheet or card), or 0 for "always the card": over a screen
     * that turns, its own (turningK); over the game screen held upright (LongSide), the one counted from the long side,
     * so a dialog over an upright game is a sheet along the bottom as on the other upright screens. A TV: 0.
     */
    static float sheetK(Context c) {
        float t = turningK(c);
        if (t > 0 || tv(c) || !(activity(c) instanceof LongSide)) return t;
        int ww = windowWidth(c), wh = windowHeight(c);
        return wh > ww ? wh / 1920f : 0;
    }

    /**
     * The game screen's loading and problem pages (StreamScreens.Launch): where their parts go, in design px
     * {width, height, x, y} (a width or height of WRAP_CONTENT: as big as it needs): the status pill, the cover, the
     * steps' column, the problem's cover and the problem's column. Sideways: the boards' places. Upright on a phone designW wide: one column 40 in from each
     * side, each cover centred above its column.
     */
    static float[][] launchPlaces(boolean up, int designW) {
        final float wrap = android.view.ViewGroup.LayoutParams.WRAP_CONTENT;
        if (!up) return new float[][]{{wrap, 62, 96, 40}, {300, 420, 96, 196}, {1400, wrap, 444, 150}, {260, 364, 96, 120}, {1420, wrap, 404, 120}};
        final int edge = 40;
        float colW = designW - 2 * edge;
        return new float[][]{{wrap, 62, edge, 40}, {240, 336, (designW - 240) / 2f, 128}, {colW, wrap, edge, 128 + 336 + 40},
                {200, 280, (designW - 200) / 2f, 100}, {colW, wrap, edge, 100 + 280 + 40}};
    }

    /**
     * The party screen upright on a phone designW design px wide: its four people tiles {width, height, camera
     * stage height, tiles per line}, gap apart between the edges. Two to a line, the board's tile shape (302 x 262,
     * the camera 178 of it); while the keyboard is up (typing), all four on one line, smaller, so the chat keeps room.
     */
    static float[] partyTiles(float designW, int edge, float gap, boolean typing) {
        int per = typing ? 4 : 2;
        float w = (designW - 2 * edge - (per - 1) * gap) / per, h = w * 262f / 302f;
        return new float[]{w, h, h * 178f / 262f, per};
    }

    /** A drag along a slider's bar: x px from its left end, of width px, as a level in tens (0 to 10). */
    static int sliderTens(float x, int width) {
        if (width <= 0) return 0;
        return Math.max(0, Math.min(10, Math.round(x / width * 10)));
    }

    /**
     * The form a context lays itself out in: WIDE on a TV and on every screen that stays sideways; on a screen
     * that turns (and a dialog over one), NARROW while it is held upright on a phone.
     */
    static int form(Context c) {
        if (tv(c)) return WIDE;
        Activity a = c instanceof Activity ? (Activity) c : activity(c);
        if (a instanceof TvActivity) {
            TvActivity t = (TvActivity) a;
            if (a == c || !t.turns()) return t.form();
            return formFor(windowWidth(c) / turningK(c), windowHeight(c) / turningK(c));
        }
        return WIDE;
    }

    /** Upright on a phone: how tall the tabs along the bottom of the screen c belongs to are, in design px (0: none). */
    static int tabsHeight(Context c) {
        Activity a = c instanceof Activity ? (Activity) c : activity(c);
        return a instanceof TvActivity && !tv(c) ? ((TvActivity) a).tabsHeight() : 0;
    }

    /**
     * How high the keyboard stands over a full-screen window, in px (0 when it is down, or when what is there is
     * a navigation bar or a gap rather than a keyboard). Android 11+ says it; before, the part the window has
     * visible tells.
     */
    static int keyboardHeight(android.view.View r) {
        int k, h = r.getHeight();
        if (Build.VERSION.SDK_INT >= 30) {
            android.view.WindowInsets in = r.getRootWindowInsets();
            k = in == null ? 0 : in.getInsets(android.view.WindowInsets.Type.ime()).bottom;
        } else {
            Rect f = new Rect();
            r.getWindowVisibleDisplayFrame(f);
            int[] at = new int[2];
            r.getLocationOnScreen(at);
            k = at[1] + h - f.bottom;
        }
        return k < h / 6 ? 0 : k;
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

    /**
     * Upright on a phone: how far down a camera cut-out in the top left corner reaches, in px (0: none there, or
     * Android before 10, which only says so once the window is up). The Back bar's arrow starts below it.
     */
    static int cutTopLeft(Activity a, int reach) {
        if (Build.VERSION.SDK_INT < 29) return 0;
        android.view.DisplayCutout cut = a.getWindowManager().getDefaultDisplay().getCutout();
        if (cut == null) return 0;
        int down = 0;
        for (Rect r : cut.getBoundingRects()) if (r.left < reach && r.top <= 0) down = Math.max(down, r.bottom);
        return down;
    }

    /** Our window's width in real px. */
    static int windowWidth(Context c) {
        return tv(c) || w == 0 ? c.getResources().getDisplayMetrics().widthPixels : w;
    }

    /** Our window's height in real px. */
    static int windowHeight(Context c) {
        return tv(c) || h == 0 ? c.getResources().getDisplayMetrics().heightPixels : h;
    }

    /** In the hand: c when it is one of our screens (its layout width is its own), or null (a TV, or any other context). */
    private static TvActivity built(Context c) {
        return c instanceof TvActivity && touch(c) && ((TvActivity) c).builtWidth() > 0 ? (TvActivity) c : null;
    }

    /**
     * First thing in onCreate of every screen of ours, before any view is built. On a TV it only keeps the screen
     * sideways (turn): the manifest gives each screen's hand-held way up, so it no longer does that for a TV.
     */
    static void enter(Activity a) {
        if (tv(a)) {
            turn(a);
            return;
        }
        boolean turns = a instanceof Turning && ((Turning) a).turns();
        edges(a.getWindow());
        measure(a);
        turn(a);
        // a screen that stays sideways, opened while the phone is still upright (from one that turns): measured
        // as it will be once Android has turned it, so it is not built upright and then blown up
        if (!turns && !square(a) && a instanceof TvActivity && h > w && !a.isInMultiWindowMode()) {
            int t = w;
            w = h;
            h = t;
        }
    }

    /**
     * A window this near to square counts as square: its long side at most this many times its short side. An open
     * folding phone's inner screen is 1.1 to 1.25 (an open Galaxy Z Fold 3 or 4: 1.249); a 4:3 tablet is 1.33, a
     * closed Fold or a phone over 2. Upright or sideways, a 1920 design px wide layout is about the same size there.
     */
    static final float NEAR_SQUARE = 1.3f;

    /** A window w x h px is near square (NEAR_SQUARE): an open folding phone. */
    static boolean nearSquare(int w, int h) {
        if (w <= 0 || h <= 0) return false;
        return Math.max(w, h) <= NEAR_SQUARE * Math.min(w, h);
    }

    /**
     * In the hand: our window is near square (an open folding phone, or split screen that happens to be). Every screen
     * of ours turns freely there, because a sideways layout is about the same size held upright. Never on a TV.
     */
    static boolean square(Context c) {
        return !tv(c) && nearSquare(windowWidth(c), windowHeight(c));
    }

    /**
     * The way a screen of ours may be held: on a TV sideways, always; in the hand free (as the phone's own rotation
     * lock says) for a screen with an upright layout and on a near-square window, otherwise sideways, either way up.
     * The manifest declares the hand-held value of each screen (fullUser for one that turns, sensorLandscape for one
     * that doesn't), so on a phone a screen opens the way it ends and this changes nothing at onCreate.
     */
    static int orientationFor(boolean tv, boolean turns, boolean square) { return orientationFor(tv, turns, square, false); }

    /**
     * The same, with held: the screen holds itself sideways for a while (a trailer playing full screen in the hand,
     * TvActivity.heldSideways), on any window, a near-square one too; it turns back to its own way when that ends.
     */
    static int orientationFor(boolean tv, boolean turns, boolean square, boolean held) {
        if (tv) return ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE;
        if (held) return ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE;
        return turns || square ? ActivityInfo.SCREEN_ORIENTATION_FULL_USER : ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE;
    }

    /**
     * Asks Android for the way this screen may be held now (orientationFor), only when that is not what it asked
     * already. Called when a screen is made, when its window changes (a Fold opened or closed: a screen that stays
     * sideways turns sideways again once the Fold is closed upright) and when it comes back to the front (a Fold
     * closed while it was behind another), and when a screen starts or stops holding itself sideways
     * (TvActivity.heldSideways). On a TV it keeps every screen sideways, as the manifest once did.
     */
    static void turn(Activity a) {
        boolean tv = tv(a);
        int want = orientationFor(tv, !tv && a instanceof Turning && ((Turning) a).turns(), square(a),
                !tv && a instanceof TvActivity && ((TvActivity) a).heldSideways());
        if (a.getRequestedOrientation() == want) return;
        try {
            a.setRequestedOrientation(want);
        } catch (IllegalStateException e) { /* Android 8.0 refuses this for a see-through window: stays as declared */ }
    }

    /**
     * In the hand: the window c belongs to keeps Android's navigation bar (Back, Home), as every screen for browsing
     * does (TvActivity.keepsBack) and a dialog over one. A game, the controller screen, a trailer playing full screen
     * and RomM's website take the whole display. Never on a TV.
     */
    static boolean keepsBack(Context c) {
        if (tv(c)) return false;
        Activity a = c instanceof Activity ? (Activity) c : activity(c);
        return a instanceof TvActivity && ((TvActivity) a).keepsBack();
    }

    /**
     * In the hand, a window of ours takes the whole display: no status or gesture bar (a swipe from the edge
     * shows them for a moment), and the side with the camera cut-out is used too. Pages keep a margin wider
     * than a cut-out is deep. Called again when a window gets the focus back: the bars return with the keyboard.
     * A screen for browsing keeps the navigation bar (keepsBack, Ui.browsing): Back is always in reach there.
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
        if (keepsBack(win.getContext())) Ui.browsing(win); else Ui.immersive(win);
    }

    /**
     * A screen of ours was told its configuration changed. On a phone or tablet: measured again, and true when the
     * window is another size now (a folding phone opened or closed, split screen resized). Screens built in one go
     * (the library and the rest) are never built again for it: TvActivity scales them to the new width, and one that
     * turns re-arranges what it has (onResize); the game screens keep running and size what they open next from the
     * new numbers.
     */
    static boolean resized(Activity a) { return touch(a) && measure(a); }

    /**
     * Measures our window again (a folding phone opened or closed, the window was resized).
     * True: the size is another one now, so a screen built for the old size has to follow it (scaled or re-arranged).
     */
    @SuppressWarnings("deprecation")
    static boolean measure(Activity a) {
        if (tv(a)) return false;
        int nw, nh;
        boolean bar = keepsBack(a); // the navigation bar stays: the window's content ends where that bar begins
        if (Build.VERSION.SDK_INT >= 30) {
            android.view.WindowMetrics wm = a.getWindowManager().getCurrentWindowMetrics();
            Rect b = wm.getBounds();
            nw = b.width();
            nh = b.height();
            if (bar && !a.isInMultiWindowMode()) {
                android.graphics.Insets in = wm.getWindowInsets().getInsetsIgnoringVisibility(android.view.WindowInsets.Type.navigationBars());
                nw -= in.left + in.right;
                nh -= in.bottom;
            }
        } else if (a.isInMultiWindowMode()) {
            DisplayMetrics m = a.getResources().getDisplayMetrics();
            nw = m.widthPixels;
            nh = m.heightPixels;
        } else {
            Point p = new Point();
            if (bar) a.getWindowManager().getDefaultDisplay().getSize(p); // (the display without its navigation bar)
            else a.getWindowManager().getDefaultDisplay().getRealSize(p);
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
