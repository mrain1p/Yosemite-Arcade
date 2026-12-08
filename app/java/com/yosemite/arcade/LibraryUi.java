package com.yosemite.arcade;

import android.app.Activity;
import android.graphics.ColorMatrix;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffColorFilter;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.graphics.drawable.StateListDrawable;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.TextUtils;
import android.text.style.ForegroundColorSpan;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextClock;
import android.widget.TextView;

/**
 * Building blocks of the native screens (design canvas "Yosemite Arcade redesign review"): cover cards, console and
 * collection tiles, View all tiles, titled rows, the top bar, and the shared controls (buttons, chips, switches,
 * segmented controls, rows, avatars, seats, key glyphs, the hints bar). Sizes are the boards' 1920x1080 design
 * pixels scaled to the screen. Focusable controls are laid out 7 px larger on each side than they look: the focus
 * ring is drawn in that margin (Look.control).
 */
final class LibraryUi {

    // the old names, now the redesign's palette (Look)
    static final int BG = Look.PAGE, CARD = Look.CARD, CHIP = Look.RAISED, KEY = Look.KEY, TEXT = Look.TEXT,
            SOFT = Look.SOFT, MUTED = Look.MUTED, DIM = Look.DIM, GREEN = Look.GREEN, DARK_TEXT = Look.PAGE_DARK_TEXT;
    // follow the accent colour setting (Look.applyAccent keeps them in step)
    static int EYEBROW = Look.LAVENDER, ACCENT = Look.ACCENT;

    /** A radius that makes any rectangle a pill (drawables clamp it to half the height). */
    static final float PILL = 999;

    final Activity a;
    final float k;

    LibraryUi(Activity a) {
        this.a = a;
        k = Look.k(a);
    }

    int px(float v) { return Math.round(v * k); }

    /** The room a focusable control keeps around its visible shape for the ring (7 design px). */
    int inset() { return Look.inset(a); }

    /** The page's side margin in design px (96 wide, 40 upright on a phone). */
    int edge() { return Look.edge(a); }

    /** Upright on a phone: how many tiles of a family (Device.CARD, ...) go to a line across the page (Look.grid). */
    int perLine(int[] family) { return Look.grid(a, family)[0]; }

    /** Upright on a phone: text sizes come up to the narrow floors (Look.text). Off while a wide bar is built there. */
    private boolean floors = true;

    /**
     * Upright on a phone a control is at least a fingertip high: Look.HAND_N showing (40 dp; with its ring's room
     * around it the finger has 47). A TV and a wide page keep the height they were given.
     */
    float hand(float h) { return floors && Look.narrow(a) ? Math.max(h, Look.HAND_N) : h; }

    TextView text(String s, float size, int color, boolean bold) {
        TextView t = new TextView(a);
        t.setText(s);
        t.setTextColor(color);
        t.setTextSize(TypedValue.COMPLEX_UNIT_PX, px(floors ? Look.text(a, size) : size));
        t.setIncludeFontPadding(false);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }

    /** weight: 400, 500, 700 or 800. */
    TextView text(String s, float size, int color, int weight) {
        TextView t = text(s, size, color, false);
        t.setTypeface(Look.font(weight));
        return t;
    }

    TextView line(String s, float size, int color, boolean bold) {
        TextView t = text(s, size, color, bold);
        t.setSingleLine(true);
        t.setEllipsize(TextUtils.TruncateAt.END);
        return t;
    }

