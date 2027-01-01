package com.yosemite.arcade;

import android.animation.ObjectAnimator;
import android.animation.TimeInterpolator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.graphics.drawable.StateListDrawable;
import android.view.View;
import android.view.animation.PathInterpolator;
import android.widget.HorizontalScrollView;
import android.widget.ScrollView;
import android.widget.TextView;

/**
 * The redesign's shared look (canvas "Yosemite Arcade redesign review"): colours, type, motion and the focus ring.
 * Static and Context-based, so the dp screens (Ui), the overlays and the stream screens use it without a LibraryUi.
 * Sizes are design px at 1920 wide: px(v) = round(v * window width / 1920) (see k).
 */
final class Look {
    private Look() { }

    // ---- surfaces and text
    static final int PANEL_SOLID = 0xFF100D16;
    static final int PAGE = 0xFF0C0B0F, PAGE_DARK_TEXT = 0xFF141118, CARD = 0xFF18151D, RAISED = 0xFF2A2534,
            KEY = 0xFF342E3F, DEEP = 0xFF463E55, HBAR_LINE = 0xFF26202D, OROW = 0xFF100E13, OROW_SEG = 0xFF1D1923,
            STICK_BASE = 0xFF1A1720, TEXT = 0xFFF5F3F8, SOFT = 0xFFECE8F3, MUTED = 0xFFADA5BB, DIM = 0xFF8C8499,
            FAINT = 0xFF5C536B, RADIO_RING = 0xFF6A5A88, WHITE = 0xFFFFFFFF;

    // ---- accents
    // the accent family follows Settings > Home & library > Accent color (applyAccent): not final on purpose, and read
    // from here where it is used (a copy in another class's static would keep the old colour)
    static int ACCENT = 0xFF9205F2, LAVENDER = 0xFFC08CFF, PRIMARY_A = 0xFFB13BFF, PRIMARY_B = 0xFF9205F2,
            PRIMARY_C = 0xFF7A03CF, PRIMARY_GLOW = 0x739205F2;
    static final int PRIMARY_HILITE = 0x38FFFFFF, GREEN = 0xFF3DDC97,
            GREEN_TEXT = 0xFF06251A, GREEN_BG = 0xFF1C3A2E, GREEN_GLOW = 0x473DDC97, RED = 0xFFFF6B81, RED_BG = 0xFF3A1422,
            RED_LINE = 0xFF4A1A2C, ERROR_ROW = 0xFF2A1420, AMBER = 0xFFFFB86B, AMBER_BG = 0xFF3A2A12,
            BLUE = 0xFF6FB6FF, PINK = 0xFFFF8FB1;

    // ---- seats and avatars
    static final int P1 = 0xFF9205F2, P2 = 0xFF2F7BF6, P3 = 0xFF1FA97A, P4 = 0xFFFFB86B;
    static final int[] SEATS = {P1, P2, P3, P4};
    /** Avatar colours for people who aren't seated: picked by a hash of the name. */
    static final int[] FACES = {PINK, BLUE, LAVENDER, P2, P3, P4};

    // ---- translucent
    static final int SCRIM = 0xB30C0A10, CARD_96 = 0xF517131F, CARD_92 = 0xEB17131F, CARD_85 = 0xD917131F,
            PANEL_97 = 0xF716121E, PANEL_OPAQUE = 0xFF16121E, BADGE_BG = 0xD10C0A10, VEIL_LABEL = 0xD90C0A10,
            CONSOLE_TAG = 0xBF0C0A10, HERO_CHIP = 0x990C0A10, WHITE_14 = 0x24FFFFFF, WHITE_12 = 0x1FFFFFFF,
            TRACK_18 = 0x2EFFFFFF, TRACK_25 = 0x40FFFFFF, TIMER_TRACK = 0x0FFFFFFF;
    /** The colour the see-through veils above are made of (the design's page, #0C0A10), and a light grey for quiet text. */
    static final int VEIL = 0xFF0C0A10, QUIET_TEXT = 0xFFCDC8D4;

    /** That colour at that opacity (0..255): a theme colour made see-through here, never a hand-written copy (P4). */
    static int alpha(int c, int a) { return (Math.max(0, Math.min(255, a)) << 24) | (c & 0x00FFFFFF); }

