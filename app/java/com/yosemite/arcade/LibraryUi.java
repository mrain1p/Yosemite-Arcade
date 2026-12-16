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

    /**
     * The library's note for a page or list with nothing to show, or that couldn't load (one muted line, wrapping):
     * a Library tab's, a list page's under its header, Search's under its title. Say what would fill it.
     */
    TextView emptyNote(String words) {
        return text(words, 22, Look.MUTED, 400);
    }

    /** An empty note says these words (null: it goes, keeping its words). */
    static void say(TextView note, String words) {
        if (words != null) note.setText(words);
        note.setVisibility(words == null ? View.GONE : View.VISIBLE);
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

    // ---- a game's cover: its marks, and a game nothing here can run ------------------------------

    static final float COVER_W = 180, COVER_H = 252;

    /** Nothing here can run it (no stream, no in-browser emulator), once the server's streamed consoles are known. */
    static boolean unplayable(Library.Game g) {
        return g != null && Library.how(g.platform) == How.NOWHERE;
    }

    /** An unplayable game's art: dimmed and greyed (still listed, but out of the way); off: as it is. */
    static void veil(ImageView art, boolean on) {
        art.setAlpha(on ? .38f : 1f);
        if (on) {
            ColorMatrix m = new ColorMatrix();
            m.setSaturation(.4f);
            art.setColorFilter(new ColorMatrixColorFilter(m));
        } else {
            art.clearColorFilter();
        }
    }

    /**
     * A cover's badges ("8P", the console, region and languages, "2 versions", "Newest", "Can't play here yet") on a
     * TV and a wide page: 17 px (nothing under 17), 32 high, 11 at the sides. Upright on a phone each keeps the size it
     * has there (the upright text rules, Look.text) and 28 high.
     */
    static final float BADGE_TEXT = 17, BADGE_H = 32, BADGE_PAD = 11;

    /** Upright on a phone: the badges keep their own sizes there. */
    private boolean handBadges() { return floors && Look.narrow(a); }

    /** A badge's text size: 17, or upright on a phone the size given (what it had there). */
    float badgeText(float upright) { return handBadges() ? upright : BADGE_TEXT; }

    /** A badge's height in design px. */
    float badgeH() { return handBadges() ? 28 : BADGE_H; }

    /** A badge's room at its sides, or upright on a phone the room given. */
    float badgePad(float upright) { return handBadges() ? upright : BADGE_PAD; }

    /**
     * A neutral info tag over a tile's corner ("97", "4P", "Today", "Newest", "3 versions"): 17/700 on the dark
     * badge with a hairline; green is for things you act on. The caller places it (badgeH high).
     */
    TextView infoTag(String s) {
        TextView t = text(s, badgeText(14), TEXT, 700);
        t.setSingleLine(true);
        t.setGravity(Gravity.CENTER);
        t.setPadding(px(badgePad(9)), 0, px(badgePad(9)), 0);
        GradientDrawable g = round(Look.BADGE_BG, 8);
        g.setStroke(Math.max(1, px(1)), Look.WHITE_14);
        t.setBackground(g);
        return t;
    }

    /**
     * A cover's console badge, top right: RomM's own picture of the console (its platform icon) small on a dark plate,
     * as RomM shows it; its short name ("NES", "G.COM") in words until the picture is there, and when there is none.
     * A screen reader says the console's name. Marked CoverStandIn.CONSOLE_TAG. The caller places it (badgeH high).
     */
    FrameLayout consoleBadge(Library.Game g) {
        final FrameLayout plate = new FrameLayout(a);
        plate.setBackground(round(Look.CONSOLE_TAG, 8));
        plate.setTag(CoverStandIn.CONSOLE_TAG); // the stand-in under it leaves its own console line out
        plate.setContentDescription(TextUtils.isEmpty(g.platformName) ? g.platform : g.platformName);
        plate.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES);
        final TextView words = text(BrowseUi.shortName(g.platform, g.platformName), badgeText(14), TEXT, 700);
        words.setLetterSpacing(.06f);
        words.setSingleLine(true);
        words.setGravity(Gravity.CENTER);
        words.setPadding(px(badgePad(9)), 0, px(badgePad(9)), 0);
        words.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        plate.addView(words, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT));
        final int side = px(badgeH()), icon = side - 2 * px(3);
        ImageView pic = new ImageView(a) {
            @Override public void setImageDrawable(Drawable d) {
                super.setImageDrawable(d);
                boolean shown = d != null; // the picture came: it stands for the words
                setVisibility(shown ? View.VISIBLE : View.GONE);
                words.setVisibility(shown ? View.GONE : View.VISIBLE);
            }
        };
        pic.setScaleType(ImageView.ScaleType.FIT_CENTER);
        pic.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        pic.setVisibility(View.GONE);
        FrameLayout.LayoutParams pl = new FrameLayout.LayoutParams(icon, icon, Gravity.CENTER);
        pl.setMargins(px(3), 0, px(3), 0); // a square plate round it
        plate.addView(pic, pl);
        Library.picture(a, pic, Library.consoleArt(g.platform), icon, icon);
        return plate;
    }

    /** The room "Can't play here yet" takes at a cover's bottom (a mark above it starts this high). */
    float veilRoom() { return 8 + badgeH() + 6; }

    /**
     * Over an unplayable game's cover (the grids', the rows', the game page's): a thin edge round it and
     * "Can't play here yet" with a lock along the bottom. (Home's covers have their own, a size up: LibraryTiles.cover.)
     */
    void veilMarks(FrameLayout over) {
        GradientDrawable edge = new GradientDrawable();
        edge.setColor(0);
        edge.setCornerRadius(px(14));
        edge.setStroke(Math.max(1, px(1)), KEY);
        over.setBackground(edge);
        TextView label = text("Can't play here yet", badgeText(12.5f), Look.AMBER, true);
        label.setSingleLine(true);
        label.setEllipsize(TextUtils.TruncateAt.END);
        label.setGravity(Gravity.CENTER);
        boolean hand = handBadges();
        label.setCompoundDrawables(Icons.draw(Icons.I.LOCK, Look.AMBER, px(hand ? 14 : 16)), null, null, null);
        label.setCompoundDrawablePadding(px(5));
        label.setPadding(px(hand ? 6 : 2), 0, px(hand ? 6 : 2), 0); // at 17 the words need the whole width of a cover
        label.setBackground(round(Look.VEIL_LABEL, 8));
        FrameLayout.LayoutParams ll = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, px(badgeH()), Gravity.BOTTOM);
        ll.setMargins(px(8), px(8), px(8), px(8));
        over.addView(label, ll);
    }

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
        boolean veil = unplayable(g);
        if (art != null) veil(art, veil);
        over.setBackground(null);
        if (g == null) return;
        if (g.versions > 1) over.addView(badge(g.versions + (g.disks ? " disks" : " versions"), true), badgeAt(Gravity.TOP | Gravity.START));
        if (veil) veilMarks(over);
        if (!g.marks.isEmpty()) {
            FrameLayout.LayoutParams ml = badgeAt(Gravity.BOTTOM | Gravity.START);
            if (veil) ml.bottomMargin = px(veilRoom());
            over.addView(badge(g.marks, false), ml);
        }
        if (showConsole && !g.platform.isEmpty()) {
            // the console's badge, the same as the library rows and grids (BrowseUi.Cover)
            FrameLayout.LayoutParams cl = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, px(badgeH()), Gravity.TOP | Gravity.END);
            cl.setMargins(px(10), px(10), px(10), px(10));
            over.addView(consoleBadge(g), cl);
        }
    }

    /** The cover picture under a marks layer (its first ImageView sibling). */
    private static ImageView artOf(FrameLayout over) {
        if (!(over.getParent() instanceof ViewGroup)) return null;
        ViewGroup box = (ViewGroup) over.getParent();
        for (int i = 0; i < box.getChildCount(); i++) if (box.getChildAt(i) instanceof ImageView) return (ImageView) box.getChildAt(i);
        return null;
    }

    /** top: beside the console's badge (the versions); else along the bottom (region and languages). */
    private TextView badge(String s, boolean top) {
        TextView t = text(s, badgeText(15), TEXT, true);
        t.setSingleLine(true);
        if (!handBadges()) t.setEllipsize(TextUtils.TruncateAt.END);
        // never across the console's badge or off the cover; along the bottom on a TV the cover's own width is the limit
        if (top || handBadges()) t.setMaxWidth(px(COVER_W - 70));
        t.setBackground(round(Look.BADGE_BG, 8));
        if (handBadges()) t.setPadding(px(8), px(3), px(8), px(4));
        else {
            t.setGravity(Gravity.CENTER_VERTICAL);
            t.setPadding(px(BADGE_PAD), 0, px(BADGE_PAD), 0);
        }
        return t;
    }

    private FrameLayout.LayoutParams badgeAt(int gravity) {
        FrameLayout.LayoutParams l = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                handBadges() ? ViewGroup.LayoutParams.WRAP_CONTENT : px(BADGE_H), gravity);
        l.setMargins(px(8), px(8), px(8), px(8));
        return l;
    }

    android.view.ViewOutlineProvider outline(final float radius) {
        return new android.view.ViewOutlineProvider() {
            @Override public void getOutline(View v, android.graphics.Outline o) {
                o.setRoundRect(0, 0, v.getWidth(), v.getHeight(), px(radius));
            }
        };
    }

    static String games(int n) {
        return String.format(java.util.Locale.US, "%,d game%s", n, n == 1 ? "" : "s");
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
    static final int S_76 = 0, S_64 = 1, S_60P = 2, S_60S = 3, S_56 = 4, S_50 = 5, S_46 = 6;
    private static final float[][] SIZES = {
            {76, 24, 36, 14, 26}, {64, 21, 36, 14, 24}, {60, 20, 26, 10, 22}, {60, 19, 22, 10, 22},
            {56, 19, 36, 10, 20}, {50, 19, 22, 10, 20}, {46, 18, 20, 8, 18}};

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
        FrameLayout b = iconButton(icon, "", says, click);
        int in = inset(), d = px(floors && Look.narrow(a) ? 96 : 76);
        b.setLayoutParams(new LinearLayout.LayoutParams(d + 2 * in, d + 2 * in));
        return b;
    }

    /** The round "···" button in an action row: 76 high, 72 wide. A screen reader says "More". */
    TextView moreButton(String glyph, Runnable click) {
        TextView t = text(glyph, 30, TEXT, 700);
        t.setContentDescription("More");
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
    static final int C_52 = 0, C_56 = 1, C_46 = 2, C_44 = 3, C_TAB = 4;
    private static final float[][] CHIPS = {
            {52, 20, 22, 22, 10, 22}, {56, 20, 22, 22, 10, 22}, {46, 18, 18, 18, 8, 20}, {44, 18, 18, 18, 8, 20},
            {48, 19, 18, 18, 8, 20}};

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

    /** A button with only an icon; tooltip (shown under it on focus) is also what a screen reader says. */
    FrameLayout iconButton(Icons.Icon icon, String tooltip, Runnable click) { return iconButton(icon, tooltip, tooltip, click); }

    /**
     * A button with only an icon. tooltip: shown under it on focus ("": none); says: what a screen reader says (TalkBack;
     * every icon-only button has words for it, since it shows none).
     */
    FrameLayout iconButton(Icons.Icon icon, String tooltip, String says, Runnable click) {
        final IconButton b = new IconButton(a);
        if (says != null && !says.isEmpty()) b.setContentDescription(says);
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
            LayerDrawable bg = new LayerDrawable(new Drawable[]{round(Look.PAGE, 14), round(Look.ACCENT, 11)});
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
        b.setContentDescription(text);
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

    /**
     * An icon in a rounded tinted square (design px): a row's title (44, icon 24, 14 round, Look.tint of the
     * colour; Home, the library's rows, the game page's sections), mode / genre tiles, browse cards.
     */
    ImageView iconTile(Icons.Icon icon, int color, float size, float iconSize, float radius, int fill) {
        ImageView v = new ImageView(a);
        v.setImageDrawable(Icons.draw(icon, color));
        v.setScaleType(ImageView.ScaleType.FIT_CENTER);
        int pad = px((size - iconSize) / 2f);
        v.setPadding(pad, pad, pad, pad);
        v.setBackground(round(fill, radius));
        v.setLayoutParams(new LinearLayout.LayoutParams(px(size), px(size)));
        return v;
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
        final int[] chosen = {on};
        final TextView[] views = new TextView[options.length];
        final LinearLayout track = new LinearLayout(a) {
            // focus comes in on the chosen option, not on whichever is nearest the row it came from (SegEntry)
            @Override public void addFocusables(java.util.ArrayList<View> out, int direction, int mode) {
                int at = SegEntry.at(direction, findFocus() != null, chosen[0], views.length);
                View c = at < 0 ? null : views[at];
                if (c != null && c.getVisibility() == View.VISIBLE && c.isFocusable()) { c.addFocusables(out, direction, mode); return; }
                super.addFocusables(out, direction, mode);
            }
        };
        track.setGravity(Gravity.CENTER_VERTICAL);
        track.setClipChildren(false);
        track.setClipToPadding(false);
        int fill = variant == SEG_COMPACT ? Look.OROW_SEG : variant == SEG_BOX ? Look.PAGE : CARD;
        track.setBackground(sectionTrack(fill, true));
        float h = hand(variant == SEG_COMPACT ? 46 : 48), size = variant == SEG_COMPACT ? 18 : 19, pad = variant == SEG_COMPACT ? 18 : 22;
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
     * Where focus lands when it moves into a row of choices (a seg) from above or below: on the chosen one. Settings'
     * "Are you still playing?" set to 10 min took Down onto "30 min", the option nearest the row above. Left and Right
     * inside the row, and a row with nothing chosen, go by Android's nearest as before. Plain Java.
     */
    static final class SegEntry {
        private SegEntry() { }

        /** The option to offer alone to a focus search, or -1 for all of them. */
        static int at(int direction, boolean focusInside, int chosen, int count) {
            if (focusInside || chosen < 0 || chosen >= count) return -1;
            return direction == View.FOCUS_UP || direction == View.FOCUS_DOWN ? chosen : -1;
        }
    }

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
    final java.util.Map<View, Integer> sectionEnds = new java.util.WeakHashMap<>();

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

    void sectionLook(TextView t, boolean on, int offColor, int offWeight, int gap) {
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

    // ---- small shared pieces -----------------------------------------------------------------------

    /** 18/700 caps lavender. */
    TextView eyebrow(String s) {
        TextView t = text(s, 18, Look.LAVENDER, 700);
        Look.caps(t, .14f);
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

    // ---- hints bar -------------------------------------------------------------------------------

    /**
     * The bar along the bottom: key glyph + what it does, e.g. hints("OK","Open","Back","Leave"). Not focusable. Look.HINTS_H
     * high, the keys centred in it (inside the TV-safe area), the bar's fill runs to the screen's edge.
     */
    View hints(String... pairs) {
        LinearLayout bar = new LinearLayout(a);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(px(Look.safeX(a, 96)), Math.max(1, px(1)), px(Look.safeX(a, 96)), 0);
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
     * How tall a page's content is: on a TV what is above the hints bar (1080 - Look.HINTS_H); on a phone or tablet all
     * the height there is (no hints bar there, and the screen is not 1080 design px tall).
     */
    int contentHeight() { return Device.tv(a) ? px(1080 - Look.HINTS_H) : ViewGroup.LayoutParams.MATCH_PARENT; }

    /** content above (contentHeight), the hints bar (Look.HINTS_H) at the bottom. */
    void mountHints(FrameLayout root, View content, String... pairs) {
        if (content.getParent() == null) root.addView(content, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, contentHeight(), Gravity.TOP));
        else {
            ViewGroup.LayoutParams p = content.getLayoutParams();
            p.height = contentHeight();
            content.setLayoutParams(p);
        }
        root.addView(hints(pairs), new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, px(Look.HINTS_H), Gravity.BOTTOM));
    }

    // ---- small pieces the top bar shares (the bar itself: LibraryBar) ----------------------------

    /** Heights upright on a phone, in design px: the short top row and the tab bar along the bottom. */
    static final int TOP_N = 112, TABS_N = 128;

    /**
     * The hand's text and button floors on or off; says what they were. A wide piece built while the phone is upright
     * turns them off around its making (as bar() does), so it is the same whichever way the phone was held.
     */
    boolean floors(boolean on) {
        boolean was = floors;
        floors = on;
        return was;
    }

    /** LB / RB at the ends of the tabs: there, but not louder than the tabs. */
    void quietKey(TextView k) {
        GradientDrawable g = round(0x00000000, 12);
        g.setStroke(Math.max(1, px(1.5f)), Look.DEEP);
        k.setBackground(g);
        k.setTextColor(MUTED);
    }
}