    GradientDrawable round(int color, float radius) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(px(radius));
        return g;
    }

    /**
     * The focus ring drawn over a picture (covers and tiles, as their foreground): 4 px white with a 3 px page-coloured
     * line inside it. Until each screen's step gives the art an inset frame, it covers 7 px of the art's edge.
     */
    Drawable ring(float radius) {
        StateListDrawable s = new StateListDrawable();
        s.setEnterFadeDuration(Look.FOCUS_MS);
        s.setExitFadeDuration(Look.FOCUS_MS);
        s.addState(new int[]{android.R.attr.state_focused}, ringShape(radius));
        s.addState(new int[]{}, new GradientDrawable());
        return s;
    }

    /** The ring itself (grids draw it on a separate view of the focused cell). */
    Drawable ringShape(float radius) {
        GradientDrawable white = new GradientDrawable();
        white.setColor(0);
        white.setCornerRadius(px(radius + 4));
        white.setStroke(px(4), Look.WHITE);
        GradientDrawable gap = new GradientDrawable();
        gap.setColor(0);
        gap.setCornerRadius(px(radius + 1));
        gap.setStroke(px(3), Look.PAGE);
        LayerDrawable l = new LayerDrawable(new Drawable[]{white, gap});
        l.setLayerInset(1, px(4), px(4), px(4), px(4));
        return l;
    }

    /**
     * A pill: fill, white ring on focus. focusedFill is honoured when it differs from fill (keys that turn white);
     * screens move to button() / chipI() in their own step.
     */
    Drawable pill(int fill, int focusedFill, float radius) {
        return Look.control(a, round(fill, radius), round(focusedFill, radius), radius, Look.PAGE, px(3), px(4));
    }

    /** Grows a little while focused (1.03, as on the boards) and draws above its neighbours. */
    void lift(View v) { Look.lift(v, Look.FOCUS_SCALE); }

    void lift(View v, float scale) { Look.lift(v, scale); }

    void clickable(View v, Runnable click) {
        v.setFocusable(true);
        v.setClickable(true);
        v.setOnClickListener(x -> { if (click != null) click.run(); });
    }

    static LinearLayout.LayoutParams wrap() {
        return new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
    }

    private static android.graphics.ColorFilter tintFilter(int color) {
        return new PorterDuffColorFilter(color, PorterDuff.Mode.SRC_IN);
    }

    // ---- cover card: box art, name, a line under it ---------------------------------------------

    static final float COVER_W = 180, COVER_H = 252;

    /** Lists that mix consoles (search, collections, the home rows) show each game's console on its cover. */
    boolean showConsole = true;

    /**
     * RomM-style marks on a cover: how many versions the tile stands for (top left), its console (top right,
     * in mixed lists), and region flags / languages (bottom left). `over` sits on top of the cover and is
     * refilled when a grid reuses the cell. A game nothing here can run has its art dimmed and a label.
     */
    void badges(FrameLayout over, Library.Game g) {
        over.removeAllViews();
        ImageView art = artOf(over);
        boolean veil = g != null && !Library.isStreamed(g.platform) && !Library.worksOnThisTv(g.platform) && Library.streamsKnown();
        if (art != null) {
            art.setAlpha(veil ? .38f : 1f);
            if (veil) {
                ColorMatrix m = new ColorMatrix();
                m.setSaturation(.4f);
                art.setColorFilter(new ColorMatrixColorFilter(m));
            } else {
                art.clearColorFilter();
            }
        }
        over.setBackground(null);
        if (g == null) return;
        if (g.versions > 1) over.addView(badge(g.versions + (g.disks ? " disks" : " versions")), badgeAt(Gravity.TOP | Gravity.START));
        if (veil) {
            // nothing here can run it (no stream, no in-browser emulator): still listed, but out of the way
            GradientDrawable edge = new GradientDrawable();
            edge.setColor(0);
            edge.setCornerRadius(px(14));
            edge.setStroke(Math.max(1, px(1)), KEY);
            over.setBackground(edge);
            TextView label = text("Can't play here yet", 12.5f, Look.AMBER, true);
            label.setSingleLine(true);
            label.setEllipsize(TextUtils.TruncateAt.END);
            label.setGravity(Gravity.CENTER);
            label.setCompoundDrawables(Icons.draw(Icons.I.LOCK, Look.AMBER, px(14)), null, null, null);
            label.setCompoundDrawablePadding(px(5));
            label.setPadding(px(6), 0, px(6), 0);
            label.setBackground(round(Look.VEIL_LABEL, 8));
            FrameLayout.LayoutParams ll = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, px(28), Gravity.BOTTOM);
            ll.setMargins(px(8), px(8), px(8), px(8));
            over.addView(label, ll);
        }
        if (!g.marks.isEmpty()) {
            FrameLayout.LayoutParams ml = badgeAt(Gravity.BOTTOM | Gravity.START);
            if (veil) ml.bottomMargin = px(8 + 28 + 6);
            over.addView(badge(g.marks), ml);
        }
        if (showConsole && !g.platform.isEmpty()) {
            // the boards' console tag ("GC", "N64"), the same as the library rows and grids (BrowseUi.Cover)
            TextView c = text(BrowseUi.shortName(g.platform, g.platformName), 14, TEXT, 700);
            c.setLetterSpacing(.06f);
            c.setSingleLine(true);
            c.setGravity(Gravity.CENTER);
            c.setPadding(px(9), 0, px(9), 0);
            c.setBackground(round(Look.CONSOLE_TAG, 8));
            c.setTag(CoverStandIn.CONSOLE_TAG); // the stand-in under it leaves its own console line out
            FrameLayout.LayoutParams cl = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, px(28), Gravity.TOP | Gravity.END);
            cl.setMargins(px(10), px(10), px(10), px(10));
            over.addView(c, cl);
        }
    }

    /** The cover picture under a marks layer (its first ImageView sibling). */
    private static ImageView artOf(FrameLayout over) {
        if (!(over.getParent() instanceof ViewGroup)) return null;
        ViewGroup box = (ViewGroup) over.getParent();
        for (int i = 0; i < box.getChildCount(); i++) if (box.getChildAt(i) instanceof ImageView) return (ImageView) box.getChildAt(i);
        return null;
    }

    private TextView badge(String s) {
        TextView t = text(s, 15, TEXT, true);
        t.setSingleLine(true);
        t.setMaxWidth(px(COVER_W - 70)); // never across the console icon or off the cover
        t.setBackground(round(Look.BADGE_BG, 8));
        t.setPadding(px(8), px(3), px(8), px(4));
        return t;
    }

    private FrameLayout.LayoutParams badgeAt(int gravity) {
        FrameLayout.LayoutParams l = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, gravity);
        l.setMargins(px(8), px(8), px(8), px(8));
        return l;
    }

    View cover(Library.Game g, String sub, Runnable open, Runnable quickPlay) {
        LinearLayout col = new LinearLayout(a);
        col.setOrientation(LinearLayout.VERTICAL);
        FrameLayout box = new FrameLayout(a);
        box.setBackground(round(CHIP, 14));
        box.setForeground(ring(14));
        ImageView iv = new ImageView(a);
        iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
        iv.setClipToOutline(true);
        iv.setOutlineProvider(outline(14));
        box.addView(iv, new FrameLayout.LayoutParams(px(COVER_W), px(COVER_H)));
        Covers.same(a, iv, g, px(COVER_W), px(COVER_H));
        FrameLayout marks = new FrameLayout(a);
        box.addView(marks, new FrameLayout.LayoutParams(px(COVER_W), px(COVER_H)));
        badges(marks, g);
        clickable(box, open);
        // hold OK (or X on a controller): the quick menu. Y still starts the game straight away.
        box.setOnLongClickListener(x -> { QuickActions.show(a, new Store(a), g, null); return true; });
        box.setTag(quickPlay); // Y on a controller: quick play (LibraryActivity reads it)
        lift(box);
        col.addView(box, new LinearLayout.LayoutParams(px(COVER_W), px(COVER_H)));
        TextView n = line(g.name, 17, TEXT, false);
        LinearLayout.LayoutParams nl = new LinearLayout.LayoutParams(px(COVER_W), ViewGroup.LayoutParams.WRAP_CONTENT);
        nl.topMargin = px(12);
        col.addView(n, nl);
        if (sub != null && !sub.isEmpty()) {
            TextView s = line(sub, 14, DIM, false);
            LinearLayout.LayoutParams sl = new LinearLayout.LayoutParams(px(COVER_W), ViewGroup.LayoutParams.WRAP_CONTENT);
            sl.topMargin = px(6);
            col.addView(s, sl);
        }
        return col;
    }

    android.view.ViewOutlineProvider outline(final float radius) {
        return new android.view.ViewOutlineProvider() {
            @Override public void getOutline(View v, android.graphics.Outline o) {
                o.setRoundRect(0, 0, v.getWidth(), v.getHeight(), px(radius));
            }
        };
    }

    // ---- console tile: RomM's console art, name, games, streamed / on this TV ---------------------

    View console(String slug, String name, int count, boolean streamed, float w, Runnable open) {
        FrameLayout t = new FrameLayout(a);
        t.setBackground(round(CARD, 24));
        t.setForeground(ring(24));
        ImageView art = new ImageView(a);
        art.setScaleType(ImageView.ScaleType.FIT_CENTER);
        art.setElevation(px(6));
        Library.picture(a, art, Library.consoleArt(slug), px(172), px(150));
        FrameLayout.LayoutParams al = new FrameLayout.LayoutParams(px(172), px(150), Gravity.CENTER_HORIZONTAL);
        al.topMargin = px(18);
        t.addView(art, al);
        LinearLayout lines = new LinearLayout(a);
        lines.setOrientation(LinearLayout.VERTICAL);
        lines.setGravity(Gravity.CENTER_HORIZONTAL);
        TextView n = line(name, 20, TEXT, true);
        n.setGravity(Gravity.CENTER);
        lines.addView(n, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        android.text.SpannableStringBuilder sb = new android.text.SpannableStringBuilder(games(count) + " · ");
        int st = sb.length();
        sb.append(streamed ? "Streamed" : "On " + Device.here(a));
        sb.setSpan(new android.text.style.ForegroundColorSpan(streamed ? EYEBROW : GREEN), st, sb.length(), 0);
        TextView c = text("", 15, MUTED, false);
        c.setText(sb);
        LinearLayout.LayoutParams cl = wrap();
        cl.topMargin = px(6);
        lines.addView(c, cl);
        FrameLayout.LayoutParams ll = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM);
        ll.leftMargin = px(16);
        ll.rightMargin = px(16);
        ll.bottomMargin = px(18);
        t.addView(lines, ll);
        clickable(t, open);
        lift(t);
        t.setLayoutParams(new ViewGroup.MarginLayoutParams(px(w), px(250)));
        return t;
    }

    /** Home's console row: short, wide shortcuts (picture left, name and count right), so the row reads apart from the game covers. */
    View consoleCompact(String slug, String name, int count, boolean streamed, Runnable open) {
        LinearLayout t = new LinearLayout(a);
        t.setGravity(Gravity.CENTER_VERTICAL);
        t.setBackground(round(CARD, 20));
        t.setForeground(ring(20));
        t.setPadding(px(14), px(10), px(18), px(10));
        ImageView art = new ImageView(a);
        art.setScaleType(ImageView.ScaleType.FIT_CENTER);
        Library.picture(a, art, Library.consoleArt(slug), px(84), px(72));
        t.addView(art, new LinearLayout.LayoutParams(px(84), px(72)));
        LinearLayout lines = new LinearLayout(a);
        lines.setOrientation(LinearLayout.VERTICAL);
        TextView n = line(name, 18, TEXT, true);
        lines.addView(n, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        android.text.SpannableStringBuilder sb = new android.text.SpannableStringBuilder(games(count) + " · ");
        int st = sb.length();
        sb.append(streamed ? "Streamed" : "On " + Device.here(a));
        sb.setSpan(new android.text.style.ForegroundColorSpan(streamed ? EYEBROW : GREEN), st, sb.length(), 0);
        TextView c = text("", 14, MUTED, false);
        c.setText(sb);
        c.setSingleLine(true);
        LinearLayout.LayoutParams cl = wrap();
        cl.topMargin = px(4);
        lines.addView(c, cl);
        LinearLayout.LayoutParams ll = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
        ll.leftMargin = px(12);
        t.addView(lines, ll);
        clickable(t, open);
        lift(t);
        t.setLayoutParams(new ViewGroup.MarginLayoutParams(px(300), px(104)));
        return t;
    }

    static String games(int n) {
        return String.format(java.util.Locale.US, "%,d game%s", n, n == 1 ? "" : "s");
    }

    // ---- collection tile: a fan of three covers, name, games ------------------------------------

    View collection(String name, int count, java.util.List<String> covers, Runnable open) {
        FrameLayout t = new FrameLayout(a);
        t.setBackground(round(CARD, 24));
        t.setForeground(ring(24));
        t.setClipChildren(true);
        t.setClipToOutline(true);
        t.setOutlineProvider(outline(24));
        int n = Math.min(3, covers.size());
        float[][] pos = n == 3 ? new float[][]{{-58, -8}, {58, 8}, {0, 0}} : n == 2 ? new float[][]{{-36, -6}, {36, 6}} : new float[][]{{0, 0}};
        int[] order = n == 3 ? new int[]{0, 1, 2} : n == 2 ? new int[]{0, 1} : new int[]{0};
        for (int i = 0; i < n; i++) {
            int j = order[i];
            ImageView iv = new ImageView(a);
            iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
            iv.setClipToOutline(true);
            iv.setOutlineProvider(outline(10));
            iv.setElevation(px(i == n - 1 ? 8 : 4));
            Library.cover(a, iv, covers.get(j), px(116), px(160));
            FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(px(116), px(160), Gravity.CENTER_HORIZONTAL);
            lp.topMargin = px(16);
            t.addView(iv, lp);
            iv.setTranslationX(px(pos[i][0]));
            iv.setRotation(pos[i][1]);
        }
        View shade = new View(a);
        shade.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, new int[]{0x000C0B0F, 0xF20C0B0F}));
        shade.setElevation(px(9));
        t.addView(shade, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, px(110), Gravity.BOTTOM));
        LinearLayout lines = new LinearLayout(a);
        lines.setOrientation(LinearLayout.VERTICAL);
        lines.setElevation(px(10));
        lines.addView(line(name, 21, TEXT, true));
        TextView c = text(games(count), 15, MUTED, false);
        LinearLayout.LayoutParams cl = wrap();
        cl.topMargin = px(6);
        lines.addView(c, cl);
        FrameLayout.LayoutParams ll = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM);
        ll.leftMargin = px(22);
        ll.rightMargin = px(18);
        ll.bottomMargin = px(18);
        t.addView(lines, ll);
        clickable(t, open);
        lift(t);
        t.setLayoutParams(new ViewGroup.MarginLayoutParams(px(300), px(250)));
        return t;
    }

    // ---- View all tile ---------------------------------------------------------------------------

    View viewAll(String label, String sub, float w, float h, float radius, Runnable open) {
        LinearLayout t = new LinearLayout(a);
        t.setOrientation(LinearLayout.VERTICAL);
        t.setGravity(Gravity.CENTER);
        t.setBackground(round(CARD, radius));
        t.setForeground(ring(radius));
        ImageView arrow = new ImageView(a);
        arrow.setImageDrawable(Icons.draw(Icons.I.ARROW, TEXT));
        arrow.setBackground(round(KEY, 28));
        arrow.setPadding(px(15), px(15), px(15), px(15));
        t.addView(arrow, new LinearLayout.LayoutParams(px(56), px(56)));
        TextView l = text(label, 19, SOFT, true);
        l.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams ll = wrap();
        ll.topMargin = px(12);
        t.addView(l, ll);
        if (sub != null) {
            TextView s = text(sub, 15, DIM, false);
            s.setGravity(Gravity.CENTER);
            LinearLayout.LayoutParams sl = wrap();
            sl.topMargin = px(6);
            t.addView(s, sl);
        }
        clickable(t, open);
        lift(t);
        t.setLayoutParams(new ViewGroup.MarginLayoutParams(px(w), px(h)));
        return t;
    }

    // ---- a titled row that scrolls sideways -----------------------------------------------------

    static final class Row {
        LinearLayout section, items;
        TextView title, hint;
    }

    Row row(String title, String hint, float gap) {
        Row r = new Row();
        r.section = new LinearLayout(a);
        r.section.setOrientation(LinearLayout.VERTICAL);
        LinearLayout head = new LinearLayout(a);
        head.setGravity(Gravity.BOTTOM);
        r.title = text(title, 26, TEXT, true);
        head.addView(r.title);
        r.hint = text(hint == null ? "" : hint, 18, DIM, false);
        LinearLayout.LayoutParams hl = wrap();
        hl.leftMargin = px(14);
        head.addView(r.hint, hl);
        r.section.addView(head);
        HorizontalScrollView sc = new HorizontalScrollView(a);
        sc.setHorizontalScrollBarEnabled(false);
        sc.setClipChildren(false);
        sc.setClipToPadding(false);
        sc.setFadingEdgeLength(0);
        sc.setPadding(px(12), px(16), px(12), px(16)); // room for the focus ring and the lift
        r.items = new LinearLayout(a);
        r.items.setClipChildren(false);
        r.items.setTag(gap);
        sc.addView(r.items);
        LinearLayout.LayoutParams sl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        sl.topMargin = px(4);
        sl.leftMargin = -px(12);
        sl.rightMargin = -px(12);
        r.section.addView(sc, sl);
        return r;
    }

    void add(Row r, View v) {
        float gap = (Float) r.items.getTag();
        ViewGroup.LayoutParams p = v.getLayoutParams();
        LinearLayout.LayoutParams lp = p != null ? new LinearLayout.LayoutParams(p.width, p.height) : wrap();
        if (r.items.getChildCount() > 0) lp.leftMargin = px(gap);
        r.items.addView(v, lp);
    }

    // ---- key glyph -------------------------------------------------------------------------------

    /** A button name in a key cap ("OK", "Hold OK", "LB"): 38 high, KEY, 18/700. */
    TextView key(String label) { return key(label, 38, 18, 0); }

    /** Dialog footer 32/17; LB / RB 40/17. */
    TextView key(String label, float h, float size) { return key(label, h, size, 0); }

    /** accent != 0: tinted (the corner card's Hold OK, 30/17). */
    TextView key(String label, float h, float size, int accent) {
        TextView t = text(label, size, accent == 0 ? TEXT : accent, 700);
        t.setGravity(Gravity.CENTER);
        t.setSingleLine(true);
        t.setPadding(px(h >= 40 ? 12 : 13), 0, px(h >= 40 ? 12 : 13), 0);
        t.setMinWidth(px(h));
        t.setBackground(round(accent == 0 ? KEY : accent == Look.GREEN ? Look.GREEN_BG : Look.tint(accent), 12));
        LinearLayout.LayoutParams l = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, px(h));
        l.gravity = Gravity.CENTER_VERTICAL;
        l.rightMargin = px(accent != 0 ? 10 : h >= 40 ? 0 : h <= 32 ? 8 : 12);
        t.setLayoutParams(l);
        return t;
    }

    // ---- buttons ---------------------------------------------------------------------------------

    static final int PRIMARY = 0, SECONDARY = 1, TERTIARY = 2, DANGER = 3, JOIN = 4, ASK = 5;
    /** Size presets: height / text / side padding / icon gap / icon. */
    static final int S_76 = 0, S_64 = 1, S_60P = 2, S_60S = 3, S_56 = 4, S_50 = 5, S_48 = 6, S_46 = 7, S_DIALOG = 8;
    private static final float[][] SIZES = {
            {76, 24, 36, 14, 26}, {64, 21, 36, 14, 24}, {60, 20, 26, 10, 22}, {60, 19, 22, 10, 22},
            {56, 19, 36, 10, 20}, {50, 19, 22, 10, 20}, {48, 19, 20, 8, 20}, {46, 18, 20, 8, 18}, {60, 20, 20, 10, 20}};

    TextView button(int role, String label, Icons.Icon icon, Runnable click) { return button(role, label, icon, S_76, click); }

    /** One look per role: at most one PRIMARY on a screen; green JOIN joins people; DANGER loses something. */
    TextView button(int role, String label, Icons.Icon icon, int size, Runnable click) {
        float[] s = SIZES[Math.max(0, Math.min(size, SIZES.length - 1))];
        float h = s[0], textSize = s[1], pad = s[2], gap = s[3], iconSize = s[4];
        int color;
        Drawable face;
        int weight = 700;
        if (role == TERTIARY) { h = 62; textSize = 21; pad = 10; weight = 400; }
        if (role == JOIN && icon == null) icon = Icons.I.PLAY;
        if (role == ASK && icon == null) icon = Icons.I.PEOPLE;
        if (role == JOIN || role == ASK) iconSize = Math.min(iconSize, 20);
        if (floors && Look.narrow(a) && role != TERTIARY) h = h >= 72 ? 96 : hand(h); // the screen's main action: 48 dp
        switch (role) {
            case PRIMARY: color = Look.WHITE; face = new Look.PrimaryDrawable(a, px(PILL)); break;
            case TERTIARY: color = MUTED; face = new GradientDrawable(); break;
            case DANGER: color = Look.RED; face = Look.outline(a, Look.RED, PILL, 2); break;
            case JOIN: color = Look.GREEN_TEXT; face = Look.PrimaryDrawable.flat(a, px(PILL), Look.GREEN, Look.GREEN_GLOW, 11, 8); break;
            default: color = TEXT; face = round(Look.RAISED, PILL); break;
        }
        TextView t = text(label, textSize, color, weight);
        t.setSingleLine(true);
        t.setEllipsize(TextUtils.TruncateAt.END);
        t.setGravity(Gravity.CENTER);
        int in = inset();
        t.setPadding(px(pad) + in, 0, px(pad) + in, 0);
        if (icon != null) {
            t.setCompoundDrawables(Icons.draw(icon, color, px(iconSize)), null, null, null);
            t.setCompoundDrawablePadding(px(gap));
        }
        t.setBackground(Look.control(a, face, PILL));
        Look.noShadow(t);
        t.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, px(h) + 2 * in));
        clickable(t, click);
        lift(t);
        return t;
    }

    /** The primary button's inline suffix ("· from tonight, 8:40 PM"): 17/400 at .85, on the same line. */
    void buttonSuffix(TextView b, String small) {
        if (small == null || small.isEmpty()) return;
        SpannableStringBuilder sb = new SpannableStringBuilder(b.getText());
        sb.append("  ");
        int st = sb.length();
        sb.append(small);
        int c = b.getCurrentTextColor();
        sb.setSpan(new Look.FontSpan(Look.font(400), px(17)), st, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        sb.setSpan(new ForegroundColorSpan((c & 0x00FFFFFF) | 0xD9000000), st, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        b.setText(sb);
    }

    /**
     * Upright on a phone, a button that says two things: its word, and under it a smaller line (which game Resume
     * starts). One line each; the lower one is cut with an ellipsis.
     */
    void buttonUnder(TextView b, String word, String small) {
        SpannableStringBuilder sb = new SpannableStringBuilder(word);
        if (small != null && !small.isEmpty()) {
            sb.append("\n");
            int st = sb.length();
            sb.append(small);
            int c = b.getCurrentTextColor();
            sb.setSpan(new Look.FontSpan(Look.font(400), px(22)), st, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            sb.setSpan(new ForegroundColorSpan((c & 0x00FFFFFF) | 0xD9000000), st, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        b.setSingleLine(false);
        b.setMaxLines(2);
        b.setEllipsize(TextUtils.TruncateAt.END);
        b.setText(sb);
    }

    /**
     * Upright on a phone, a lesser action beside the screen's main button (Trailer, Manual): its icon over its word,
     * as tall as that button and no wider than it must be.
     */
    TextView stackButton(Icons.Icon icon, String label, Runnable click) {
        TextView t = text(label, 20, TEXT, 500);
        t.setSingleLine(true);
        t.setGravity(Gravity.CENTER_HORIZONTAL);
        int in = inset();
        t.setCompoundDrawables(null, Icons.draw(icon, TEXT, px(28)), null, null);
        t.setCompoundDrawablePadding(px(4));
        t.setPadding(px(20) + in, px(14) + in, px(20) + in, 0);
        t.setBackground(Look.control(a, round(Look.RAISED, 28), 28));
        Look.noShadow(t);
        t.setMinWidth(px(132) + 2 * in);
        t.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, px(96) + 2 * in));
        clickable(t, click);
        lift(t);
        return t;
    }

    /** A round button with only an icon, as tall as the screen's main button beside it (upright on a phone: 96). */
    FrameLayout roundButton(Icons.Icon icon, String says, Runnable click) {
        FrameLayout b = iconButton(icon, "", click);
        int in = inset(), d = px(floors && Look.narrow(a) ? 96 : 76);
        b.setLayoutParams(new LinearLayout.LayoutParams(d + 2 * in, d + 2 * in));
        b.setContentDescription(says);
        return b;
    }

    /** The round "···" button in an action row: 76 high, 72 wide. */
    TextView moreButton(String glyph, Runnable click) {
        TextView t = text(glyph, 30, TEXT, 700);
        t.setGravity(Gravity.CENTER);
        t.setPadding(0, 0, 0, 0);
        t.setBackground(Look.control(a, round(Look.RAISED, PILL), PILL));
        Look.noShadow(t);
        int in = inset();
        boolean n = floors && Look.narrow(a);
        t.setLayoutParams(new LinearLayout.LayoutParams(px(n ? 96 : 72) + 2 * in, px(n ? 96 : 76) + 2 * in));
        clickable(t, click);
        lift(t);
        return t;
    }

    // ---- chips -----------------------------------------------------------------------------------

    /** Chip presets: height / text / left padding / right padding / gap / icon. */
    static final int C_52 = 0, C_56 = 1, C_46 = 2, C_44 = 3, C_46S = 4, C_TAB = 5;
    private static final float[][] CHIPS = {
            {52, 20, 22, 22, 10, 22}, {56, 20, 22, 22, 10, 22}, {46, 18, 18, 18, 8, 20}, {44, 18, 18, 18, 8, 20},
            {46, 18, 16, 10, 10, 20}, {48, 19, 18, 18, 8, 20}};

    TextView chipI(Icons.Icon icon, String label, Runnable click) { return chipI(icon, label, C_52, click); }

    TextView chipI(Icons.Icon icon, String label, int size, Runnable click) {
        float[] s = CHIPS[Math.max(0, Math.min(size, CHIPS.length - 1))];
        TextView t = text(label, s[1], TEXT, 400);
        t.setSingleLine(true);
        t.setEllipsize(TextUtils.TruncateAt.END);
        t.setGravity(Gravity.CENTER_VERTICAL);
        int in = inset();
        t.setPadding(px(s[2]) + in, 0, px(s[3]) + in, 0);
        if (icon != null) {
            t.setCompoundDrawables(Icons.draw(icon, TEXT, px(s[5])), null, null, null);
            t.setCompoundDrawablePadding(px(s[4]));
        }
        t.setBackground(Look.control(a, round(Look.RAISED, PILL), PILL));
        Look.noShadow(t);
        t.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, px(hand(s[0])) + 2 * in));
        clickable(t, click);
        lift(t);
        return t;
    }

    /** "label value": the label part MUTED (FAINT on a white chip), the value in the chip's text colour. */
    void chipLabel(TextView t, String label, String value) {
        SpannableStringBuilder sb = new SpannableStringBuilder(label);
        boolean on = isOn(t);
        sb.setSpan(new ForegroundColorSpan(on ? onQuiet() : MUTED), 0, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        sb.append("  ").append(value == null ? "" : value);
        t.setText(sb);
    }

    /** The chosen look, as on RomM's own bar: lavender bold text on a pill a shade lighter and tinted. Focus stays the white ring. */
    static int onFill() { return Look.blend(Look.RAISED, Look.LAVENDER, .22f); }

    /** The quieter text on a chosen chip (a count, a label). */
    static int onQuiet() { return Look.blend(Look.LAVENDER, Look.PAGE, .35f); }

    private static boolean isOn(TextView t) { return t.getCurrentTextColor() == Look.LAVENDER; }

    /** On: the chosen look (the chosen option). */
    void chipOn(TextView t, boolean on) {
        chipFace(t, on ? onFill() : Look.RAISED, on ? Look.LAVENDER : TEXT, on ? 700 : 400);
    }

    void chipGreen(TextView t) { chipFace(t, Look.GREEN_BG, Look.GREEN, 700); }

    /** .accent: raised, bold (Random game). */
    void chipAccent(TextView t) { chipFace(t, Look.RAISED, TEXT, 700); }

    private void chipFace(TextView t, int fill, int color, int weight) {
        t.setBackground(Look.control(a, round(fill, PILL), PILL));
        // a restyled chip (the tabs after LB / RB) starts in its state at once: the focus fade of the fresh
        // drawable never got drawn on the TV, so the newly opened tab stayed invisible until focus passed over it
        t.getBackground().jumpToCurrentState();
        t.invalidate();
        t.setTextColor(color);
        t.setTypeface(Look.font(weight));
        for (Drawable d : t.getCompoundDrawables()) if (d != null) d.setColorFilter(tintFilter(color));
    }

    /** The old chip (icon path strings): screens move to chipI() in their own step. */
    TextView chip(String icon, String label, Runnable click) {
        TextView t = text(label, 18, SOFT, false);
        t.setSingleLine(true); // a chip is one line: a long label is cut with an ellipsis, never wrapped out of its pill
        t.setEllipsize(android.text.TextUtils.TruncateAt.END);
        if (icon != null) {
            Drawable d = Icons.line(icon, SOFT, 2f);
            d.setBounds(0, 0, px(22), px(22));
            t.setCompoundDrawables(d, null, null, null);
            t.setCompoundDrawablePadding(px(10));
        }
        t.setGravity(Gravity.CENTER_VERTICAL);
        // the same visible pill as before the 7 px focus inset (it was 6): 40 high, text 14 from its edges
        int in = inset();
        t.setPadding(px(14) + in, 0, px(14) + in, 0);
        t.setBackground(pill(CARD, KEY, 24));
        t.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, px(hand(40)) + 2 * in));
        clickable(t, click);
        lift(t);
        return t;
    }

    /** Sort / filter chip: white when chosen. */
    TextView option(String label, boolean on, Runnable click) {
        TextView t = text(label, 18, on ? DARK_TEXT : MUTED, true);
        t.setGravity(Gravity.CENTER);
        t.setPadding(px(14) + inset(), 0, px(14) + inset(), 0); // (text 14 from the pill's edge, as before the 7 px inset)
        t.setBackground(pill(on ? TEXT : CHIP, on ? TEXT : KEY, 22));
        clickable(t, click);
        lift(t);
        return t;
    }

    // ---- icon button -----------------------------------------------------------------------------

    /** A round icon button (Controllers, Settings): a count badge, a dot, and a tooltip on focus. */
    static final class IconButton extends FrameLayout {
        TextView badge, tip;
        View dot;
        String tooltip;

        IconButton(Activity a) { super(a); }

        @Override protected void onDetachedFromWindow() {
            dropTip();
            super.onDetachedFromWindow();
        }

        /**
         * While the window takes its views down, the tooltip must not be pulled out of its parent: that parent is
         * walking its children at that moment and then finds a hole (a crash on Back with the tooltip showing,
         * 0.27.7). It is taken out right after instead; in a window that is closing nothing is left to take out.
         */
        void dropTip() {
            final View t = tip;
            tip = null;
            if (t == null || !(t.getParent() instanceof ViewGroup)) return;
            final ViewGroup p = (ViewGroup) t.getParent();
            p.post(() -> { if (t.getParent() == p) p.removeView(t); });
        }

        void hideTip() {
            if (tip != null && tip.getParent() instanceof ViewGroup) ((ViewGroup) tip.getParent()).removeView(tip);
            tip = null;
        }
    }

    FrameLayout iconButton(Icons.Icon icon, String tooltip, Runnable click) {
        final IconButton b = new IconButton(a);
        int in = inset();
        b.setClipChildren(false);
        b.setBackground(Look.control(a, round(Look.RAISED, PILL), PILL));
        Look.noShadow(b);
        ImageView iv = new ImageView(a);
        iv.setImageDrawable(Icons.draw(icon, TEXT));
        boolean n = floors && Look.narrow(a);
        b.addView(iv, new FrameLayout.LayoutParams(px(n ? 32 : 24), px(n ? 32 : 24), Gravity.CENTER));
        b.tooltip = tooltip;
        b.setLayoutParams(new LinearLayout.LayoutParams(px(hand(52)) + 2 * in, px(hand(52)) + 2 * in));
        clickable(b, click);
        b.setOnFocusChangeListener((v, has) -> { if (has) showTip(b); else b.hideTip(); });
        lift(b);
        return b;
    }

    /** The count at the top right (n == 0: hidden). */
    void setBadge(FrameLayout f, int n) {
        if (!(f instanceof IconButton)) return;
        IconButton b = (IconButton) f;
        if (n <= 0) { if (b.badge != null) b.badge.setVisibility(View.GONE); return; }
        if (b.badge == null) {
            b.badge = text("", 13, Look.WHITE, 700);
            b.badge.setGravity(Gravity.CENTER);
            b.badge.setSingleLine(true);
            int ring = px(3);
            LayerDrawable bg = new LayerDrawable(new Drawable[]{round(Look.PAGE, 14), round(ACCENT, 11)});
            bg.setLayerInset(1, ring, ring, ring, ring);
            b.badge.setBackground(bg);
            b.badge.setPadding(px(6) + ring, 0, px(6) + ring, 0);
            b.badge.setMinWidth(px(22) + 2 * ring);
            FrameLayout.LayoutParams l = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, px(22) + 2 * ring, Gravity.TOP | Gravity.END);
            l.topMargin = inset() - px(4) - ring;
            l.rightMargin = inset() - px(6) - ring;
            b.addView(b.badge, l);
        }
        b.badge.setText(String.valueOf(n));
        b.badge.setVisibility(View.VISIBLE);
    }

    /** A green dot at the top right (an update is ready). */
    void setDot(FrameLayout f, boolean on) {
        if (!(f instanceof IconButton)) return;
        IconButton b = (IconButton) f;
        if (!on) { if (b.dot != null) b.dot.setVisibility(View.GONE); return; }
        if (b.dot == null) {
            int ring = px(3);
            b.dot = new View(a);
            LayerDrawable bg = new LayerDrawable(new Drawable[]{Look.oval(Look.PAGE), Look.oval(GREEN)});
            bg.setLayerInset(1, ring, ring, ring, ring);
            b.dot.setBackground(bg);
            FrameLayout.LayoutParams l = new FrameLayout.LayoutParams(px(14) + 2 * ring, px(14) + 2 * ring, Gravity.TOP | Gravity.END);
            l.topMargin = inset() - ring;
            l.rightMargin = inset() - ring;
            b.addView(b.dot, l);
        }
        b.dot.setVisibility(View.VISIBLE);
    }

    void setTooltip(FrameLayout f, String text) {
        if (!(f instanceof IconButton)) return;
        IconButton b = (IconButton) f;
        b.tooltip = text;
        if (b.tip != null) b.tip.setText(text);
    }

    /** The label under a focused icon button, on the window (it may hang over anything below the bar). */
    private void showTip(IconButton b) {
        b.hideTip();
        if (b.tooltip == null || b.tooltip.isEmpty() || !(a.getWindow().getDecorView() instanceof FrameLayout)) return;
        FrameLayout decor = (FrameLayout) a.getWindow().getDecorView();
        TextView t = text(b.tooltip, 17, Look.PAGE, 500);
        t.setSingleLine(true);
        t.setPadding(px(12), px(6), px(12), px(6));
        t.setBackground(round(TEXT, 10));
        t.setFocusable(false);
        int[] at = new int[2], d = new int[2];
        b.getLocationInWindow(at);
        decor.getLocationInWindow(d);
        int in = inset();
        FrameLayout.LayoutParams l = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP | Gravity.END);
        l.topMargin = at[1] - d[1] + in + px(66);
        l.rightMargin = decor.getWidth() - (at[0] - d[0] + b.getWidth() - in);
        decor.addView(t, l);
        b.tip = t;
    }

    // ---- rows ------------------------------------------------------------------------------------

    /** A settings row (.srow): 92 high, label (+ sub-line) left, value and chevron right. */
    View srow(Icons.Icon icon, String label, String sub, String value, Runnable click) {
        LinearLayout r = rowBase(92, 28, 18, CARD, Look.PAGE);
        if (icon != null) r.addView(iconView(icon, MUTED, 26), new LinearLayout.LayoutParams(px(26), px(26)));
        r.addView(labels(label, 24, 500, sub, 18), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        if (value != null) r.addView(text(value, 21, MUTED, 400));
        r.addView(iconView(Icons.I.CHEV, MUTED, 26), new LinearLayout.LayoutParams(px(26), px(26)));
        gaps(r, 14);
        clickable(r, click);
        lift(r);
        return r;
    }

    static final int ROW_PLAIN = 0, ROW_ON = 1, ROW_DANGER = 2, ROW_DIM = 3;

    /** A game-menu row (.mrow): 62 high, icon 26, label 500/22, value 18 at the right (chev optional). */
    View menuRow(Icons.Icon icon, String label, String value, boolean chev, int state, Runnable click) {
        int color = state == ROW_ON ? Look.WHITE : state == ROW_DANGER ? Look.RED : TEXT;
        int iconColor = state == ROW_ON ? Look.WHITE : state == ROW_DANGER ? Look.RED : DIM;
        int valueColor = state == ROW_ON ? 0xD9FFFFFF : state == ROW_DANGER ? Look.RED : MUTED;
        LinearLayout r = new LinearLayout(a);
        r.setGravity(Gravity.CENTER_VERTICAL);
        int in = inset();
        r.setPadding(px(18) + in, 0, px(18) + in, 0);
        Drawable face = state == ROW_ON ? new Look.PrimaryDrawable(a, px(14)) : new GradientDrawable();
        r.setBackground(Look.control(a, face, 14));
        Look.noShadow(r);
        r.setMinimumHeight(px(hand(62)) + 2 * in);
        if (icon != null) r.addView(iconView(icon, iconColor, 26), new LinearLayout.LayoutParams(px(26), px(26)));
        TextView l = text(label, 22, color, 500);
        l.setSingleLine(true);
        l.setEllipsize(TextUtils.TruncateAt.END);
        r.addView(l, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        if (value != null) r.addView(text(value, 18, valueColor, 400));
        if (chev) r.addView(iconView(Icons.I.CHEV, valueColor, 20), new LinearLayout.LayoutParams(px(20), px(20)));
        gaps(r, 16);
        if (state == ROW_DIM) {
            r.setAlpha(Look.DIM_ROW);
            r.setFocusable(false); // dimmed = not focusable
        } else {
            clickable(r, click);
            lift(r);
        }
        return r;
    }

    private LinearLayout rowBase(float h, float pad, float radius, int fill, int gapColor) {
        LinearLayout r = new LinearLayout(a);
        r.setGravity(Gravity.CENTER_VERTICAL);
        int in = inset();
        r.setPadding(px(pad) + in, 0, px(pad) + in, 0);
        r.setBackground(Look.control(a, round(fill, radius), round(fill, radius), radius, gapColor, px(3), px(4)));
        Look.noShadow(r);
        r.setMinimumHeight(px(h) + 2 * in);
        return r;
    }

    private LinearLayout labels(String label, float size, int weight, String sub, float subSize) {
        LinearLayout c = new LinearLayout(a);
        c.setOrientation(LinearLayout.VERTICAL);
        TextView l = text(label, size, TEXT, weight);
        c.addView(l);
        if (sub != null && !sub.isEmpty()) {
            TextView s = text(sub, subSize, MUTED, 400);
            LinearLayout.LayoutParams sl = wrap();
            sl.topMargin = px(4);
            c.addView(s, sl);
        }
        return c;
    }

    /** How dark a save tile's stand-in picture is made: about 45 % black over it. */
    static final int STAND_IN_DIM = 0x73000000;

    /**
     * A save or state tile whose picture is the game's own (GameData.standIn), not one of that moment: the picture
     * darkened, and its section's icon small in the bottom right corner in the section's colour (green: a save state;
     * blue: an in-game save), so the two stay apart. inset: the room between the box's edge and the picture (the
     * ring's room on the game page; 0 when the box is only the picture).
     */
    void standIn(FrameLayout box, ImageView pic, int inset, Icons.Icon kind, int color) {
        pic.setColorFilter(STAND_IN_DIM, PorterDuff.Mode.SRC_ATOP);
        ImageView badge = new ImageView(a);
        badge.setImageDrawable(Icons.draw(kind, color, px(22)));
        badge.setScaleType(ImageView.ScaleType.FIT_CENTER);
        badge.setPadding(px(7), px(7), px(7), px(7)); // 22 in 36: icons have no size of their own
        GradientDrawable g = round(Look.BADGE_BG, 8); // as the "Newest" tag
        g.setStroke(Math.max(1, px(1)), Look.WHITE_14);
        badge.setBackground(g);
        FrameLayout.LayoutParams l = new FrameLayout.LayoutParams(px(36), px(36), Gravity.BOTTOM | Gravity.END);
        l.setMargins(0, 0, inset + px(10), inset + px(10));
        box.addView(badge, l);
    }

    ImageView iconView(Icons.Icon icon, int color, float size) {
        ImageView iv = new ImageView(a);
        iv.setImageDrawable(Icons.draw(icon, color));
        iv.setLayoutParams(new LinearLayout.LayoutParams(px(size), px(size)));
        return iv;
    }

    /** gap between a row's children (design px). */
    private void gaps(LinearLayout r, float gap) {
        for (int i = 1; i < r.getChildCount(); i++) {
            View c = r.getChildAt(i);
            ViewGroup.LayoutParams p = c.getLayoutParams();
            LinearLayout.LayoutParams lp = p instanceof LinearLayout.LayoutParams ? (LinearLayout.LayoutParams) p : wrap();
            lp.leftMargin = px(gap);
            lp.gravity = Gravity.CENTER_VERTICAL;
            c.setLayoutParams(lp);
        }
    }

    // ---- switch ----------------------------------------------------------------------------------

    /** The switch with its word to the right ("On" / "Off", "Visible" / "Hidden", "Open" / "Closed"). */
    static final class OnOff extends TextView {
        final String onLabel, offLabel;
        final Look.SwitchDrawable sw;

        OnOff(Activity a, String onLabel, String offLabel, boolean on) {
            super(a);
            this.onLabel = onLabel;
            this.offLabel = offLabel;
            sw = Look.switchDrawable(a, on);
            sw.setBounds(0, 0, sw.getIntrinsicWidth(), sw.getIntrinsicHeight());
            setCompoundDrawables(sw, null, null, null);
            setCompoundDrawablePadding(Look.px(a, 12));
            show(on, false);
        }

        boolean isOn() { return sw.isOn(); }

        void show(boolean on, boolean animate) {
            sw.setOn(on, animate);
            setText(on ? onLabel : offLabel);
            setTextColor(on ? Look.TEXT : Look.MUTED);
        }
    }

    TextView onOff(String onLabel, String offLabel, boolean on) {
        OnOff t = new OnOff(a, onLabel, offLabel, on);
        t.setTextSize(TypedValue.COMPLEX_UNIT_PX, px(19));
        t.setTypeface(Look.font(700));
        t.setIncludeFontPadding(false);
        t.setGravity(Gravity.CENTER_VERTICAL);
        t.setSingleLine(true);
        t.setFocusable(false);
        t.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, px(34)));
        return t;
    }

    /** A toggle row (.tog): label (+ sub-line), the switch at the right; OK flips it, then tells l. */
    View toggleRow(String label, String sub, boolean on, Ui.ToggleListener l) {
        return toggleRow(label, sub, on, 80, l);
    }

    View toggleRow(String label, String sub, boolean on, float minHeight, final Ui.ToggleListener l) {
        LinearLayout r = rowBase(minHeight, 20, 16, CARD, Look.PAGE);
        r.addView(labels(label, 21, 500, sub, 17), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        final Look.SwitchDrawable sw = Look.switchDrawable(a, on);
        ImageView s = new ImageView(a);
        s.setImageDrawable(sw);
        r.addView(s, new LinearLayout.LayoutParams(px(52), px(30)));
        gaps(r, 16);
        clickable(r, () -> {
            sw.setOn(!sw.isOn(), true);
            if (l != null) l.onToggle(sw.isOn());
        });
        lift(r);
        return r;
    }

    /** A row that shows a value and opens something: value 18 MUTED + chevron 20 at the right. */
    View valueRow(String label, String sub, String value, Runnable click) {
        LinearLayout r = rowBase(80, 20, 16, CARD, Look.PAGE);
        r.addView(labels(label, 21, 500, sub, 17), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        if (value != null) r.addView(text(value, 18, MUTED, 400));
        r.addView(iconView(Icons.I.CHEV, MUTED, 20), new LinearLayout.LayoutParams(px(20), px(20)));
        gaps(r, 16);
        clickable(r, click);
        lift(r);
        return r;
    }

    // ---- segmented control and label box ---------------------------------------------------------

    static final int SEG_PLAIN = 0, SEG_COMPACT = 1, SEG_BOX = 2, SEG_TABS = 3;

    LinearLayout seg(String[] options, int on, Ui.ChoiceListener l) { return seg(options, on, SEG_PLAIN, l); }

    /**
     * One choice of a few (.seg): each option focusable, OK makes it the chosen one (white) and calls l.
     * variant: SEG_COMPACT (inside an option row), SEG_BOX (inside a label box), SEG_TABS (card + hairline).
     */
    LinearLayout seg(final String[] options, int on, int variant, final Ui.ChoiceListener l) {
        final LinearLayout track = new LinearLayout(a);
        track.setGravity(Gravity.CENTER_VERTICAL);
        track.setClipChildren(false);
        track.setClipToPadding(false);
        int fill = variant == SEG_COMPACT ? Look.OROW_SEG : variant == SEG_BOX ? Look.PAGE : CARD;
        track.setBackground(sectionTrack(fill, true));
        float h = hand(variant == SEG_COMPACT ? 46 : 48), size = variant == SEG_COMPACT ? 18 : 19, pad = variant == SEG_COMPACT ? 18 : 22;
        final int[] chosen = {on};
        final TextView[] views = new TextView[options.length];
        int in = inset();
        for (int i = 0; i < options.length; i++) {
            final int idx = i;
            TextView t = text(options[i], size, MUTED, 400);
            t.setGravity(Gravity.CENTER);
            t.setSingleLine(true);
            t.setPadding(px(pad) + in, 0, px(pad) + in, 0);
            Look.noShadow(t);
            clickable(t, () -> {
                chosen[0] = idx;
                for (int j = 0; j < views.length; j++) segStyle(views[j], j == idx);
                if (l != null) l.onChoice(idx);
            });
            lift(t, 1f); // a section stays in its place: grown, it would cover the lines beside it
            views[i] = t;
            sectionEnds.put(t, (i == 0 ? 1 : 0) | (i == options.length - 1 ? 2 : 0));
            t.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, px(h) + 2 * in));
            segStyle(t, i == on);
        }
        sections(track, views, false);
        segs.put(track, Boolean.TRUE);
        return track;
    }

    private final java.util.Map<View, Boolean> segs = new java.util.WeakHashMap<>();

    /**
     * Upright on a phone: a choice pill (seg) made as wide as the room it has, when its options fit there: each the
     * same share when the longest allows it, else each its own width plus a share of what is left. False: it is not a
     * seg or is wider than the room (the caller lets it slide sideways instead).
     */
    boolean fill(View control, int room) {
        if (!(control instanceof LinearLayout) || !segs.containsKey(control)) return false;
        LinearLayout track = (LinearLayout) control;
        int n = track.getChildCount(), in = inset(), widest = 0, sum = 0;
        if (n == 0) return false;
        for (int i = 0; i < n; i++) {
            View c = track.getChildAt(i);
            c.measure(View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
            int w = c.getMeasuredWidth() - 2 * in; // its face: the ring's room overlaps its neighbour's
            widest = Math.max(widest, w);
            sum += w;
        }
        int faces = room - 2 * in;
        if (sum > faces) return false;
        boolean even = widest * n <= faces;
        for (int i = 0; i < n; i++) {
            LinearLayout.LayoutParams lp = (LinearLayout.LayoutParams) track.getChildAt(i).getLayoutParams();
            lp.width = even ? 0 : ViewGroup.LayoutParams.WRAP_CONTENT;
            lp.weight = 1;
        }
        return true;
    }

    // ---- a pill cut into sections: tabs and choices (the top bar, the game menu, seg()) ---------------------

    /** Which end of its pill a section is: bit 1 = the first, bit 2 = the last. */
    private final java.util.Map<View, Integer> sectionEnds = new java.util.WeakHashMap<>();

    /** The pill behind a row of sections: drawn where the sections' faces are, inside their ring room. */
    Drawable sectionTrack(int fill, boolean line) {
        GradientDrawable bg = round(fill, PILL);
        if (line) bg.setStroke(Math.max(1, px(1)), KEY);
        int in = inset();
        LayerDrawable d = new LayerDrawable(new Drawable[]{bg});
        d.setLayerInset(0, in, in, in, in);
        return d;
    }

    /**
     * Puts sections side by side in their track: faces touch, with one line between two. Each view has its height
     * set (the face's height + 2 x inset()); stretch gives every section the same share of the track's width.
     */
    void sections(LinearLayout track, View[] views, boolean stretch) {
        int in = inset();
        // The lines are the row's own dividers, drawn by it: the track's children are its sections and nothing
        // else, so child i is option i for every screen that reads a pill (line views between them once made
        // Search cast a line to an option, and others focus or press the wrong one).
        GradientDrawable line = new GradientDrawable();
        line.setColor(KEY);
        line.setSize(Math.max(1, px(1)), 1);
        track.setDividerDrawable(line);
        track.setDividerPadding(in); // as tall as the faces: the sections keep `in` of ring room above and below
        track.setShowDividers(LinearLayout.SHOW_DIVIDER_MIDDLE);
        for (int i = 0; i < views.length; i++) {
            int h = views[i].getLayoutParams().height;
            // the overlap is on the sections, not on the line: a row adds a negative margin up only for a view
            // wider than it, so a 1 px line with one left the pill longer than its sections
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(stretch ? 0 : ViewGroup.LayoutParams.WRAP_CONTENT, h, stretch ? 1 : 0);
            if (i > 0) lp.leftMargin = -in;
            if (i < views.length - 1) lp.rightMargin = -in;
            track.addView(views[i], lp);
        }
    }

    /** A section's look: the chosen one is filled edge to edge (onFill) with lavender bold words. gap: what is behind the pill. */
    void sectionLook(TextView t, boolean first, boolean last, boolean on, int offColor, int offWeight, int gap) {
        sectionEnds.put(t, (first ? 1 : 0) | (last ? 2 : 0));
        ViewGroup.LayoutParams lp = t.getLayoutParams();
        float r = lp != null && lp.height > 0 ? (lp.height - 2 * inset()) / 2f : px(24);
        t.setBackground(Look.section(a, on ? onFill() : 0x00000000, first, last, r, gap));
        // starts in its state at once: the focus fade of a fresh drawable never got drawn on the TV
        t.getBackground().jumpToCurrentState();
        t.invalidate();
        int color = on ? Look.LAVENDER : offColor;
        t.setTextColor(color);
        t.setTypeface(Look.font(on ? 700 : offWeight));
        for (Drawable d : t.getCompoundDrawables()) if (d != null) d.setColorFilter(tintFilter(color));
    }

    private void sectionLook(TextView t, boolean on, int offColor, int offWeight, int gap) {
        Integer e = sectionEnds.get(t);
        int ends = e == null ? 0 : e;
        sectionLook(t, (ends & 1) != 0, (ends & 2) != 0, on, offColor, offWeight, gap);
    }

    private void segStyle(TextView t, boolean on) {
        sectionLook(t, on, MUTED, 400, Look.PAGE);
        CharSequence cur = t.getText();
        if (cur instanceof Spanned) {
            ForegroundColorSpan[] sp = ((Spanned) cur).getSpans(0, cur.length(), ForegroundColorSpan.class);
            if (sp.length > 0) {
                SpannableStringBuilder sb = new SpannableStringBuilder(cur);
                int st = sb.getSpanStart(sp[0]), en = sb.getSpanEnd(sp[0]);
                sb.removeSpan(sp[0]);
                sb.setSpan(new ForegroundColorSpan(on ? onQuiet() : DIM), st, en, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                t.setText(sb);
            }
        }
    }

    /** A count after an option's name (DIM; FAINT on the chosen one). */
    void segCount(TextView option, int n) {
        SpannableStringBuilder sb = new SpannableStringBuilder(option.getText().toString());
        sb.append(" ");
        int st = sb.length();
        sb.append(String.valueOf(n));
        boolean on = isOn(option);
        sb.setSpan(new ForegroundColorSpan(on ? onQuiet() : DIM), st, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        sb.setSpan(new Look.FontSpan(Look.font(400), option.getTextSize()), st, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        option.setText(sb);
    }

    /** A labelled control box (.ctl): icon + label, then the segmented control. */
    LinearLayout labelBox(Icons.Icon icon, String label, View seg) {
        LinearLayout box = new LinearLayout(a);
        box.setGravity(Gravity.CENTER_VERTICAL);
        box.setClipChildren(false);
        box.setClipToPadding(false);
        GradientDrawable bg = round(CARD, PILL);
        bg.setStroke(Math.max(1, px(1)), KEY);
        box.setBackground(bg);
        box.setPadding(px(22), 0, px(8), 0);
        box.setMinimumHeight(px(64));
        if (icon != null) box.addView(iconView(icon, Look.LAVENDER, 22), new LinearLayout.LayoutParams(px(22), px(22)));
        TextView l = text(label, 19, TEXT, 700);
        LinearLayout.LayoutParams ll = wrap();
        ll.leftMargin = icon != null ? px(9) : 0;
        box.addView(l, ll);
        LinearLayout.LayoutParams sl = wrap();
        sl.leftMargin = px(14);
        box.addView(seg, sl);
        return box;
    }

    /**
     * A choice of a few with its label: on a TV and wide, the labelled control box with every option showing
     * (labelBox + seg); upright on a phone, one chip "Sort  Name" that opens the options as a list. A screen that
     * turns builds it again for its new form (its re-arranging re-renders the page).
     */
    View choice(Icons.Icon icon, final String label, final String[] names, int on, int variant, final Ui.ChoiceListener l) {
        if (!Look.narrow(a)) return labelBox(icon, label, seg(names, on, variant, l));
        final int[] cur = {Math.max(0, Math.min(on, names.length - 1))};
        final TextView chip = chipI(icon, "", C_52, null);
        chip.setEllipsize(null);
        chipLabel(chip, label, names[cur[0]] + "  \u25BE");
        clickable(chip, () -> new Dlg.Builder(a, label).setSingleChoiceItems(names, cur[0], (d, i) -> {
            d.dismiss();
            if (i == cur[0]) return;
            cur[0] = i;
            chipLabel(chip, label, names[i] + "  \u25BE");
            if (l != null) l.onChoice(i);
        }).show());
        return chip;
    }

    /**
     * Children left to right, a new line when the next one doesn't fit (upright on a phone: a game's facts, a
     * line of buttons). A turn re-wraps it by itself. hGap / vGap in px, between the children's boxes (which keep
     * their focus-ring room: a negative gap overlaps the rooms, as elsewhere).
     */
    static final class FlowRow extends ViewGroup {
        private final int hGap, vGap;

        FlowRow(android.content.Context c, int hGap, int vGap) {
            super(c);
            this.hGap = hGap;
            this.vGap = vGap;
            setClipChildren(false);
            setClipToPadding(false);
        }

        @Override protected void onMeasure(int wSpec, int hSpec) {
            int mode = MeasureSpec.getMode(wSpec);
            int most = mode == MeasureSpec.UNSPECIFIED ? Integer.MAX_VALUE : MeasureSpec.getSize(wSpec) - getPaddingLeft() - getPaddingRight();
            int x = 0, y = 0, lineH = 0, used = 0;
            boolean any = false;
            for (int i = 0; i < getChildCount(); i++) {
                View v = getChildAt(i);
                if (v.getVisibility() == GONE) continue;
                measureChildWithMargins(v, wSpec, 0, MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED), 0);
                MarginLayoutParams lp = (MarginLayoutParams) v.getLayoutParams();
                int cw = v.getMeasuredWidth() + lp.leftMargin + lp.rightMargin, ch = v.getMeasuredHeight() + lp.topMargin + lp.bottomMargin;
                if (any && x + hGap + cw > most) { y += lineH + vGap; x = 0; lineH = 0; }
                else if (any) x += hGap;
                x += cw;
                lineH = Math.max(lineH, ch);
                used = Math.max(used, x);
                any = true;
            }
            int w = used + getPaddingLeft() + getPaddingRight(), h = (any ? y + lineH : 0) + getPaddingTop() + getPaddingBottom();
            setMeasuredDimension(resolveSize(w, wSpec), resolveSize(h, hSpec));
        }

        @Override protected void onLayout(boolean changed, int l, int t, int r, int b) {
            int most = r - l - getPaddingLeft() - getPaddingRight();
            int x = 0, y = 0, lineH = 0;
            boolean any = false;
            // a line's children are centred on the line: its children are gathered, then placed
            java.util.ArrayList<View> line = new java.util.ArrayList<>();
            java.util.ArrayList<Integer> xs = new java.util.ArrayList<>();
            for (int i = 0; i < getChildCount(); i++) {
                View v = getChildAt(i);
                if (v.getVisibility() == GONE) continue;
                MarginLayoutParams lp = (MarginLayoutParams) v.getLayoutParams();
                int cw = v.getMeasuredWidth() + lp.leftMargin + lp.rightMargin, ch = v.getMeasuredHeight() + lp.topMargin + lp.bottomMargin;
                if (any && x + hGap + cw > most) {
                    place(line, xs, y, lineH);
                    line.clear();
                    xs.clear();
                    y += lineH + vGap; x = 0; lineH = 0;
                } else if (any) x += hGap;
                xs.add(x);
                x += cw;
                lineH = Math.max(lineH, ch);
                line.add(v);
                any = true;
            }
            place(line, xs, y, lineH);
        }

        private void place(java.util.List<View> line, java.util.List<Integer> xs, int y, int lineH) {
            for (int i = 0; i < line.size(); i++) {
                View v = line.get(i);
                MarginLayoutParams lp = (MarginLayoutParams) v.getLayoutParams();
                int left = getPaddingLeft() + xs.get(i) + lp.leftMargin;
                int top = getPaddingTop() + y + (lineH - v.getMeasuredHeight() - lp.topMargin - lp.bottomMargin) / 2 + lp.topMargin;
                v.layout(left, top, left + v.getMeasuredWidth(), top + v.getMeasuredHeight());
            }
        }

        @Override protected boolean checkLayoutParams(ViewGroup.LayoutParams p) { return p instanceof MarginLayoutParams; }
        @Override protected ViewGroup.LayoutParams generateDefaultLayoutParams() { return new MarginLayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT); }
        @Override public ViewGroup.LayoutParams generateLayoutParams(android.util.AttributeSet attrs) { return new MarginLayoutParams(getContext(), attrs); }
        @Override protected ViewGroup.LayoutParams generateLayoutParams(ViewGroup.LayoutParams p) { return new MarginLayoutParams(p); }
    }

    // ---- small shared pieces -----------------------------------------------------------------------

    /** 18/700 caps lavender. */
    TextView eyebrow(String s) {
        TextView t = text(s, 18, Look.LAVENDER, 700);
        Look.caps(t, .14f);
        return t;
    }

    /** A menu's section head: 17/700 caps DIM. */
    TextView menuHead(String s) {
        TextView t = text(s, 17, DIM, 700);
        Look.caps(t, .14f);
        t.setPadding(px(18), px(18), px(18), px(6));
        return t;
    }

    /** A person's initial in a circle. border: 3 (dark ring, .ava), 4 (card ring, over art) or 0. */
    TextView avatar(String name, int color, float size, float initial, float border) {
        return avatar(name, color, size, initial, border, border == 3 ? Look.PAGE_DARK_TEXT : CARD);
    }

    TextView avatar(String name, int color, float size, float initial, float border, int borderColor) {
        String n = name == null ? "" : name.trim();
        TextView t = text(n.isEmpty() ? "?" : n.substring(0, 1).toUpperCase(java.util.Locale.ROOT), initial, Look.WHITE, 700);
        t.setGravity(Gravity.CENTER);
        GradientDrawable g = Look.oval(color);
        if (border > 0) g.setStroke(px(border), borderColor);
        t.setBackground(g);
        t.setLayoutParams(new LinearLayout.LayoutParams(px(size), px(size)));
        return t;
    }

    /** An empty seat: dashed circle with its number. party: with the 3 px card ring of the party's avatar row. */
    TextView emptySeat(int number, boolean party) {
        TextView t = text(String.valueOf(number), 34, MUTED, 700);
        t.setGravity(Gravity.CENTER);
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.OVAL);
        g.setColor(0);
        g.setStroke(px(2), Look.FAINT, px(6), px(6));
        if (party) {
            LayerDrawable l = new LayerDrawable(new Drawable[]{Look.oval(CARD), g});
            l.setLayerInset(1, px(3), px(3), px(3), px(3));
            t.setBackground(l);
            t.setLayoutParams(new LinearLayout.LayoutParams(px(98), px(98)));
        } else {
            t.setBackground(g);
            t.setLayoutParams(new LinearLayout.LayoutParams(px(92), px(92)));
        }
        return t;
    }

    /** "P2" in the seat's colour. seat: 1-4. */
    TextView seatChip(String label, int seat) {
        TextView t = text(label, 19, Look.WHITE, 800);
        t.setGravity(Gravity.CENTER);
        t.setSingleLine(true);
        t.setPadding(px(14), 0, px(14), 0);
        t.setBackground(round(Look.SEATS[Math.max(0, Math.min(3, seat - 1))], 14));
        t.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, px(40)));
        return t;
    }

    // ---- hints bar -------------------------------------------------------------------------------

    /** The bar along the bottom: key glyph + what it does, e.g. hints("OK","Open","Back","Leave"). Not focusable. */
    View hints(String... pairs) {
        LinearLayout bar = new LinearLayout(a);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(px(96), Math.max(1, px(1)), px(96), 0);
        GradientDrawable line = new GradientDrawable();
        line.setColor(Look.HBAR_LINE);
        GradientDrawable body = new GradientDrawable();
        body.setColor(Look.PAGE);
        LayerDrawable bg = new LayerDrawable(new Drawable[]{line, body});
        bg.setLayerInset(1, 0, Math.max(1, px(1)), 0, 0);
        bar.setBackground(bg);
        bar.setFocusable(false);
        if (Device.touch(a)) bar.setVisibility(View.GONE); // a legend of buttons says nothing to a finger: the page gets the room
        for (int i = 0; i + 1 < pairs.length; i += 2) {
            LinearLayout item = new LinearLayout(a);
            item.setGravity(Gravity.CENTER_VERTICAL);
            item.addView(key(pairs[i]));
            item.addView(text(pairs[i + 1], 21, SOFT, 400));
            LinearLayout.LayoutParams il = wrap();
            if (i > 0) il.leftMargin = px(40);
            bar.addView(item, il);
        }
        return bar;
    }

    /**
     * How tall a page's content is: on a TV the 995 above the hints bar; on a phone or tablet all the height there
     * is (no hints bar there, and the screen is not 1080 design px tall).
     */
    int contentHeight() { return Device.tv(a) ? px(995) : ViewGroup.LayoutParams.MATCH_PARENT; }

    /** content above (995 high on a TV), the hints bar (85) at the bottom. */
    void mountHints(FrameLayout root, View content, String... pairs) {
        if (content.getParent() == null) root.addView(content, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, contentHeight(), Gravity.TOP));
        else {
            ViewGroup.LayoutParams p = content.getLayoutParams();
            p.height = contentHeight();
            content.setLayoutParams(p);
        }
        root.addView(hints(pairs), new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, px(85), Gravity.BOTTOM));
    }

    // ---- top bar ---------------------------------------------------------------------------------

    interface TabPick { void pick(int i); }

    /** What the top bar shows and does. open: -1 none (Party), 0..2 the tabs, 3 Search, 4 Play together. */
    static final class Bar {
        String[] tabs;
        int open = -1;
        TabPick pick;
        Runnable search, together, settings;
    }

    /** Set before topBar(): "Update 0.16.0" shows a chip that opens Settings > Updates (null: none). */
    String updateLabel;
    Runnable updateClick;
    /** Set before topBar(): how many other people are playing on the server right now (shown on the chip). */
    int togetherCount;
    LinearLayout togetherChip;
    private TextView togetherText, togetherBubble, togetherYou;
    private static final Icons.Icon[] TAB_ICONS = {Icons.I.HOME, Icons.I.PAD, Icons.I.BOOKMARKS};

    /**
     * Logo, the tabs pill (LB, Home, Consoles, Collections, Search, RB), Play together, Controllers, Settings, clock.
     * 150 high, full width (its own 96 px sides). Tabs land in into[]; Search carries the tag "search".
     */
    View topBar(final Bar b, TextView[] into) {
        LinearLayout bar = new LinearLayout(a);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setClipChildren(false);
        bar.setClipToPadding(false);
        bar.setPadding(px(96), 0, px(96), 0);
        int in = inset();

        ImageView logo = new ImageView(a);
        logo.setImageResource(R.drawable.logo_mark_small);   // the brand mark: its own purple, not the accent setting
        logo.setScaleType(ImageView.ScaleType.FIT_CENTER);
        logo.setFocusable(false);
        bar.addView(logo, new LinearLayout.LayoutParams(px(52), px(52)));

        // the tabs: one pill cut into sections by lines, the open one filled; LB / RB outside it, at its ends
        LinearLayout tabs = new LinearLayout(a);
        tabs.setGravity(Gravity.CENTER_VERTICAL);
        tabs.setClipChildren(false);
        tabs.setClipToPadding(false);
        tabs.setBackground(sectionTrack(Look.CARD_85, true));
        TextView lb = key("LB", 40, 17);
        quietKey(lb);
        ((LinearLayout.LayoutParams) lb.getLayoutParams()).leftMargin = px(16);
        if (Device.touch(a)) lb.setVisibility(View.GONE); // a finger taps the tabs: no shoulder buttons to tell
        bar.addView(lb);
        int count = b.tabs == null ? 0 : b.tabs.length;
        TextView[] secs = new TextView[count + (b.search != null ? 1 : 0)];
        for (int i = 0; i < count; i++) {
            final int idx = i;
            // A tab opens with OK or Down (and LB / RB), not by passing over it on the way to Search or Settings.
            secs[i] = chipI(i < TAB_ICONS.length ? TAB_ICONS[i] : null, b.tabs[i], C_TAB, () -> { if (b.pick != null) b.pick.pick(idx); });
            if (into != null && i < into.length) into[i] = secs[i];
        }
        if (b.search != null) {
            // Search sits with the tabs: Right from the last tab (or RB past it) reaches it
            secs[count] = chipI(Icons.I.SEARCH, "Search", C_TAB, b.search);
            secs[count].setTag("search");
        }
        for (int i = 0; i < secs.length; i++) {
            lift(secs[i], 1f);
            secs[i].getLayoutParams().height = px(60) + 2 * in; // as tall as the pill on the right
            sectionEnds.put(secs[i], (i == 0 ? 1 : 0) | (i == secs.length - 1 ? 2 : 0));
            styleTab(secs[i], i < count ? i == b.open : b.open == 3);
        }
        sections(tabs, secs, false);
        LinearLayout.LayoutParams tpl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tpl.leftMargin = px(8) - in;
        bar.addView(tabs, tpl);
        TextView rb = key("RB", 40, 17);
        quietKey(rb);
        ((LinearLayout.LayoutParams) rb.getLayoutParams()).leftMargin = px(8) - in;
        if (Device.touch(a)) rb.setVisibility(View.GONE);
        bar.addView(rb);

        bar.addView(new View(a), new LinearLayout.LayoutParams(0, 1, 1));

        // the right side is one pill too (update, Play together, controllers, who's playing, settings), like the
        // tabs on the left; the clock sits outside it, as the logo does. Items are 52 high: 4 px of pill above/below.
        final LinearLayout bar0 = bar;
        LinearLayout group = new LinearLayout(a);
        group.setGravity(Gravity.CENTER_VERTICAL);
        group.setClipChildren(false);
        group.setClipToPadding(false);
        GradientDrawable gbg = round(Look.CARD_85, 34);
        gbg.setStroke(Math.max(1, px(1)), KEY);
        LayerDrawable gl = new LayerDrawable(new Drawable[]{gbg});
        gl.setLayerInset(0, in - px(6), in - px(4), in - px(6), in - px(4));
        group.setBackground(gl);
        bar = group;
        // between items inside the pill: a line, as between the tabs (rings overlap, the focused one on top)
        final int gap = px(4) - in - Math.max(1, px(1));
        final LinearLayout group0 = group;
        final Runnable line = () -> {
            View v = new View(a);
            v.setBackgroundColor(KEY);
            LinearLayout.LayoutParams ll = new LinearLayout.LayoutParams(Math.max(1, px(1)), px(60));
            ll.leftMargin = px(4) - in;
            group0.addView(v, ll);
        };

        boolean first = true;
        if (updateLabel != null) {
            TextView up = text(updateLabel + " ready", 19, TEXT, 700);
            up.setSingleLine(true);
            up.setGravity(Gravity.CENTER_VERTICAL);
            GradientDrawable dot = Look.oval(Look.LAVENDER);
            dot.setSize(px(10), px(10));
            dot.setBounds(0, 0, px(10), px(10));
            up.setCompoundDrawables(dot, null, null, null);
            up.setCompoundDrawablePadding(px(10));
            up.setPadding(px(16) + in, 0, px(20) + in, 0);
            up.setBackground(Look.control(a, round(Look.RAISED, PILL), PILL));
            Look.noShadow(up);
            clickable(up, updateClick);
            lift(up);
            bar.addView(up, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, px(52) + 2 * in));
            first = false;
        }

        // everything about playing with other people: who's playing now, joining, what others see of yours
        // (in a party: the chip says so and takes you back to it)
        final Runnable together = b.together != null ? b.together
                : () -> a.startActivity(Party.in() ? Party.screen(a) : new android.content.Intent(a, TogetherActivity.class));
        togetherChip = new LinearLayout(a);
        togetherChip.setGravity(Gravity.CENTER_VERTICAL);
        togetherChip.setPadding(px(18) + in, 0, px(10) + in, 0);
        Look.noShadow(togetherChip);
        togetherText = text("Play together", 19, TEXT, 700);
        togetherText.setSingleLine(true);
        togetherChip.addView(togetherText);
        togetherBubble = text("0", 17, MUTED, 700);
        togetherBubble.setGravity(Gravity.CENTER);
        togetherBubble.setMinWidth(px(30));
        togetherBubble.setPadding(px(9), 0, px(9), 0);
        LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, px(30));
        bl.leftMargin = px(10);
        togetherChip.addView(togetherBubble, bl);
        togetherYou = text("", 17, TEXT, 500);
        togetherYou.setSingleLine(true);
        togetherYou.setAlpha(.75f);
        togetherYou.setPadding(0, 0, px(6), 0);
        LinearLayout.LayoutParams yl = wrap();
        yl.leftMargin = px(10);
        togetherChip.addView(togetherYou, yl);
        clickable(togetherChip, together);
        lift(togetherChip);
        LinearLayout.LayoutParams tgl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, px(52) + 2 * in);
        if (!first) { line.run(); tgl.leftMargin = gap; }
        bar.addView(togetherChip, tgl);
        setTogether(togetherCount);

        final Runnable players = () -> a.startActivity(new android.content.Intent(a, PlayersActivity.class).putExtra(SettingsActivity.EXTRA_BACK, SettingsActivity.backFrom(a)));
        final FrameLayout pads = iconButton(Icons.I.PAD, "", players);
        line.run();
        ((LinearLayout.LayoutParams) pads.getLayoutParams()).leftMargin = gap;
        plain(pads);
        bar.addView(pads);
        showPads(pads);
        // controllers coming and going while the bar is up
        final android.hardware.input.InputManager im = (android.hardware.input.InputManager) a.getSystemService(android.content.Context.INPUT_SERVICE);
        final android.hardware.input.InputManager.InputDeviceListener padsChanged = new android.hardware.input.InputManager.InputDeviceListener() {
            @Override public void onInputDeviceAdded(int id) { showPads(pads); }
            @Override public void onInputDeviceRemoved(int id) { showPads(pads); }
            @Override public void onInputDeviceChanged(int id) { showPads(pads); }
        };
        pads.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            @Override public void onViewAttachedToWindow(View v) {
                if (im != null) im.registerInputDeviceListener(padsChanged, new android.os.Handler(android.os.Looper.getMainLooper()));
                showPads(pads);
            }
            @Override public void onViewDetachedFromWindow(View v) {
                if (im != null) im.unregisterInputDeviceListener(padsChanged);
                ((IconButton) pads).dropTip();
            }
        });

        // who's playing: this person's face; opens the picker (switch, or "+" to add someone)
        boolean ready = updateLabel != null;
        FrameLayout gear = iconButton(Icons.I.GEAR, ready ? "Settings · update ready" : "Settings", b.settings);
        line.run();
        ((LinearLayout.LayoutParams) gear.getLayoutParams()).leftMargin = gap;
        plain(gear);
        bar.addView(gear);
        setDot(gear, ready);
        bar = bar0;
        bar.addView(group, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, px(52) + 2 * in));

        // who's playing: its own chip at the far end, as RomM has it; opens the picker (switch, or "+" to add someone)
        View last = gear;
        Profiles.Profile who = Profiles.active(a);
        if (who != null) {
            LinearLayout user = userChip(who.name, Profiles.colour(a, who),
                    () -> a.startActivity(new android.content.Intent(a, ProfilesActivity.class)));
            LinearLayout.LayoutParams ul = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, px(52) + 2 * in);
            ul.leftMargin = px(12) - 2 * in;
            bar.addView(user, ul);
            last = user;
        }
        if (last.getId() == View.NO_ID) last.setId(View.generateViewId()); // Right past the last item stays (it dropped onto the page)
        last.setNextFocusRightId(last.getId());

        TextClock clock = new TextClock(a);
        clock.setFormat12Hour("h:mm");
        clock.setFormat24Hour("H:mm");
        clock.setTextColor(SOFT);
        clock.setTextSize(TypedValue.COMPLEX_UNIT_PX, px(22));
        clock.setTypeface(Look.font(500));
        clock.setIncludeFontPadding(false);
        clock.setPadding(px(10), 0, 0, 0);
        clock.setFocusable(false);
        LinearLayout.LayoutParams cl = wrap();
        cl.leftMargin = px(16) - in;
        bar.addView(clock, cl);
        return bar;
    }

    /** Heights upright on a phone, in design px: the short top row and the tab bar along the bottom. */
    static final int TOP_N = 112, TABS_N = 128;

    /**
     * The top bar of a screen that turns, in both its forms. wide: the bar above (on a TV the only one, built as
     * always). On a phone or tablet also compact (a short top row: the logo, Settings
     * with the update dot, who's playing) and tabs (Home, Consoles, Collections, Together with its count and Search along the bottom, in
     * reach of a thumb), shown instead of wide while the screen is upright (setForm). The screen puts wide and
     * compact at its top and tabs at its bottom; none is built again on a turn, so the counts stay live.
     */
    final class TopBar {
        final View wide;
        final LinearLayout compact, tabs;
        private final TextView[] wideTabs;
        private final ImageView[] tabIcons;
        private final TextView[] tabLabels;
        private final Icons.Icon[] icons;
        private final int count;
        private int form = Device.WIDE, open = -1;
        /** Play together's tab: its cell, the count on its icon, and how many play or are in your party (0: quiet). */
        private TextView badge;
        private View cell;
        private int live;

        private TopBar(View wide, TextView[] wideTabs, LinearLayout compact, LinearLayout tabs, ImageView[] tabIcons,
                       TextView[] tabLabels, Icons.Icon[] icons, int count) {
            this.wide = wide;
            this.wideTabs = wideTabs;
            this.compact = compact;
            this.tabs = tabs;
            this.tabIcons = tabIcons;
            this.tabLabels = tabLabels;
            this.icons = icons;
            this.count = count;
        }

        /** Device.WIDE: the bar above; Device.NARROW: the short row and the bottom tabs. A TV is always wide. */
        void setForm(int f) {
            if (compact == null) return;
            form = f;
            boolean n = f == Device.NARROW;
            wide.setVisibility(n ? View.GONE : View.VISIBLE);
            compact.setVisibility(n ? View.VISIBLE : View.GONE);
            tabs.setVisibility(n ? View.VISIBLE : View.GONE);
        }

        /** The open tab in both sets: 0.. the tabs, 3 Search, 4 Play together (along the bottom only), -1 none. */
        void open(int i) {
            open = i;
            for (int t = 0; t < wideTabs.length; t++) if (wideTabs[t] != null) styleTab(wideTabs[t], t == i);
            if (tabIcons == null) return;
            for (int t = 0; t < tabIcons.length; t++) {
                boolean people = t == count;
                boolean on = t < count ? t == i : people ? i == 4 : i == 3;
                // Play together is green while someone plays or you are in a party (the open tab stays lavender)
                int color = on ? Look.LAVENDER : people && live > 0 ? GREEN : MUTED;
                tabIcons[t].setImageDrawable(Icons.draw(icons[t], color, px(40)));
                tabLabels[t].setTextColor(color);
                tabLabels[t].setTypeface(Look.font(on ? 700 : 500));
            }
            if (badge != null) {
                badge.setText(String.valueOf(live));
                badge.setVisibility(live > 0 ? View.VISIBLE : View.GONE);
            }
        }

        /** How many play on the server, or are in your party: Play together's tab shows it. says: for a screen reader. */
        void live(int n, String says) {
            live = n;
            if (cell != null) cell.setContentDescription(says);
            open(open);
        }

        /** Room the bar takes at the top of the page, in px. */
        int topH() { return form == Device.NARROW ? px(TOP_N) : px(150); }

        /** Room the tabs take at the bottom of the page, in px (0 wide). */
        int bottomH() { return form == Device.NARROW ? px(TABS_N) : 0; }
    }

    /** The top bar (topBar), and on a phone or tablet its upright pieces too: see TopBar. Tabs land in into[]. */
    TopBar bar(final Bar b, TextView[] into) {
        TextView[] wideTabs = into != null ? into : new TextView[b.tabs == null ? 0 : b.tabs.length];
        boolean was = floors;
        floors = false; // the wide bar is the same whichever way the phone was held when it was made
        View wide;
        try { wide = topBar(b, wideTabs); } finally { floors = was; }
        if (Device.tv(a)) return new TopBar(wide, wideTabs, null, null, null, null, null, 0);
        int in = inset();

        // upright: a short row along the top
        LinearLayout row = new LinearLayout(a);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setClipChildren(false);
        row.setClipToPadding(false);
        row.setPadding(px(40), 0, px(40) - in, 0);
        row.setBackgroundColor(Look.PAGE); // the page scrolls under it, not through it
        row.setClickable(true);
        ImageView logo = new ImageView(a);
        logo.setImageResource(R.drawable.logo_mark_small);
        logo.setScaleType(ImageView.ScaleType.FIT_CENTER);
        logo.setFocusable(false);
        row.addView(logo, new LinearLayout.LayoutParams(px(60), px(60)));
        row.addView(new View(a), new LinearLayout.LayoutParams(0, 1, 1));
        // (Play together is a tab along the bottom, with its count: tabsFor)
        FrameLayout gear = iconButton(Icons.I.GEAR, "", b.settings);
        big(gear);
        setDot(gear, updateLabel != null);
        row.addView(gear);
        Profiles.Profile who = Profiles.active(a);
        if (who != null) {
            TextView face = avatar(who.name, Profiles.colour(a, who), Look.HAND_N, 32, 0);
            FrameLayout f = new FrameLayout(a);
            f.setBackground(Look.control(a, round(0x00000000, PILL), PILL));
            Look.noShadow(f);
            f.addView(face, new FrameLayout.LayoutParams(px(Look.HAND_N), px(Look.HAND_N), Gravity.CENTER));
            clickable(f, () -> a.startActivity(new android.content.Intent(a, ProfilesActivity.class)));
            LinearLayout.LayoutParams fl = new LinearLayout.LayoutParams(px(Look.HAND_N) + 2 * in, px(Look.HAND_N) + 2 * in);
            fl.leftMargin = px(16) - 2 * in;
            row.addView(f, fl);
        }
        setTogether(togetherCount);

        TopBar t = tabsFor(b, wide, wideTabs, row);
        t.open(b.open);
        t.setForm(Look.form(a));
        return t;
    }

    /**
     * The library's tabs along the bottom for a screen below them (a console's page, a grid, a list of collections,
     * a game's page): the same five, `open` lit; a tap goes to that tab of the library (TvActivity.underTab).
     */
    LinearLayout tabsBelow(int open, TabPick pick, Runnable search) {
        Bar b = new Bar();
        b.tabs = LibraryActivity.TABS;
        b.pick = pick;
        b.search = search;
        TopBar t = tabsFor(b, null, new TextView[0], null);
        t.open(open);
        return t.tabs;
    }

    /** Play together from anywhere: the party you are in, else its screen. */
    static void toTogether(Activity a) {
        a.startActivity(Party.in() ? Party.screen(a) : new android.content.Intent(a, TogetherActivity.class)
                .addFlags(android.content.Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)); // (the one already open, not a second)
    }

    /** How many play or are in your party, as any bar last heard it: a bar made later starts from it. */
    private static int liveSeen;

    /** The tabs along the bottom (upright on a phone): an icon over its name, in reach of the thumb. */
    private TopBar tabsFor(final Bar b, View wide, TextView[] wideTabs, LinearLayout row) {
        LinearLayout tabs = new LinearLayout(a);
        tabs.setGravity(Gravity.CENTER_VERTICAL);
        tabs.setPadding(px(8), Math.max(1, px(1)), px(8), 0);
        GradientDrawable line = new GradientDrawable();
        line.setColor(Look.HBAR_LINE);
        GradientDrawable body = new GradientDrawable();
        body.setColor(Look.PAGE);
        LayerDrawable bg = new LayerDrawable(new Drawable[]{line, body});
        bg.setLayerInset(1, 0, Math.max(1, px(1)), 0, 0);
        tabs.setBackground(bg);
        tabs.setClickable(true); // a tap between the tabs doesn't reach the page under them
        // the library's tabs, then Play together (its count on it), then Search
        final Runnable together = b.together != null ? b.together : () -> toTogether(a);
        int count = b.tabs == null ? 0 : b.tabs.length, n = count + 1 + (b.search != null ? 1 : 0);
        ImageView[] tabIcons = new ImageView[n];
        TextView[] tabLabels = new TextView[n];
        Icons.Icon[] icons = new Icons.Icon[n];
        TextView badge = null;
        for (int i = 0; i < n; i++) {
            final int idx = i;
            boolean people = i == count, search = i == count + 1;
            icons[i] = search ? Icons.I.SEARCH : people ? Icons.I.PEOPLE : i < TAB_ICONS.length ? TAB_ICONS[i] : Icons.I.HOME;
            LinearLayout cell = new LinearLayout(a);
            cell.setOrientation(LinearLayout.VERTICAL);
            cell.setGravity(Gravity.CENTER);
            cell.setBackground(Look.control(a, round(0x00000000, 20), 20));
            Look.noShadow(cell);
            ImageView iv = new ImageView(a);
            if (people) { // the count of who plays (or is in your party) sits on the icon's corner
                FrameLayout holder = new FrameLayout(a);
                holder.setClipChildren(false);
                holder.addView(iv, new FrameLayout.LayoutParams(px(40), px(40), Gravity.CENTER));
                int ring = px(3);
                badge = text("", 13, Look.GREEN_TEXT, 700);
                badge.setGravity(Gravity.CENTER);
                badge.setSingleLine(true);
                LayerDrawable bb = new LayerDrawable(new Drawable[]{round(Look.PAGE, 16), round(GREEN, 13)});
                bb.setLayerInset(1, ring, ring, ring, ring);
                badge.setBackground(bb);
                badge.setPadding(px(6) + ring, 0, px(6) + ring, 0);
                badge.setMinWidth(px(26) + 2 * ring);
                badge.setVisibility(View.GONE);
                FrameLayout.LayoutParams bl = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, px(26) + 2 * ring, Gravity.TOP | Gravity.END);
                bl.topMargin = -px(8);
                holder.addView(badge, bl);
                cell.setClipChildren(false);
                cell.addView(holder, new LinearLayout.LayoutParams(px(84), px(40)));
            } else cell.addView(iv, new LinearLayout.LayoutParams(px(40), px(40)));
            // (15: the smallest text there is in the hand, so five names fit a narrow phone)
            TextView label = text(search ? "Search" : people ? "Together" : b.tabs[i], 15, MUTED, 500);
            label.setSingleLine(true);
            LinearLayout.LayoutParams ll = wrap();
            ll.topMargin = px(6);
            cell.addView(label, ll);
            clickable(cell, search ? b.search : people ? together : () -> { if (b.pick != null) b.pick.pick(idx); });
            if (search) cell.setTag("search");
            if (people) cell.setTag("together");
            tabs.addView(cell, new LinearLayout.LayoutParams(0, Math.max(px(Look.TAP_N), px(TABS_N) - px(8)), 1));
            tabIcons[i] = iv;
            tabLabels[i] = label;
        }
        TopBar t = new TopBar(wide, wideTabs, row, tabs, tabIcons, tabLabels, icons, count);
        t.badge = badge;
        t.cell = tabs.getChildAt(count);
        t.live = liveSeen;
        bottomTabs = t;
        return t;
    }

    /** The tabs along the bottom this was last asked for (upright on a phone), or null: Play together's count lands there. */
    private TopBar bottomTabs;

    /** An icon button at the upright row's size: Look.HAND_N showing (40 dp), the same as the face beside it. */
    private void big(FrameLayout f) {
        int in = inset();
        f.setLayoutParams(new LinearLayout.LayoutParams(px(Look.HAND_N) + 2 * in, px(Look.HAND_N) + 2 * in));
        View icon = f.getChildAt(0);
        icon.setLayoutParams(new FrameLayout.LayoutParams(px(32), px(32), Gravity.CENTER));
    }

    /** LB / RB at the ends of the tabs: there, but not louder than the tabs. */
    void quietKey(TextView k) {
        GradientDrawable g = round(0x00000000, 12);
        g.setStroke(Math.max(1, px(1.5f)), Look.DEEP);
        k.setBackground(g);
        k.setTextColor(MUTED);
    }

    /** A top-bar item inside the right-hand pill: no fill of its own (the pill is the surface), ring on focus. */
    private void plain(View v) { v.setBackground(Look.control(a, round(0x00000000, PILL), PILL)); }

    /** Who's playing, as RomM shows the user: face, name, a small arrow. Opens the profile picker. */
    private LinearLayout userChip(String name, int colour, Runnable click) {
        LinearLayout c = new LinearLayout(a);
        c.setGravity(Gravity.CENTER_VERTICAL);
        int in = inset();
        c.setPadding(px(8) + in, 0, px(14) + in, 0);
        GradientDrawable bg = round(Look.CARD_85, PILL);
        bg.setStroke(Math.max(1, px(1)), KEY);
        c.setBackground(Look.control(a, bg, PILL));
        Look.noShadow(c);
        c.addView(avatar(name, colour, 36, 19, 0), new LinearLayout.LayoutParams(px(36), px(36)));
        TextView n = text(name, 19, TEXT, 500);
        n.setSingleLine(true);
        n.setEllipsize(TextUtils.TruncateAt.END);
        n.setMaxWidth(px(170));
        LinearLayout.LayoutParams nl = wrap();
        nl.leftMargin = px(10);
        c.addView(n, nl);
        ImageView chev = new ImageView(a);
        chev.setImageDrawable(Icons.draw(Icons.I.CHEV, MUTED, px(18)));
        chev.setRotation(90);
        LinearLayout.LayoutParams cl = new LinearLayout.LayoutParams(px(18), px(18));
        cl.leftMargin = px(8);
        c.addView(chev, cl);
        clickable(c, click);
        lift(c);
        return c;
    }

    private void showPads(FrameLayout pads) {
        int n = PadBridge.connectedControllers();
        setBadge(pads, n);
        setTooltip(pads, "Players & controllers · " + (n == 0 ? "none switched on" : n + " switched on"));
    }

    static String togetherLabel(int playing) {
        if (Party.in()) {
            int n = Party.members.size();
            return (Party.hosting ? "Your party" : "Party") + "  ·  " + (Party.game != null ? "playing" : n == 1 ? "just you" : n + " in it");
        }
        return "Play together" + (playing > 0 ? "  ·  " + playing + " playing" : "");
    }

    /** The count on the top bar's Play together chip, when the list changed while the bar is up (also re-reads Visible / Open). */
    void setTogether(int playing) {
        togetherCount = playing;
        boolean party = Party.in();
        boolean green = playing > 0 || party;
        liveSeen = green ? (party ? Party.members.size() : playing) : 0;
        if (bottomTabs != null) bottomTabs.live(liveSeen, togetherLabel(playing)); // upright: the tab along the bottom
        if (togetherChip == null) return;
        togetherText.setText(party ? (Party.hosting ? "Your party" : "Party") : "Play together");
        togetherBubble.setText(String.valueOf(party ? Party.members.size() : playing));
        int color = green ? GREEN : TEXT;
        togetherText.setTextColor(color);
        togetherText.setCompoundDrawables(Icons.draw(Icons.I.PEOPLE, color, px(22)), null, null, null);
        togetherText.setCompoundDrawablePadding(px(10));
        togetherBubble.setBackground(round(green ? GREEN : Look.DEEP, 15));
        togetherBubble.setTextColor(green ? Look.GREEN_TEXT : MUTED);
        Store st = new Store(a);
        // the everyday state (visible, others can join) says nothing: only what differs from it is worth the room
        String you = st.hidden() ? "you: hidden" : st.playWithOthers() ? "" : "joining closed";
        togetherYou.setText(you);
        togetherYou.setVisibility(you.isEmpty() ? View.GONE : View.VISIBLE);
        togetherYou.setTextColor(color);
        togetherBubble.setVisibility(green ? View.VISIBLE : View.GONE);
        togetherChip.setPadding(px(16) + inset(), 0, px(green || !you.isEmpty() ? 10 : 16) + inset(), 0);
        togetherChip.setBackground(Look.control(a, round(green ? Look.GREEN_BG : 0x00000000, PILL), PILL));
    }

    /** The open tab's section of the pill is filled; the others are plain words on it. */
    void styleTab(TextView t, boolean on) {
        sectionLook(t, on, SOFT, 500, Look.PAGE);
    }
}