    // ---- motion
    static final TimeInterpolator EASE = new PathInterpolator(.25f, .1f, .25f, 1f); // CSS "ease"
    static final int FOCUS_MS = 120, SCROLL_MS = 180, HOLD_MS = 600;
    static final float FOCUS_SCALE = 1.03f;
    static final float DIM_ROW = .40f, DIM_TILE = .45f;
    /**
     * The TV-safe area (overscan). Many TVs zoom the picture a little and lose its edges, so on a TV everything that
     * must be seen or pressed (text, buttons, rows, bars, corner cards, toasts, camera tiles, the game menu, dialogs, the
     * stream's stats) keeps SAFE_X design px from the left and right and SAFE_Y from the top and bottom. Measured on
     * Michael's LG (2026-12-10, coloured bands from each edge): it cuts 16 to 24 px on every side; 40 / 32 is that and a buffer.
     * (0.27.49 took Google's 5%, 96 / 54: four times the cut, and every page lost room for it. The real fault then was
     * one camera tile 14 px from the edge.) Backgrounds, backdrops, the game's picture and full-bleed art still fill the screen; a
     * row that scrolls sideways may run past it, its focused item inside (scrollIntoView). Phones and tablets keep their
     * own insets: safeX / safeY give a TV's floor only on a TV.
     * The safe line is a floor, never added to a margin a screen already has: what sits further in than it on a phone
     * stays where it is, and a button or row's own face (not the focus ring around it, Look.inset) lies on the line, not
     * the ring. Nothing gets an empty band wider than the safe area itself.
     * Each TV cuts its own amount, so a player can move the line (Settings › Streaming & picture › Screen edges,
     * ScreenEdgesActivity), within EDGE_MIN to EDGE_X_MAX / EDGE_Y_MAX. The values in force are not final on purpose: set only
     * by setEdges (at the process's start, ArcadeApp, and when the setting is saved, Store.setEdges), and read from here
     * where they are used, never copied into another static. A screen built before a change keeps its old line until
     * it is built again (the library and Settings do that as they come back to the front).
     */
    static final int EDGE_X = 40, EDGE_Y = 32, EDGE_X_MAX = 96, EDGE_Y_MAX = 72, EDGE_STEP = 4;
    /**
     * The least the line may be, and how far inside it Screen edges draws its marks: a focus ring's room (Look.inset, 7)
     * and a pixel. The player puts the marks on what the TV still shows; the line keeps this much more, so a focused
     * button's ring is never the part cut off (the LG's 24 px cut and its 32 px line).
     */
    static final int EDGE_MIN = 8;
    static int SAFE_X = EDGE_X, SAFE_Y = EDGE_Y;
    /**
     * A TV page's hints bar (the keys along the bottom), its keys (38 high) centred in it: inside the safe line, so a
     * larger SAFE_Y makes it taller (100 at the default; hintsFor). LibraryUi.hints.
     */
    static int HINTS_H = hintsFor(EDGE_Y);
    static final int SCROLL_TOP = 150; // the focused row stays below this and above SCROLL_BOTTOM (design px)
    static int SCROLL_BOTTOM = 1080 - HINTS_H - 14;

    /** The hints bar's height for a safe line safeY from the bottom: its centred keys (38) end on it, 100 at the least. */
    static int hintsFor(int safeY) { return Math.max(100, 2 * safeY + 36); }

    /** A side margin as stored or nudged, within EDGE_MIN to EDGE_X_MAX. */
    static int edgeX(int x) { return Math.max(EDGE_MIN, Math.min(EDGE_X_MAX, x)); }

    /** A top and bottom margin as stored or nudged, within EDGE_MIN to EDGE_Y_MAX. */
    static int edgeY(int y) { return Math.max(EDGE_MIN, Math.min(EDGE_Y_MAX, y)); }

    /** The TV-safe line now in force (design px from the sides, from the top and bottom), and what follows from it. */
    static void setEdges(int x, int y) {
        SAFE_X = edgeX(x);
        SAFE_Y = edgeY(y);
        HINTS_H = hintsFor(SAFE_Y);
        SCROLL_BOTTOM = 1080 - HINTS_H - 14;
    }

    /** The line in force as one number: a screen that changes when it moves keeps the one it was built to. */
    static int edges() { return SAFE_X * 1000 + SAFE_Y; }

    /** The line as this device keeps it (Store.edgeX / edgeY): once, as the process starts (ArcadeApp). */
    static void loadEdges(Context c) {
        Store s = new Store(c);
        setEdges(s.edgeX(), s.edgeY());
    }

    /** m design px from the left or right edge, at least SAFE_X on a TV. */
    static int safeX(Context c, float m) { return Math.round(Device.tv(c) ? Math.max(m, SAFE_X) : m); }

    /** m design px from the top or bottom edge, at least SAFE_Y on a TV. */
    static int safeY(Context c, float m) { return Math.round(Device.tv(c) ? Math.max(m, SAFE_Y) : m); }

    /**
     * One design px in real px. The one size rule: screens are drawn 1920 design px wide, so this is the width
     * our screens have, over 1920 (on a TV the display's width, in the hand our window's: Device). How tall a
     * screen is in design px follows from its shape: 1080 on a TV, less on a sideways phone, more on an open
     * folding one. A page takes the height there is; nothing may assume 1080. The game screen held upright
     * counts from its long side (Device.unitWidth), so what is drawn over the game keeps its sideways size.
     */
    static float k(Context c) {
        float t = Device.turningK(c); // in the hand, a screen that turns: a fixed size on the glass (Device.kFor)
        return t > 0 ? t : Device.unitWidth(c) / 1920f;
    }

    /** How wide the window is in design px (1920 sideways; less on the game screen held upright). */
    static float designWidth(Context c) { return Device.windowWidth(c) / k(c); }

    /**
     * How wide the page is in design px: 1920 on a TV and on every wide screen (shown scaled to the window), the
     * window's own width upright on a phone (twice its dp: 720 on a 360 dp phone, 822 on a 411 dp one; about 690 on a closed Fold).
     */
    static float dw(Context c) { return Device.width(c) / k(c); }

    /** The form the page lays itself out in: Device.WIDE (a TV always) or Device.NARROW (upright on a phone). */
    static int form(Context c) { return Device.form(c); }

    static boolean narrow(Context c) { return Device.form(c) == Device.NARROW; }

    /** The page's side margin in design px: 96 wide (the TV's), 40 upright on a phone. */
    static int edge(Context c) { return narrow(c) ? 40 : 96; }

    /**
     * How far a notice (a toast, a corner card) sits above the bottom, in design px: 120; on a TV above its hints bar
     * (HINTS_H), upright above the bottom tabs.
     */
    static int noticeBottom(Context c) {
        return narrow(c) ? Math.max(120, Device.tabsHeight(c) + 24) : Device.tv(c) ? Math.max(120, HINTS_H + 24) : 120;
    }

    /*
     * Two tap sizes upright on a phone, different on purpose (design px; a design px is half a dp there):
     *
     * HAND_N (80, 40 dp; 47 with its focus ring's room) is the floor of controls that come many to a screen: rows,
     * chips, choice pills, icon buttons, dialog rows and buttons, all through LibraryUi.hand. Each one taller would
     * push a list or a dialog's rows off a phone's screen.
     *
     * TAP_N (88, 44 dp) is for the few controls a screen has one or two of, at its edges and in its bars, which a
     * thumb reaches without looking: the Back bar's arrow, a field you type in and the bar around it (chat, party,
     * search, sign-in), the bottom tabs' floor, a game page's heart, the start screen's cards, the controller screen's
     * buttons. Android's own guide asks 48 dp of these; the 88 was set before the list floor and kept.
     */
    static final int TAP_N = 88, HAND_N = 80;

    /** Upright on a phone, body text is never smaller than this, in design px (Look.text). */
    static final int BODY_N = 28;

    /**
     * A text size in design px as a page shows it: the TV and wide pages keep every size; upright on a phone, text
     * from 15 up to BODY_N comes up between 24 and BODY_N (a TV's 17 or 19 is too small in the hand), keeping
     * the order of sizes. Tiny numbers (badges, the letter slider) and headings stay as they are.
     */
    static float text(Context c, float size) { return narrow(c) ? Device.handText(size) : size; }

    /**
     * Upright on a phone: a line of tiles of a family (Device.COVER, CARD, ...) across the page between its edges,
     * {how many, each one's width} in design px. Wide pages keep their own fixed counts and sizes.
     */
    static int[] grid(Context c, int[] family) {
        return Device.grid((int) (dw(c) - 2 * edge(c)), family, 1f);
    }

    /**
     * Where a page is scrolled to, as one of its marked views (tag set with {@link #mark}) and how far its top is
     * from the top of what shows. A screen that re-arranges (a turn) takes it before and puts it back after
     * ({@link #restore}): by finger nothing has focus to follow, and a raw scroll position lands elsewhere once the
     * page has another height.
     */
    static final class Anchor {
        final Object key;
        final int offset;

        Anchor(Object key, int offset) { this.key = key; this.offset = offset; }
    }

    /** Tags v as a place a turn can come back to (its key: anything with a stable equals, a game id, a row name). */
    static void mark(View v, Object key) { v.setTag(R_ANCHOR, key); }

    private static final int R_ANCHOR = R.id.anchor;

    /** The marked view nearest the top of what sv shows, or null (nothing marked, not laid out, or sv at its very top: it stays there). */
    static Anchor anchor(ScrollView sv) {
        if (sv == null || sv.getChildCount() == 0) return null;
        java.util.ArrayList<View> marked = new java.util.ArrayList<>();
        collect(sv.getChildAt(0), marked);
        if (marked.isEmpty()) return null;
        int[] tops = new int[marked.size()], bottoms = new int[marked.size()];
        for (int i = 0; i < marked.size(); i++) {
            int y = topIn(sv, marked.get(i));
            tops[i] = y;
            bottoms[i] = y + marked.get(i).getHeight();
        }
        int i = Device.anchorOf(tops, bottoms, sv.getScrollY());
        return i < 0 ? null : new Anchor(marked.get(i).getTag(R_ANCHOR), tops[i] - sv.getScrollY());
    }

    /** After the page re-arranged and was laid out: scrolls sv so the anchor's view is where it was. */
    static void restore(final ScrollView sv, final Anchor a) {
        if (sv == null || a == null) return;
        sv.post(() -> {
            if (sv.getChildCount() == 0) return;
            java.util.ArrayList<View> marked = new java.util.ArrayList<>();
            collect(sv.getChildAt(0), marked);
            for (View v : marked) if (a.key.equals(v.getTag(R_ANCHOR))) { sv.scrollTo(0, Math.max(0, topIn(sv, v) - a.offset)); return; }
        });
    }

    private static void collect(View v, java.util.List<View> into) {
        if (v.getVisibility() != View.VISIBLE) return;
        if (v.getTag(R_ANCHOR) != null) into.add(v);
        if (v instanceof android.view.ViewGroup) {
            android.view.ViewGroup g = (android.view.ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) collect(g.getChildAt(i), into);
        }
    }

    private static int topIn(ScrollView sv, View v) {
        Rect r = new Rect(0, 0, 0, 0);
        try { sv.offsetDescendantRectToMyCoords(v, r); } catch (IllegalArgumentException e) { return 0; }
        return r.top;
    }

    /** The line a focused row's bottom stays above, in real px: SCROLL_BOTTOM of a TV's 1080 (above the hints bar), 100 from the bottom anywhere else. */
    static int scrollBottom(Context c) { return Device.tv(c) ? px(c, SCROLL_BOTTOM) : Device.height(c) - px(c, 100); }

    static int px(Context c, float v) { return Math.round(v * k(c)); }

    /**
     * Android's own dp, not design px: for what lies over a web page, the game's picture or the camera (the website
     * view's notes and banners, a phone's note strip, the controller and scanner screens), sized for the glass like
     * Android's own controls rather than for the 1920 grid. Everything on a native screen is px().
     */
    static int dp(Context c, float v) {
        return Math.round(android.util.TypedValue.applyDimension(android.util.TypedValue.COMPLEX_UNIT_DIP, v, c.getResources().getDisplayMetrics()));
    }

    /**
     * Sets the accent family from the stored accent colour (purple keeps the board's exact values; the others
     * get the same lighter / darker steps). Called when a screen is made and on resume: screens built before a
     * change keep their colours until they are made again.
     */
    static void applyAccent(Context c) {
        applyAccent(UiPrefs.accentColor(c));
    }

    /** The family of one accent colour. tools/colours.py works the same steps out for phone.html (a unit test holds the two together). */
    static void applyAccent(int a) {
        if (a == ACCENT) return;
        if (a == 0xFF9205F2) {
            ACCENT = PRIMARY_B = a; LAVENDER = 0xFFC08CFF; PRIMARY_A = 0xFFB13BFF; PRIMARY_C = 0xFF7A03CF; PRIMARY_GLOW = 0x739205F2;
            return;
        }
        ACCENT = PRIMARY_B = a;
        PRIMARY_A = blend(a, WHITE, .2f);
        PRIMARY_C = blend(a, 0xFF000000, .16f);
        PRIMARY_GLOW = 0x73000000 | (a & 0xFFFFFF);
        LAVENDER = blend(a, WHITE, .5f);
    }

    /** 400 regular, 500 medium, 700 bold, 800 extra bold (bold before Android 9). */
    static Typeface font(int weight) {
        if (weight >= 800) return android.os.Build.VERSION.SDK_INT >= 28 ? Typeface.create(Typeface.DEFAULT, 800, false) : Typeface.DEFAULT_BOLD;
        if (weight >= 700) return Typeface.DEFAULT_BOLD;
        if (weight >= 500) return Typeface.create("sans-serif-medium", Typeface.NORMAL);
        return Typeface.create("sans-serif", Typeface.NORMAL);
    }

    /** CSS line-height on a TextView whose text size is already set. */
    static void lineHeight(TextView t, float cssLh) {
        int extra = Math.round(t.getTextSize() * cssLh) - t.getPaint().getFontMetricsInt(null);
        t.setLineSpacing(extra, 1f);
    }

    static void caps(TextView t, float em) {
        t.setAllCaps(true);
        t.setLetterSpacing(em);
    }

    /** A colour at alpha 0x22: icon tiles of row titles, accent-tinted key glyphs. */
    static int tint(int c) {
        return (c & 0x00FFFFFF) | 0x22000000;
    }

    static int face(String name) {
        return FACES[Math.abs((name == null ? "" : name.toLowerCase(java.util.Locale.ROOT)).hashCode() % FACES.length)];
    }

    static GradientDrawable round(Context c, int color, float radius) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(px(c, radius));
        return g;
    }

    static GradientDrawable oval(int color) {
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.OVAL);
        g.setColor(color);
        return g;
    }

    // ---- the focus ring ------------------------------------------------------------------------------------
    // Board: 0 0 0 3px PAGE, 0 0 0 7px #FFF. Every focusable control is laid out 7 px larger on each side than its
    // visible shape; the ring is drawn in that margin, so it never needs room outside the view.

    /** The standard ring: 3 px page-coloured gap, 4 px white. */
    static Drawable control(Context c, Drawable face, float radius) {
        return control(c, face, radius, PAGE, px(c, 3), px(c, 4));
    }

    /** In dialogs and pop-ups: 3 px card-coloured gap, 3 px white. */
    static Drawable controlDlg(Context c, Drawable face, float radius) {
        return control(c, face, radius, CARD, px(c, 3), px(c, 3));
    }

    /** The space a control keeps around its visible shape for the standard ring. */
    static int inset(Context c) { return px(c, 3) + px(c, 4); }

    static int insetDlg(Context c) { return px(c, 3) + px(c, 3); }

    static Drawable control(Context c, Drawable face, float radius, int gapColor, int gapW, int ringW) {
        Drawable on = face.getConstantState() != null ? face.getConstantState().newDrawable().mutate() : face;
        return control(c, face, on, radius, gapColor, gapW, ringW);
    }

    /** off / on: the face without and with focus (two instances: both are drawn while the state fades). */
    static Drawable control(Context c, Drawable off, Drawable on, float radius, int gapColor, int gapW, int ringW) {
        int r = px(c, radius);
        GradientDrawable gap = new GradientDrawable();
        gap.setColor(0);
        gap.setStroke(gapW, gapColor);
        gap.setCornerRadius(r + gapW / 2f);
        GradientDrawable ring = new GradientDrawable();
        ring.setColor(0);
        ring.setStroke(ringW, WHITE);
        ring.setCornerRadius(r + gapW + ringW / 2f);
        return focusStates(off, on, gap, ring, gapW, ringW);
    }

    /** face -> gap -> ring while focused or pressed (so a face's glow never tints the ring), the face alone otherwise. */
    private static Drawable focusStates(Drawable off, Drawable on, Drawable gap, Drawable ring, int gapW, int ringW) {
        int in = gapW + ringW;
        LayerDrawable focused = new LayerDrawable(new Drawable[]{on, gap, ring});
        focused.setLayerInset(0, in, in, in, in);
        focused.setLayerInset(1, ringW, ringW, ringW, ringW);
        focused.setLayerInset(2, 0, 0, 0, 0);
        LayerDrawable plain = new LayerDrawable(new Drawable[]{off});
        plain.setLayerInset(0, in, in, in, in);
        StateListDrawable s = new StateListDrawable();
        s.setEnterFadeDuration(FOCUS_MS);
        s.setExitFadeDuration(FOCUS_MS);
        s.addState(new int[]{android.R.attr.state_focused}, focused);
        s.addState(new int[]{android.R.attr.state_pressed}, focused);
        s.addState(new int[]{}, plain);
        return s;
    }

    /**
     * One section of a pill that is cut into sections by lines (a tab, an option of a choice): the fill reaches the
     * section's edges, rounded only where the section is the pill's own end, and the focus ring has the same shape.
     * r: the pill's corner radius in px (half its height). The view keeps inset() of room around the section.
     */
    static Drawable section(Context c, int fill, boolean first, boolean last, float r, int gapColor) {
        int gapW = px(c, 3), ringW = px(c, 4);
        return focusStates(sectionShape(fill, 0, 0, first, last, r, 0), sectionShape(fill, 0, 0, first, last, r, 0),
                sectionShape(0, gapW, gapColor, first, last, r + gapW / 2f, gapW / 2f),
                sectionShape(0, ringW, WHITE, first, last, r + gapW + ringW / 2f, gapW + ringW / 2f), gapW, ringW);
    }

    private static GradientDrawable sectionShape(int fill, int strokeW, int stroke, boolean first, boolean last, float end, float inner) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(fill);
        if (strokeW > 0) g.setStroke(strokeW, stroke);
        float l = first ? end : inner, r = last ? end : inner;
        g.setCornerRadii(new float[]{l, l, r, r, r, r, l, l});
        return g;
    }

    /** A control's outline would cast a shadow when it rises on focus: controls have none. */
    static void noShadow(View v) {
        v.setOutlineProvider(null);
    }

    /**
     * Grows a little while focused and draws above its neighbours (rings of controls closer than 14 px overlap).
     * Chains to the focus listener the view already had; called again it only changes the scale.
     */
    static void lift(View v, float scale) {
        View.OnFocusChangeListener had = v.getOnFocusChangeListener();
        if (had instanceof FocusChain) { ((FocusChain) had).scale = scale; return; }
        v.setOnFocusChangeListener(new FocusChain(had, scale));
    }

    static final class FocusChain implements View.OnFocusChangeListener {
        final View.OnFocusChangeListener prev;
        float scale;

        FocusChain(View.OnFocusChangeListener prev, float scale) { this.prev = prev; this.scale = scale; }

        @Override public void onFocusChange(View v, boolean has) {
            if (scale != 1f || v.getScaleX() != 1f) v.animate().scaleX(has ? scale : 1f).scaleY(has ? scale : 1f)
                    .setDuration(FOCUS_MS).setInterpolator(EASE).start();
            v.setTranslationZ(has ? px(v.getContext(), 3) : 0);
            if (prev != null) prev.onFocusChange(v, has);
        }
    }

    /** Scrolls so the focused view's top stays >= SCROLL_TOP px from the screen top and its bottom above scrollBottom. */
    static void scrollIntoView(View sv, View v) {
        if (sv == null || v == null || !(sv instanceof ScrollView || sv instanceof HorizontalScrollView)) return;
        if (((android.view.ViewGroup) sv).getChildCount() == 0) return;
        Rect r = new Rect(0, 0, v.getWidth(), v.getHeight());
        try { ((android.view.ViewGroup) sv).offsetDescendantRectToMyCoords(v, r); } catch (IllegalArgumentException e) { return; }
        Context c = sv.getContext();
        int[] loc = new int[2];
        sv.getLocationOnScreen(loc);
        float s = Device.scale(c); // a screen shown scaled (a Fold opened): the screen's px into the layout's
        loc[0] = Math.round(loc[0] / s);
        loc[1] = Math.round(loc[1] / s);
        View child = ((android.view.ViewGroup) sv).getChildAt(0);
        if (sv instanceof ScrollView) {
            int sy = sv.getScrollY(), target = sy;
            if (loc[1] + r.top - sy < px(c, SCROLL_TOP)) target = loc[1] + r.top - px(c, SCROLL_TOP);
            else if (loc[1] + r.bottom - sy > scrollBottom(c)) target = loc[1] + r.bottom - scrollBottom(c);
            target = Math.max(0, Math.min(target, Math.max(0, child.getHeight() - sv.getHeight() + sv.getPaddingTop() + sv.getPaddingBottom())));
            if (target == sy) return;
            ObjectAnimator an = ObjectAnimator.ofInt(sv, "scrollY", target).setDuration(SCROLL_MS);
            an.setInterpolator(EASE);
            an.start();
        } else {
            int sx = sv.getScrollX(), target = sx, w = Device.width(c), e = px(c, edge(c));
            if (loc[0] + r.left - sx < e) target = loc[0] + r.left - e;
            else if (loc[0] + r.right - sx > w - e) target = loc[0] + r.right - (w - e);
            target = Math.max(0, Math.min(target, Math.max(0, child.getWidth() - sv.getWidth() + sv.getPaddingLeft() + sv.getPaddingRight())));
            if (target == sx) return;
            ObjectAnimator an = ObjectAnimator.ofInt(sv, "scrollX", target).setDuration(SCROLL_MS);
            an.setInterpolator(EASE);
            an.start();
        }
    }

    // ---- faces ---------------------------------------------------------------------------------------------

    /** The primary button: purple 135deg gradient, soft purple glow (Android 9+), a light line along the top. */
    static final class PrimaryDrawable extends Drawable {
        private final float radius;     // px; clamped to half the height (a pill)
        private final int glowColor, glowBlur, glowY;
        private final int[] colors;
        private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG), glow = new Paint(Paint.ANTI_ALIAS_FLAG),
                hilite = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path path = new Path();
        private final RectF rect = new RectF();
        private int alpha = 255;

        PrimaryDrawable(Context c, float radiusPx) {
            this(radiusPx, new int[]{PRIMARY_A, PRIMARY_B, PRIMARY_C}, PRIMARY_GLOW, px(c, 14), px(c, 10));
        }

        /** A flat colour with a glow (the green Join button). */
        static PrimaryDrawable flat(Context c, float radiusPx, int color, int glowColor, float blur, float y) {
            return new PrimaryDrawable(radiusPx, new int[]{color, color, color}, glowColor, px(c, blur), px(c, y));
        }

        private PrimaryDrawable(float radius, int[] colors, int glowColor, int glowBlur, int glowY) {
            this.radius = radius;
            this.colors = colors;
            this.glowColor = glowColor;
            this.glowBlur = glowBlur;
            this.glowY = glowY;
            glow.setColor(colors[1]);
            hilite.setColor(colors[0] == colors[2] ? 0 : PRIMARY_HILITE);
            hilite.setStyle(Paint.Style.FILL);
        }

        @Override protected void onBoundsChange(Rect b) {
            float w = b.width(), h = b.height(), cx = b.exactCenterX(), cy = b.exactCenterY(), d = (w + h) / 4f;
            fill.setShader(new LinearGradient(cx - d, cy - d, cx + d, cy + d, colors, new float[]{0, .55f, 1}, Shader.TileMode.CLAMP));
            rect.set(b);
            float r = Math.min(radius, h / 2f);
            path.reset();
            path.addRoundRect(rect, r, r, Path.Direction.CW);
        }

        @Override public void draw(Canvas c) {
            if (android.os.Build.VERSION.SDK_INT >= 28 && glowBlur > 0) {
                glow.setShadowLayer(glowBlur, 0, glowY, scaleAlpha(glowColor, alpha));
                glow.setAlpha(alpha);
                c.drawPath(path, glow);
            }
            fill.setAlpha(alpha);
            c.drawPath(path, fill);
            if (hilite.getColor() != 0) {
                int save = c.save();
                c.clipPath(path);
                hilite.setAlpha(Math.round((PRIMARY_HILITE >>> 24) * alpha / 255f));
                c.drawRect(rect.left, rect.top, rect.right, rect.top + 1, hilite);
                c.restoreToCount(save);
            }
        }

        private static int scaleAlpha(int color, int alpha) {
            int a = Math.round(((color >>> 24) & 0xFF) * alpha / 255f);
            return (a << 24) | (color & 0x00FFFFFF);
        }

        @Override public void setAlpha(int a) { alpha = a; invalidateSelf(); }
        @Override public void setColorFilter(ColorFilter f) { fill.setColorFilter(f); glow.setColorFilter(f); invalidateSelf(); }
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }

        @Override public ConstantState getConstantState() {
            final float r = radius;
            final int[] cs = colors;
            final int gc = glowColor, gb = glowBlur, gy = glowY;
            return new ConstantState() {
                @Override public Drawable newDrawable() { return new PrimaryDrawable(r, cs, gc, gb, gy); }
                @Override public int getChangingConfigurations() { return 0; }
            };
        }
    }

    /** Transparent with a stroke drawn inside the face (the red Danger outline). */
    static GradientDrawable outline(Context c, int color, float radius, float width) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(0);
        g.setCornerRadius(px(c, radius));
        g.setStroke(px(c, width), color);
        return g;
    }

    // ---- switch ----------------------------------------------------------------------------------------------

    /** 52x30 track (DEEP off, ACCENT on), 22 px knob (MUTED at x 4 off, WHITE at x 26 on). */
    static SwitchDrawable switchDrawable(Context c, boolean on) {
        return new SwitchDrawable(c, on);
    }

    static final class SwitchDrawable extends Drawable {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF r = new RectF();
        private final int w, h, knob, edge;
        private float pos; // 0 off .. 1 on
        private boolean on;
        private android.animation.ValueAnimator anim;

        SwitchDrawable(Context c, boolean on) {
            w = px(c, 52);
            h = px(c, 30);
            knob = px(c, 22);
            edge = px(c, 4);
            this.on = on;
            pos = on ? 1 : 0;
        }

        boolean isOn() { return on; }

        /** Slides the knob over 120 ms (animate false: at once). */
        void setOn(boolean want, boolean animate) {
            on = want;
            if (anim != null) anim.cancel();
            if (!animate) { pos = want ? 1 : 0; invalidateSelf(); return; }
            anim = android.animation.ValueAnimator.ofFloat(pos, want ? 1 : 0).setDuration(FOCUS_MS);
            anim.setInterpolator(EASE);
            anim.addUpdateListener(x -> { pos = (Float) x.getAnimatedValue(); invalidateSelf(); });
            anim.start();
        }

        @Override public int getIntrinsicWidth() { return w; }
        @Override public int getIntrinsicHeight() { return h; }

        @Override public void draw(Canvas c) {
            Rect b = getBounds();
            float top = b.top + (b.height() - h) / 2f, left = b.left;
            r.set(left, top, left + w, top + h);
            paint.setColor(blend(DEEP, ACCENT, pos));
            c.drawRoundRect(r, h / 2f, h / 2f, paint);
            float kx = left + edge + pos * (w - 2 * edge - knob);
            paint.setColor(blend(MUTED, WHITE, pos));
            c.drawCircle(kx + knob / 2f, top + h / 2f, knob / 2f, paint);
        }

        @Override public void setAlpha(int a) { paint.setAlpha(a); }
        @Override public void setColorFilter(ColorFilter f) { paint.setColorFilter(f); }
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }

    /**
     * The accent family for a web page shown inside the app (the touch controller, the call page): a script that
     * sets the page's accent variables to what they are here now. The pages name them as tools/colours.py writes
     * them (--accent, --lavender, --primary-a ...; "-rgb" is the three numbers alone, for rgba(var(--accent-rgb),.4)),
     * with the purple family as their own start, so a page that is never handed this stays purple.
     */
    static String webAccent() {
        StringBuilder s = new StringBuilder("(function(){var s=document.documentElement.style;");
        int[] solid = {ACCENT, LAVENDER, PRIMARY_A, PRIMARY_B, PRIMARY_C};
        String[] names = {"accent", "lavender", "primary-a", "primary-b", "primary-c"};
        for (int i = 0; i < solid.length; i++) {
            int r = (solid[i] >> 16) & 0xFF, g = (solid[i] >> 8) & 0xFF, b = solid[i] & 0xFF;
            s.append("s.setProperty('--").append(names[i]).append("','").append(String.format("#%06X", solid[i] & 0xFFFFFF)).append("');");
            s.append("s.setProperty('--").append(names[i]).append("-rgb','").append(r).append(',').append(g).append(',').append(b).append("');");
        }
        int w = PRIMARY_GLOW;
        String alpha = String.format(java.util.Locale.ROOT, "%.3f", (w >>> 24) / 255.0).replaceAll("0+$", "").replaceAll("\\.$", "");
        s.append("s.setProperty('--primary-glow','rgba(").append((w >> 16) & 0xFF).append(',').append((w >> 8) & 0xFF).append(',').append(w & 0xFF)
                .append(',').append(alpha).append(")');");
        return s.append("})()").toString();
    }

    static int blend(int a, int b, float t) {
        if (t <= 0) return a;
        if (t >= 1) return b;
        int aa = (a >>> 24), ar = (a >> 16) & 0xFF, ag = (a >> 8) & 0xFF, ab = a & 0xFF;
        int ba = (b >>> 24), br = (b >> 16) & 0xFF, bg = (b >> 8) & 0xFF, bb = b & 0xFF;
        return (Math.round(aa + (ba - aa) * t) << 24) | (Math.round(ar + (br - ar) * t) << 16)
                | (Math.round(ag + (bg - ag) * t) << 8) | Math.round(ab + (bb - ab) * t);
    }

    // ---- text field ----------------------------------------------------------------------------------------

    /** The board's text field (.sfield): 80 high pill, CARD with a 1 px KEY hairline. */
    static Drawable fieldDrawable(Context c) {
        GradientDrawable g = round(c, CARD, 40);
        g.setStroke(Math.max(1, px(c, 1)), KEY);
        return g;
    }

    /** A typeface and size for part of a text (a bold button's regular-weight suffix). */
    static final class FontSpan extends android.text.style.MetricAffectingSpan {
        private final Typeface face;
        private final float size;

        FontSpan(Typeface face, float sizePx) { this.face = face; this.size = sizePx; }

        @Override public void updateMeasureState(android.text.TextPaint p) { apply(p); }
        @Override public void updateDrawState(android.text.TextPaint p) { apply(p); }

        private void apply(android.text.TextPaint p) {
            p.setTypeface(face);
            p.setFakeBoldText(false);
            if (size > 0) p.setTextSize(size);
        }
    }

    // ---- a line of text as a drawable (a row's value on the right) ----------------------------------------------

    static final class TextDrawable extends Drawable {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private String text;

        TextDrawable(String text, int color, float sizePx, Typeface face) {
            this.text = text == null ? "" : text;
            paint.setColor(color);
            paint.setTextSize(sizePx);
            paint.setTypeface(face);
            paint.setTextAlign(Paint.Align.RIGHT);
        }

        void setText(String t) { text = t == null ? "" : t; invalidateSelf(); }

        void setTextSize(float px) { paint.setTextSize(px); }

        @Override public int getIntrinsicWidth() { return (int) Math.ceil(paint.measureText(text)); }
        @Override public int getIntrinsicHeight() { Paint.FontMetricsInt m = paint.getFontMetricsInt(); return m.descent - m.ascent; }

        @Override public void draw(Canvas c) {
            Rect b = getBounds();
            Paint.FontMetrics m = paint.getFontMetrics();
            float base = b.exactCenterY() - (m.ascent + m.descent) / 2f;
            c.drawText(text, b.right, base, paint);
        }

        @Override public void setAlpha(int a) { paint.setAlpha(a); }
        @Override public void setColorFilter(ColorFilter f) { paint.setColorFilter(f); }
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }
}
