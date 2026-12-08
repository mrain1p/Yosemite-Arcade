package com.yosemite.arcade;

import android.app.Activity;
import android.graphics.ColorMatrix;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.TextUtils;
import android.text.style.ForegroundColorSpan;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.List;
import java.util.Locale;

/**
 * The tiles of the library's redesigned tabs (boards Home, Consoles, Collections): row titles with their icon tile,
 * covers with a tag and a completion bar, console tiles, friend cards, recommendation cards, the random pick,
 * library numbers, collection tiles, franchise banners, mode and genre tiles, browse cards and "All N" end tiles.
 * Sizes are the boards' design px. Pictures and covers draw their focus ring as a foreground (inside the tile).
 */
final class HomeTiles {

    final Activity a;
    final LibraryUi ui;
    final Store store;
    /** Run after a quick-menu change (favorite, collection) on a tile: the library refreshes. */
    Runnable changed;

    HomeTiles(Activity a, LibraryUi ui, Store store) {
        this.a = a;
        this.ui = ui;
        this.store = store;
    }

    int px(float v) { return ui.px(v); }

    /** One line of text at a weight (400 / 500 / 700 / 800), cut with an ellipsis. */
    TextView line(String s, float size, int color, int weight) {
        TextView t = ui.text(s, size, color, weight);
        t.setSingleLine(true);
        t.setEllipsize(TextUtils.TruncateAt.END);
        return t;
    }

    // ---- icons the shared set doesn't have (the boards' own) --------------------------------------------------

    private static Icons.Icon ic(String stroke) { return new Icons.Icon(stroke, null, 2, false, false); }

    static final Icons.Icon COUCH = ic("M4 11V8a2 2 0 0 1 2-2h12a2 2 0 0 1 2 2v3M3 12a2 2 0 0 1 4 0v2h10v-2a2 2 0 0 1 4 0v5H3zM5 17v2M19 17v2");
    static final Icons.Icon SPLIT = ic("M5 5h14a2 2 0 0 1 2 2v10a2 2 0 0 1 -2 2h-14a2 2 0 0 1 -2 -2v-10a2 2 0 0 1 2 -2zM12 5v14");
    static final Icons.Icon PLATFORM = ic("M3 20h6v-5h6v-5h6");
    static final Icons.Icon RACING = ic("M5 21V4h12l-2 4 2 4H5");
    static final Icons.Icon FIGHTING = ic("M13 2L4 14h7l-1 8 9-12h-7z");
    static final Icons.Icon RPG = ic("M14.5 3.5H20.5V9.5L11.5 18.5L8.5 15.5ZM4 20l4-4M6 13l5 5");
    static final Icons.Icon PUZZLE = ic("M10 4a2 2 0 0 1 4 0v2h4v4h-2a2 2 0 0 0 0 4h2v4h-4v-2a2 2 0 0 0-4 0v2H6v-4h2a2 2 0 0 0 0-4H6V6h4z");
    static final Icons.Icon SPORT = ic("M3 12a9 9 0 1 0 18 0a9 9 0 1 0 -18 0zM3 12h18M12 3c3 3 3 15 0 18M12 3c-3 3-3 15 0 18");
    static final Icons.Icon SHOOTER = ic("M4 12a8 8 0 1 0 16 0a8 8 0 1 0 -16 0zM9 12a3 3 0 1 0 6 0a3 3 0 1 0 -6 0zM12 2v4M12 18v4M2 12h4M18 12h4");
    static final Icons.Icon SERIES = ic("M4 6h16M4 12h16M4 18h10");
    static final Icons.Icon DEV = ic("M8 9l-4 3 4 3M16 9l4 3-4 3M13 6l-2 12");
    static final Icons.Icon PUB = ic("M4 20V6l8-3 8 3v14M9 20v-5h6v5");
    static final Icons.Icon COMPANY = ic("M5 3h8a1 1 0 0 1 1 1v16a1 1 0 0 1 -1 1h-8a1 1 0 0 1 -1 -1v-16a1 1 0 0 1 1 -1zM14 9h6v12h-6M7 7h4M7 11h4M7 15h4");
    static final Icons.Icon RAIN = ic("M7 15a4 4 0 0 1 .5-8A5 5 0 0 1 17 8a3.5 3.5 0 0 1 0 7zM8 18l-1 2M12 18l-1 2M16 18l-1 2");

    // ---- colours ----------------------------------------------------------------------------------------------

    /** Quiet hues for tiles without a picture of their own (a console's art backdrop, modes, genres, franchises). */
    static final int[] HUES = {0xFF5B2A86, 0xFF2E6B2A, 0xFF1F5E73, 0xFF233F8C, 0xFF7A2430, 0xFF7A5420, 0xFF6B2A6B};

    static int hue(String key) {
        String k = key == null ? "" : key.toLowerCase(Locale.ROOT);
        switch (k) {
            case "ngc": case "snes": case "gbc": case "pokemon-mini": return HUES[0];
            case "n64": case "gb": case "colecovision": return HUES[1];
            case "nds": case "wii": case "wiiu": case "vectrex": return HUES[2];
            case "psx": case "ps2": case "psp": case "gba": case "saturn": return HUES[3];
            case "3ds": case "nes": case "genesis": case "sms": case "famicom": return HUES[4];
            case "c64": case "dc": case "neogeoaes": case "neo-geo-cd": case "amiga": return HUES[5];
            case "arcade": case "sega-pico": return HUES[6];
            default: return HUES[Math.abs(k.hashCode() % HUES.length)];
        }
    }

    /** A colour mixed toward the page (t = 0: the colour, 1: the page). */
    static int toPage(int c, float t) { return Look.blend(c, Look.PAGE, t); }

    GradientDrawable radial(int hue, float radius, float corner) {
        GradientDrawable g = new GradientDrawable();
        g.setGradientType(GradientDrawable.RADIAL_GRADIENT);
        g.setGradientRadius(px(radius));
        g.setColors(new int[]{toPage(hue, .15f), toPage(hue, .65f)});
        g.setCornerRadius(px(corner));
        return g;
    }

    GradientDrawable diagonal(int hue, float corner) {
        GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.TL_BR, new int[]{toPage(hue, .55f), toPage(hue, .05f)});
        g.setCornerRadius(px(corner));
        return g;
    }

    GradientDrawable quiet(int hue, float corner) {
        GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.TL_BR, new int[]{toPage(hue, .45f), toPage(hue, .75f)});
        g.setCornerRadius(px(corner));
        g.setStroke(Math.max(1, px(1)), (toPage(hue, .2f) & 0x00FFFFFF) | 0x55000000);
        return g;
    }

    // ---- words --------------------------------------------------------------------------------------------------

    /** "Streamed", "On this TV" ("On this phone" on a phone: Device.here) or "Can't play here yet". */
    String how(String slug) {
        if (Library.isStreamed(slug)) return "Streamed";
        if (Library.worksOnThisTv(slug)) return "On " + Device.here(a);
        return Library.streamsKnown() ? "Can't play here yet" : "";
    }

    static int howColor(String slug) {
        if (Library.isStreamed(slug)) return Look.LAVENDER;
        if (Library.worksOnThisTv(slug)) return Look.GREEN;
        return Look.AMBER;
    }

    /** The cover's language line as set in Settings: "🇺🇸 EN", "EN" or "". */
    String lang(HomeFeed.Extra x) {
        if (x == null) return "";
        int how = UiPrefs.coverLanguage(a);
        if (how == UiPrefs.LANG_OFF) return "";
        String l = x.langs.isEmpty() ? x.lang : x.langs;
        if (how == UiPrefs.LANG_ONLY) return l;
        String f = HomeFeed.flag(x.region);
        return (f + (f.isEmpty() || l.isEmpty() ? "" : " ") + l).trim();
    }

    static String year(long released) {
        if (released <= 0) return "";
        java.util.Calendar c = java.util.Calendar.getInstance(java.util.TimeZone.getTimeZone("UTC"));
        c.setTimeInMillis(released);
        return String.valueOf(c.get(java.util.Calendar.YEAR));
    }

    static String join(String sep, String... parts) {
        StringBuilder b = new StringBuilder();
        for (String p : parts) if (p != null && !p.isEmpty()) b.append(b.length() > 0 ? sep : "").append(p);
        return b.toString();
    }

    // ---- basic pieces -------------------------------------------------------------------------------------------

    static LinearLayout.LayoutParams lp(int w, int h) { return new LinearLayout.LayoutParams(w, h); }

    LinearLayout.LayoutParams lpPx(float w, float h) {
        return new LinearLayout.LayoutParams(w < 0 ? (int) w : px(w), h < 0 ? (int) h : px(h));
    }

    static final int WRAP = ViewGroup.LayoutParams.WRAP_CONTENT, MATCH = ViewGroup.LayoutParams.MATCH_PARENT;

    /** An icon in a rounded tinted square (row titles, mode / genre tiles, browse cards). */
    View iconTile(Icons.Icon icon, int color, float size, float iconSize, float radius, int fill) {
        ImageView v = new ImageView(a);
        v.setImageDrawable(Icons.draw(icon, color));
        v.setScaleType(ImageView.ScaleType.FIT_CENTER);
        int pad = px((size - iconSize) / 2f);
        v.setPadding(pad, pad, pad, pad);
        v.setBackground(ui.round(fill, radius));
        v.setLayoutParams(lpPx(size, size));
        return v;
    }

    /** A row's title (30 px): icon tile, title, hint. */
    LinearLayout head(Icons.Icon icon, int color, String title, String hint) { return head(icon, color, title, hint, 30); }

    /** A row's title at a size (Your library: 24). */
    LinearLayout head(Icons.Icon icon, int color, String title, String hint, float size) {
        LinearLayout h = new LinearLayout(a);
        h.setGravity(Gravity.CENTER_VERTICAL);
        h.addView(iconTile(icon, color, 44, 24, 14, Look.tint(color)));
        TextView t = ui.text(title, size, Look.TEXT, 700);
        t.setSingleLine(true);
        LinearLayout.LayoutParams tl = LibraryUi.wrap();
        tl.leftMargin = px(18);
        h.addView(t, tl);
        if (hint != null && !hint.isEmpty()) {
            TextView s = ui.text(hint, 19, Look.DIM, 400);
            s.setSingleLine(true);
            if (Device.touch(a)) s.setEllipsize(TextUtils.TruncateAt.END); // upright the page is narrow: the hint gives way
            LinearLayout.LayoutParams sl = LibraryUi.wrap();
            sl.leftMargin = px(16);
            h.addView(s, sl);
        }
        return h;
    }

    /**
     * Left / Right inside one row only: the next tile of that row, or at its end the focused one (nothing happens).
     * Android's own search went on over the whole page, rows below the screen too, and took whatever lay further
     * that way (a Fire TV went from the end of Home's consoles row to the last tile of a row two further down; from
     * the last console of the Consoles tab's short last line to a console of the line above).
     */
    static View inRow(ViewGroup row, View focused, int direction) {
        View next = android.view.FocusFinder.getInstance().findNextFocus(row, focused, direction);
        return next != null ? next : focused;
    }

    static boolean sideways(int direction) { return direction == View.FOCUS_LEFT || direction == View.FOCUS_RIGHT; }

    /** One line of a grid of tiles (the Consoles tab, More ways to browse): Left / Right stay in it, like a Strip. */
    LinearLayout line() {
        return new LinearLayout(a) {
            @Override public View focusSearch(View focused, int direction) {
                return sideways(direction) ? inRow(this, focused, direction) : super.focusSearch(focused, direction);
            }
        };
    }

    /**
     * A sideways row that leaves scrolling to the screen (Look.scrollIntoView keeps 96 px at each side) and keeps
     * Left / Right inside itself (nothing happens at its ends). Every row of Home and Collections; the Consoles tab's
     * grid and More ways to browse are lines (line()) that keep them the same way.
     */
    static final class Strip {
        HorizontalScrollView scroll;
        LinearLayout items;
        float gap;
    }

    Strip strip(float sidePad, float gap) {
        Strip s = new Strip();
        s.gap = gap;
        s.scroll = new HorizontalScrollView(a) {
            @Override protected int computeScrollDeltaToGetChildRectOnScreen(android.graphics.Rect r) { return 0; }

            // Left / Right stay in the row: at its end they do nothing (inRow)
            @Override public View focusSearch(View focused, int direction) {
                return sideways(direction) ? inRow(this, focused, direction) : super.focusSearch(focused, direction);
            }
        };
        s.scroll.setHorizontalScrollBarEnabled(false);
        s.scroll.setClipChildren(false);
        s.scroll.setClipToPadding(false);
        s.scroll.setFadingEdgeLength(0);
        s.scroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        s.scroll.setPadding(px(sidePad), px(14), px(sidePad), px(14));
        s.items = new LinearLayout(a);
        s.items.setClipChildren(false);
        s.items.setClipToPadding(false);
        s.scroll.addView(s.items);
        return s;
    }

    void add(Strip s, View v) {
        ViewGroup.LayoutParams p = v.getLayoutParams();
        LinearLayout.LayoutParams l = p != null ? new LinearLayout.LayoutParams(p.width, p.height) : LibraryUi.wrap();
        if (s.items.getChildCount() > 0) l.leftMargin = px(s.gap);
        s.items.addView(v, l);
    }

    /** Makes a framed tile focusable: ring foreground, lift, OK / hold OK / Y. */
    void tile(View t, float radius, Runnable open, Runnable hold, Runnable y) {
        t.setForeground(ui.ring(radius));
        ui.clickable(t, open);
        if (hold != null) t.setOnLongClickListener(x -> { hold.run(); return true; });
        t.setTag(y); // Y on a controller (LibraryActivity reads a Runnable tag)
        ui.lift(t);
    }

    /** hearts (may be null): the tile that shows the game's heart. */
    Runnable quickMenu(final Library.Game g, final View hearts) {
        return () -> QuickActions.show(a, store, g, changed, hearts);
    }

    TextView tag(String s, int color) {
        TextView t = ui.text(s, 14, color, 700);
        t.setSingleLine(true);
        t.setGravity(Gravity.CENTER);
        t.setLetterSpacing(.06f);
        t.setPadding(px(9), 0, px(9), 0);
        t.setBackground(ui.round(Look.CONSOLE_TAG, 8));
        return t;
    }

    /** A cover's console tag: the stand-in under it leaves its own console line out. */
    TextView consoleTag(Library.Game g) {
        TextView t = tag(BrowseUi.shortName(g.platform, g.platformName), Look.TEXT);
        t.setTag(CoverStandIn.CONSOLE_TAG);
        return t;
    }

    FrameLayout.LayoutParams at(int gravity, float m) {
        FrameLayout.LayoutParams l = new FrameLayout.LayoutParams(WRAP, px(28), gravity);
        l.setMargins(px(m), px(m), px(m), px(m));
        return l;
    }

    /** A completion bar along a tile's bottom: track + green fill. */
    View bar(int pct, float w, float h) {
        FrameLayout track = new FrameLayout(a);
        track.setBackground(ui.round(Look.TRACK_25, h / 2));
        View fill = new View(a);
        fill.setBackground(ui.round(Look.GREEN, h / 2));
        track.addView(fill, new FrameLayout.LayoutParams(Math.max(px(h), Math.round(px(w) * Math.max(0, Math.min(100, pct)) / 100f)), MATCH));
        return track;
    }

    ImageView art(String path, float w, float h, float radius) {
        ImageView iv = new ImageView(a);
        iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
        iv.setClipToOutline(true);
        iv.setOutlineProvider(ui.outline(radius));
        if (path != null && !path.isEmpty()) Library.cover(a, iv, path, px(w), px(h));
        return iv;
    }

    /** A game's cover (Covers.same): the stand-in when it has none or it can't be loaded. */
    ImageView art(Library.Game g, float w, float h, float radius) {
        ImageView iv = art((String) null, w, h, radius);
        Covers.same(a, iv, g, px(w), px(h));
        return iv;
    }

    private void veil(ImageView art, boolean on) {
        art.setAlpha(on ? .38f : 1f);
        if (on) {
            ColorMatrix m = new ColorMatrix();
            m.setSaturation(.4f);
            art.setColorFilter(new ColorMatrixColorFilter(m));
        }
    }

    // ---- covers -------------------------------------------------------------------------------------------------

    /**
     * A game's cover (194x272): tag top left ("Today", "33 years"), console code top right, completion bar along
     * the bottom, name and language · how below (when names is on). open / y may be null.
     */
    View cover(Library.Game g, HomeFeed.Extra x, String leftTag, boolean names, Runnable open, Runnable y) {
        final float W = 194, H = 272;
        LinearLayout col = new LinearLayout(a);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setClipChildren(false);
        FrameLayout box = new FrameLayout(a);
        box.setBackground(ui.round(Look.RAISED, 14));
        ImageView iv = art((String) null, W, H, 14); // loaded once the tile is whole (Covers.into, below)
        box.addView(iv, new FrameLayout.LayoutParams(px(W), px(H)));
        boolean unplayable = Library.streamsKnown() && !Library.isStreamed(g.platform) && !Library.worksOnThisTv(g.platform);
        veil(iv, unplayable);
        if (leftTag != null && !leftTag.isEmpty()) box.addView(tag(leftTag, Look.TEXT), at(Gravity.TOP | Gravity.START, 10));
        if (UiPrefs.coverConsole(a) && !g.platform.isEmpty()) box.addView(consoleTag(g), at(Gravity.TOP | Gravity.END, 10));
        else if (g.versions > 1 && (leftTag == null || leftTag.isEmpty())) {
            box.addView(tag(g.versions + (g.disks ? " disks" : " versions"), Look.TEXT), at(Gravity.TOP | Gravity.START, 10));
        }
        int pct = x == null ? -1 : x.completion;
        if (unplayable) {
            TextView label = ui.text("Can't play here yet", 13, Look.AMBER, 700);
            label.setSingleLine(true);
            label.setGravity(Gravity.CENTER);
            label.setCompoundDrawables(Icons.draw(Icons.I.LOCK, Look.AMBER, px(14)), null, null, null);
            label.setCompoundDrawablePadding(px(5));
            label.setBackground(ui.round(Look.VEIL_LABEL, 8));
            FrameLayout.LayoutParams ll = new FrameLayout.LayoutParams(MATCH, px(28), Gravity.BOTTOM);
            ll.setMargins(px(10), px(10), px(10), px(10));
            box.addView(label, ll);
        } else if (pct > 0 && UiPrefs.completionBars(a)) {
            FrameLayout.LayoutParams bl = new FrameLayout.LayoutParams(MATCH, px(6), Gravity.BOTTOM);
            bl.setMargins(px(12), 0, px(12), px(12));
            box.addView(bar(pct, W - 24, 6), bl);
        }
        tile(box, 14, open, quickMenu(g, box), () -> Favorites.toggle(a, store, g, box)); // the quick button: favorite (y: unused)
        Favorites.mark(box, Favorites.is(g));
        col.addView(box, lpPx(W, H));
        if (names && UiPrefs.coverTitles(a)) {
            TextView n = line(g.name, 20, Look.TEXT, 500);
            LinearLayout.LayoutParams nl = lpPx(W, WRAP);
            nl.topMargin = px(10);
            col.addView(n, nl);
            String sub = join("  ·  ", lang(x), how(g.platform));
            if (!sub.isEmpty()) {
                TextView s = line(sub, 18, Look.MUTED, 400);
                LinearLayout.LayoutParams sl = lpPx(W, WRAP);
                sl.topMargin = px(4);
                col.addView(s, sl);
            }
        }
        Covers.into(a, iv, g, col, px(W), px(H), 0);
        return col;
    }

    /** The "All N" tile at a row's end. */
    View all(String count, float w, float h, float radius, Runnable open) {
        LinearLayout t = new LinearLayout(a);
        t.setOrientation(LinearLayout.VERTICAL);
        t.setGravity(Gravity.CENTER);
        t.setBackground(ui.round(Look.CARD, radius));
        ImageView arrow = new ImageView(a);
        arrow.setImageDrawable(Icons.draw(Icons.I.CHEV, Look.TEXT));
        t.addView(arrow, lpPx(36, 36));
        TextView l = ui.text("All", 22, Look.TEXT, 700);
        LinearLayout.LayoutParams ll = LibraryUi.wrap();
        ll.topMargin = px(10);
        t.addView(l, ll);
        if (count != null && !count.isEmpty()) {
            TextView s = ui.text(count, 18, Look.MUTED, 400);
            LinearLayout.LayoutParams sl = LibraryUi.wrap();
            sl.topMargin = px(10);
            t.addView(s, sl);
        }
        tile(t, radius, open, null, null);
        t.setLayoutParams(lpPx(w, h));
        return t;
    }

    /** The Collections tab's end tile (board .c5end): card with a thin edge, chevron, All, how many. */
    View allEnd(String count, float w, float h, Runnable open) {
        LinearLayout t = new LinearLayout(a);
        t.setOrientation(LinearLayout.VERTICAL);
        t.setGravity(Gravity.CENTER);
        GradientDrawable bg = ui.round(Look.CARD, 18);
        bg.setStroke(Math.max(1, px(1)), Look.KEY);
        t.setBackground(bg);
        ImageView arrow = new ImageView(a);
        arrow.setImageDrawable(Icons.draw(Icons.I.CHEV, Look.SOFT));
        t.addView(arrow, lpPx(30, 30));
        TextView l = ui.text("All", 20, Look.SOFT, 700);
        LinearLayout.LayoutParams ll = LibraryUi.wrap();
        ll.topMargin = px(8);
        t.addView(l, ll);
        if (count != null && !count.isEmpty()) {
            TextView s = ui.text(count, 16, Look.MUTED, 400);
            LinearLayout.LayoutParams sl = LibraryUi.wrap();
            sl.topMargin = px(8);
            t.addView(s, sl);
        }
        tile(t, 18, open, null, null);
        t.setLayoutParams(lpPx(w, h));
        return t;
    }

    /** The short "› All 25" tile (console rows). */
    View allWide(String count, float w, float h, Runnable open) {
        LinearLayout t = new LinearLayout(a);
        t.setGravity(Gravity.CENTER);
        t.setBackground(ui.round(Look.CARD, 20));
        ImageView arrow = new ImageView(a);
        arrow.setImageDrawable(Icons.draw(Icons.I.CHEV, Look.TEXT));
        t.addView(arrow, lpPx(26, 26));
        TextView l = ui.text("All", 21, Look.TEXT, 700);
        LinearLayout.LayoutParams ll = LibraryUi.wrap();
        ll.leftMargin = px(10);
        t.addView(l, ll);
        TextView s = ui.text(count, 21, Look.MUTED, 400);
        LinearLayout.LayoutParams sl = LibraryUi.wrap();
        sl.leftMargin = px(8);
        t.addView(s, sl);
        tile(t, 20, open, null, null);
        t.setLayoutParams(lpPx(w, h));
        return t;
    }

    // ---- consoles -----------------------------------------------------------------------------------------------

    /** Home's console shortcut (230x104): art on its hue, name, games, how it plays. */
    View consoleShort(LibraryActivity.Console c, Runnable open) {
        LinearLayout t = new LinearLayout(a);
        t.setGravity(Gravity.CENTER_VERTICAL);
        t.setBackground(ui.round(Look.CARD, 18));
        t.setPadding(px(16), 0, px(16), 0);
        FrameLayout artBox = new FrameLayout(a);
        artBox.setBackground(radial(hue(c.slug), 56, 12));
        ImageView art = new ImageView(a);
        art.setScaleType(ImageView.ScaleType.FIT_CENTER);
        Library.picture(a, art, Library.consoleArt(c.slug), px(72), px(64));
        FrameLayout.LayoutParams al = new FrameLayout.LayoutParams(px(62), px(54), Gravity.CENTER);
        artBox.addView(art, al);
        t.addView(artBox, lpPx(72, 72));
        // the board's two lines: name, then "N games · how it plays" in one quiet colour
        LinearLayout lines = new LinearLayout(a);
        lines.setOrientation(LinearLayout.VERTICAL);
        boolean narrow = Look.narrow(a);
        if (narrow) {
            // upright the text is bigger (Look.text): the name on up to two lines, the count whole on its own, then how
            // it plays, on a wider card (CONSOLE_N)
            TextView name = ui.text(c.name, 20, Look.TEXT, 700);
            name.setMaxLines(2);
            name.setEllipsize(TextUtils.TruncateAt.END);
            name.setLineSpacing(0, 0.95f);
            lines.addView(name, lp(MATCH, WRAP));
            LinearLayout.LayoutParams cl = lp(MATCH, WRAP);
            cl.topMargin = px(2);
            lines.addView(line(LibraryUi.games(c.count), 17, Look.MUTED, 400), cl);
            String how = how(c.slug);
            if (!how.isEmpty()) lines.addView(line(how, 17, Look.MUTED, 400), lp(MATCH, WRAP));
        } else {
            lines.addView(line(c.name, 20, Look.TEXT, 700), lp(MATCH, WRAP));
            // wraps onto a second line as on the board ("2,266 games ·" / "Streamed") instead of being cut
            TextView n = ui.text(join(" · ", LibraryUi.games(c.count), how(c.slug)), 17, Look.MUTED, 400);
            n.setMaxLines(2);
            n.setEllipsize(TextUtils.TruncateAt.END);
            n.setLineSpacing(0, 0.95f);
            LinearLayout.LayoutParams nl = lp(MATCH, WRAP);
            nl.topMargin = px(2);
            lines.addView(n, nl);
        }
        LinearLayout.LayoutParams ll = new LinearLayout.LayoutParams(0, WRAP, 1);
        ll.leftMargin = px(16);
        t.addView(lines, ll);
        if (!c.streamed && !Library.worksOnThisTv(c.slug) && Library.streamsKnown()) t.setAlpha(Look.DIM_TILE);
        tile(t, 18, open, null, null);
        t.setLayoutParams(narrow ? lpPx(CONSOLE_N[0], CONSOLE_N[1]) : lpPx(230, 104));
        return t;
    }

    /**
     * Home's console card upright on a phone, {width, height} in design px: room beside the art for a name on two
     * lines and "1,964 games" whole at the upright text sizes; two cards and the edge of a third show, so the row
     * reads as one that scrolls. (A TV's is 230 x 104.)
     */
    static final int[] CONSOLE_N = {330, 140};

    /** The Consoles tab's tile (320 wide): art on its hue, name, games + how pill, what you played there. */
    View consoleTile(LibraryActivity.Console c, int played, Library.Game last, Runnable open, Runnable y) {
        LinearLayout t = new LinearLayout(a);
        t.setOrientation(LinearLayout.VERTICAL);
        t.setBackground(ui.round(Look.CARD, 20));
        t.setPadding(px(14), px(14), px(14), px(16));
        FrameLayout artBox = new FrameLayout(a);
        artBox.setBackground(radial(hue(c.slug), 190, 14));
        ImageView art = new ImageView(a);
        art.setScaleType(ImageView.ScaleType.FIT_CENTER);
        Library.picture(a, art, Library.consoleArt(c.slug), px(230), px(138));
        artBox.addView(art, new FrameLayout.LayoutParams(px(230), px(138), Gravity.CENTER));
        t.addView(artBox, lp(MATCH, px(160)));
        TextView n = line(c.name, 21, Look.TEXT, 700);
        LinearLayout.LayoutParams nl = lp(MATCH, WRAP);
        nl.topMargin = px(10); // the board's 8 gap + 2 above the name
        nl.leftMargin = px(4);
        t.addView(n, nl);
        LinearLayout mid = new LinearLayout(a);
        mid.setGravity(Gravity.CENTER_VERTICAL);
        mid.addView(ui.text(LibraryUi.games(c.count), 17, Look.MUTED, 400));
        // upright two cards share a line: the pill gets the room the count leaves and is cut short, the count stays whole
        boolean narrow = Look.narrow(a);
        FrameLayout rest = narrow ? new FrameLayout(a) : null;
        if (narrow) {
            LinearLayout.LayoutParams rl = new LinearLayout.LayoutParams(0, WRAP, 1);
            rl.leftMargin = px(8);
            mid.addView(rest, rl);
        } else {
            mid.addView(new View(a), new LinearLayout.LayoutParams(0, 1, 1));
        }
        String how = how(c.slug);
        if (!how.isEmpty()) {
            TextView pill = ui.text(how, 15, Look.SOFT, 500);
            pill.setSingleLine(true);
            if (narrow) pill.setEllipsize(android.text.TextUtils.TruncateAt.END);
            pill.setGravity(Gravity.CENTER_VERTICAL);
            Icons.Icon icon = Library.isStreamed(c.slug) ? Icons.I.STREAM : Library.worksOnThisTv(c.slug) ? Icons.I.TV : Icons.I.LOCK;
            pill.setCompoundDrawables(Icons.draw(icon, howColor(c.slug), px(16)), null, null, null);
            pill.setCompoundDrawablePadding(px(6));
            pill.setPadding(px(10), 0, px(12), 0);
            pill.setBackground(ui.round(Look.RAISED, LibraryUi.PILL));
            if (narrow) rest.addView(pill, new FrameLayout.LayoutParams(WRAP, px(28), Gravity.END | Gravity.CENTER_VERTICAL));
            else mid.addView(pill, lp(WRAP, px(28)));
        }
        LinearLayout.LayoutParams ml = lp(MATCH, WRAP);
        ml.topMargin = px(8);
        ml.leftMargin = px(4);
        t.addView(mid, ml);
        TextView p = line("", 17, Look.SOFT, 400);
        if (played > 0 && last != null) {
            SpannableStringBuilder sb = new SpannableStringBuilder(played + " played");
            int st = sb.length();
            sb.append("  ·  last: ");
            sb.setSpan(new ForegroundColorSpan(Look.DIM), st, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            sb.append(last.name);
            p.setText(sb);
        } else if (played < 0) {
            p.setText(" "); // not known yet: the line keeps its place
        } else {
            p.setText("Not played yet");
            p.setTextColor(Look.DIM);
        }
        LinearLayout.LayoutParams pl = lp(MATCH, WRAP);
        pl.topMargin = px(8);
        pl.leftMargin = px(4);
        t.addView(p, pl);
        if (!c.streamed && !Library.worksOnThisTv(c.slug) && Library.streamsKnown()) t.setAlpha(Look.DIM_TILE);
        tile(t, 20, open, null, y);
        return t;
    }

    // ---- people -------------------------------------------------------------------------------------------------

    /**
     * A friend's card (560x250): their game's box art, who, what, open or private and for how long, Join / Ask.
     * coverPath: the game's cover ("" none: its stand-in), or null while the game is still being read (a plain box).
     */
    View friend(LibraryActivity.Playing p, String coverPath, View button) {
        LinearLayout t = new LinearLayout(a);
        t.setClipChildren(false);
        t.setClipToPadding(false);
        int face = Look.face(p.host);
        GradientDrawable bg = new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
                new int[]{toPage(face, .80f), toPage(face, .92f)});
        bg.setCornerRadius(px(20));
        bg.setStroke(Math.max(1, px(1)), Look.WHITE_12);
        t.setBackground(bg);
        t.setPadding(px(16), px(16), px(22), px(16));
        FrameLayout artBox = new FrameLayout(a);
        artBox.setBackground(diagonal(hue(p.platform), 12));
        if (coverPath == null) artBox.addView(art((String) null, 154, 218, 12), new FrameLayout.LayoutParams(MATCH, MATCH));
        else {
            Library.Game g = new Library.Game();
            g.name = p.game;
            g.platform = p.platform;
            g.cover = coverPath;
            artBox.addView(art(g, 154, 218, 12), new FrameLayout.LayoutParams(MATCH, MATCH));
        }
        t.addView(artBox, lpPx(154, 218));
        LinearLayout right = new LinearLayout(a);
        right.setOrientation(LinearLayout.VERTICAL);
        right.setClipChildren(false);
        right.setClipToPadding(false);
        LinearLayout who = new LinearLayout(a);
        who.setGravity(Gravity.CENTER_VERTICAL);
        who.addView(ui.avatar(p.host, face, 34, 17, 0));
        TextView name = line(p.host.isEmpty() ? "Someone" : p.host, 21, Look.TEXT, 700);
        LinearLayout.LayoutParams wl = LibraryUi.wrap();
        wl.leftMargin = px(10);
        who.addView(name, wl);
        right.addView(who);
        TextView game = line(p.game.isEmpty() ? "a game" : p.game, 26, Look.TEXT, 700);
        LinearLayout.LayoutParams gl = lp(MATCH, WRAP);
        gl.topMargin = px(12);
        right.addView(game, gl);
        String state = p.joinable ? "Open" : p.streamed ? "Closed" : Device.tv(a) ? "On their TV" : "Not streamed";
        String mins = p.since > 0 ? HomeFeed.duration(Math.max(60_000, System.currentTimeMillis() - p.since)) : "";
        TextView st = line(join("  ·  ", state, mins), 17, p.joinable ? Look.GREEN : Look.MUTED, 700);
        GradientDrawable dot = Look.oval(p.joinable ? Look.GREEN : Look.DIM);
        dot.setBounds(0, 0, px(8), px(8));
        st.setCompoundDrawables(dot, null, null, null);
        st.setCompoundDrawablePadding(px(8));
        LinearLayout.LayoutParams sl = lp(MATCH, WRAP);
        sl.topMargin = px(8);
        right.addView(st, sl);
        right.addView(new View(a), new LinearLayout.LayoutParams(1, 0, 1));
        LinearLayout.LayoutParams bl = LibraryUi.wrap();
        // keep the button's own height (50 + ring room): with wrap it shrank to its text, a thin pill
        ViewGroup.LayoutParams had = button.getLayoutParams();
        if (had != null && had.height > 0) bl.height = had.height;
        bl.leftMargin = -ui.inset();
        bl.bottomMargin = -ui.inset();
        right.addView(button, bl);
        LinearLayout.LayoutParams rl = new LinearLayout.LayoutParams(0, MATCH, 1);
        rl.leftMargin = px(20);
        t.addView(right, rl);
        t.setLayoutParams(lpPx(560, 250));
        return t;
    }

    // ---- recommendations, random pick, numbers ------------------------------------------------------------------

    /** A recommendation (357x200 card + its reason below). */
    View rec(HomeFeed.Rec r, Runnable open, Runnable y) {
        LinearLayout col = new LinearLayout(a);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setClipChildren(false);
        FrameLayout card = new FrameLayout(a);
        int hu = hue(r.game.platform);
        card.setBackground(diagonal(hu, 16));
        card.setClipToOutline(true);
        card.setOutlineProvider(ui.outline(16));
        // the board's soft light on the card's hue, top right
        int lit = Look.blend(hu, Look.WHITE, .45f) & 0x00FFFFFF;
        GradientDrawable glow = new GradientDrawable();
        glow.setShape(GradientDrawable.OVAL);
        glow.setGradientType(GradientDrawable.RADIAL_GRADIENT);
        glow.setGradientRadius(px(130));
        glow.setColors(new int[]{lit | 0x99000000, lit | 0x40000000, lit});
        View light = new View(a);
        light.setBackground(glow);
        FrameLayout.LayoutParams gl = new FrameLayout.LayoutParams(px(260), px(260), Gravity.TOP | Gravity.END);
        gl.rightMargin = -px(40);
        gl.topMargin = -px(60);
        card.addView(light, gl);
        FrameLayout.LayoutParams cl = new FrameLayout.LayoutParams(px(112), px(158), Gravity.START | Gravity.BOTTOM);
        cl.leftMargin = px(18);
        cl.bottomMargin = px(18);
        ImageView cov = art(r.game, 112, 158, 10);
        cov.setElevation(px(6));
        card.addView(cov, cl);
        if (UiPrefs.coverConsole(a) && !r.game.platform.isEmpty()) card.addView(consoleTag(r.game), at(Gravity.TOP | Gravity.END, 12));
        LinearLayout text = new LinearLayout(a);
        text.setOrientation(LinearLayout.VERTICAL);
        TextView n = ui.text(r.game.name, 24, Look.TEXT, 700);
        n.setMaxLines(2);
        n.setEllipsize(TextUtils.TruncateAt.END);
        text.addView(n, lp(MATCH, WRAP));
        String sub = join("  ·  ", lang(r.extra), year(r.extra == null ? 0 : r.extra.released));
        if (!sub.isEmpty()) {
            TextView s = line(sub, 17, Look.SOFT, 400);
            LinearLayout.LayoutParams sl = lp(MATCH, WRAP);
            sl.topMargin = px(6);
            text.addView(s, sl);
        }
        FrameLayout.LayoutParams tl = new FrameLayout.LayoutParams(MATCH, WRAP, Gravity.BOTTOM);
        tl.leftMargin = px(18 + 112 + 18);
        tl.rightMargin = px(16);
        tl.bottomMargin = px(22);
        card.addView(text, tl);
        tile(card, 16, open, quickMenu(r.game, card), () -> Favorites.toggle(a, store, r.game, card));
        Favorites.mark(card, Favorites.is(r.game));
        col.addView(card, lpPx(357, 200));
        TextView why = line(r.reason, 18, Look.MUTED, 400);
        LinearLayout.LayoutParams wl = lpPx(357, WRAP);
        wl.topMargin = px(12);
        col.addView(why, wl);
        return col;
    }

    /** The random pick that leads the anniversaries (420x272): Y rolls another one. */
    View randomPick(Library.Game g, Runnable open, Runnable another) {
        LinearLayout t = new LinearLayout(a);
        t.setGravity(Gravity.CENTER_VERTICAL);
        // the board: the page's own colour inside a thin edge; pink (red is kept for things that lose something)
        GradientDrawable bg = ui.round(Look.PAGE, 14);
        bg.setStroke(Math.max(1, px(1)), Look.KEY);
        t.setBackground(bg);
        t.setPadding(px(18), px(18), px(18), px(18));
        FrameLayout artBox = new FrameLayout(a);
        artBox.setBackground(diagonal(hue(g.platform), 12));
        artBox.addView(art(g, 160, 228, 12), new FrameLayout.LayoutParams(MATCH, MATCH));
        t.addView(artBox, lpPx(160, 228));
        LinearLayout right = new LinearLayout(a);
        right.setOrientation(LinearLayout.VERTICAL);
        TextView eye = ui.text("Random pick", 18, Look.PINK, 700);
        Look.caps(eye, .14f);
        eye.setCompoundDrawables(Icons.draw(Icons.I.DICE, Look.PINK, px(20)), null, null, null);
        eye.setCompoundDrawablePadding(px(8));
        right.addView(eye);
        TextView n = ui.text(g.name, 24, Look.TEXT, 700);
        n.setMaxLines(2);
        n.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams nl = lp(MATCH, WRAP);
        nl.topMargin = px(8);
        right.addView(n, nl);
        // two lines like the board's wrapping text, so long console names ("Nintendo Entertainment System") aren't cut
        TextView s = ui.text(join("  ·  ", g.platformName, how(g.platform)), 17, Look.MUTED, 400);
        boolean hand = Device.touch(a);
        s.setMaxLines(hand ? 1 : 2);
        s.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams sl = lp(MATCH, WRAP);
        sl.topMargin = px(6);
        right.addView(s, sl);
        if (hand) { // by finger there is no Y: a chip to tap rolls another one
            TextView again = ui.chipI(Icons.I.DICE, "Another one", LibraryUi.C_46, another);
            LinearLayout.LayoutParams al = (LinearLayout.LayoutParams) again.getLayoutParams();
            al.topMargin = px(8) - ui.inset();
            al.leftMargin = -ui.inset();
            right.addView(again, al);
        } else {
            LinearLayout hint = new LinearLayout(a);
            hint.setGravity(Gravity.CENTER_VERTICAL);
            hint.addView(ui.key("Y", 32, 16));
            hint.addView(ui.text("another one", 16, Look.MUTED, 400));
            LinearLayout.LayoutParams hl = LibraryUi.wrap();
            hl.topMargin = px(14);
            right.addView(hint, hl);
        }
        LinearLayout.LayoutParams rl = new LinearLayout.LayoutParams(0, WRAP, 1);
        rl.leftMargin = px(20);
        t.addView(right, rl);
        tile(t, 14, open, quickMenu(g, null), another);
        t.setLayoutParams(lpPx(420, 272));
        return t;
    }

    /** One of the library's numbers (not focusable). */
    View stat(Icons.Icon icon, String number, String label) {
        LinearLayout t = new LinearLayout(a);
        t.setGravity(Gravity.CENTER_VERTICAL);
        t.setBackground(ui.round(Look.CARD, 20));
        t.setPadding(px(28), 0, px(28), 0);
        ImageView i = new ImageView(a);
        i.setImageDrawable(Icons.draw(icon, Look.LAVENDER));
        t.addView(i, lpPx(30, 30));
        LinearLayout lines = new LinearLayout(a);
        lines.setOrientation(LinearLayout.VERTICAL);
        lines.addView(ui.text(number, 32, Look.TEXT, 700));
        TextView l = line(label, 18, Look.MUTED, 400);
        LinearLayout.LayoutParams ll = LibraryUi.wrap();
        lines.addView(l, ll);
        LinearLayout.LayoutParams lsl = new LinearLayout.LayoutParams(0, WRAP, 1);
        lsl.leftMargin = px(20);
        t.addView(lines, lsl);
        t.setFocusable(false);
        return t;
    }

    // ---- collections --------------------------------------------------------------------------------------------

    /** Your collection (230 wide, art 322): its own picture, else a mosaic of its games, else an icon. */
    View collectionHero(LibraryActivity.Coll c, Runnable open, Runnable hold) {
        LinearLayout col = new LinearLayout(a);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setClipChildren(false);
        FrameLayout box = new FrameLayout(a);
        int h = hue(c.name);
        if (c.cover != null && !c.cover.isEmpty()) {
            box.setBackground(diagonal(h, 18));
            box.addView(art(c.cover, 230, 322, 18), new FrameLayout.LayoutParams(MATCH, MATCH));
        } else if (c.covers.size() >= 2) {
            // its games, each once, with 3 px of the page between them: four as 2x2, three as one tall beside
            // two stacked, two as halves (the covers are already distinct, so nothing is drawn twice)
            box.setBackground(ui.round(Look.PAGE, 18));
            box.setClipToOutline(true);
            box.setOutlineProvider(ui.outline(18));
            int[][] cols = CollectionsActivity.mosaic(c.covers.size());
            LinearLayout grid = new LinearLayout(a);
            for (int k = 0; k < cols.length; k++) {
                LinearLayout column = new LinearLayout(a);
                column.setOrientation(LinearLayout.VERTICAL);
                for (int r = 0; r < cols[k].length; r++) {
                    ImageView iv = new ImageView(a);
                    iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
                    iv.setBackgroundColor(Look.RAISED);
                    Library.cover(a, iv, c.covers.get(cols[k][r]), px(114), px(cols[k].length > 1 ? 160 : 322));
                    LinearLayout.LayoutParams il = new LinearLayout.LayoutParams(MATCH, 0, 1);
                    if (r > 0) il.topMargin = px(3);
                    column.addView(iv, il);
                }
                LinearLayout.LayoutParams gl = new LinearLayout.LayoutParams(0, MATCH, 1);
                if (k > 0) gl.leftMargin = px(3);
                grid.addView(column, gl);
            }
            box.addView(grid, new FrameLayout.LayoutParams(MATCH, MATCH));
        } else {
            box.setBackground(diagonal(h, 18));
            if (c.covers.size() == 1) box.addView(art(c.covers.get(0), 230, 322, 18), new FrameLayout.LayoutParams(MATCH, MATCH));
            else {
                ImageView icon = new ImageView(a);
                icon.setImageDrawable(Icons.draw(c.favorite ? Icons.I.HEART : iconFor(c.name), Look.WHITE));
                box.addView(icon, new FrameLayout.LayoutParams(px(84), px(84), Gravity.CENTER));
            }
        }
        tile(box, 18, open, hold, null);
        col.addView(box, lpPx(230, 322));
        LinearLayout name = new LinearLayout(a);
        name.setGravity(Gravity.CENTER_VERTICAL);
        TextView n = line(c.name, 21, Look.TEXT, 700);
        name.addView(n, new LinearLayout.LayoutParams(0, WRAP, 1));
        if (c.smart) {
            TextView s = ui.text("Smart", 14, Look.LAVENDER, 700);
            s.setGravity(Gravity.CENTER);
            s.setPadding(px(9), 0, px(9), 0);
            s.setBackground(ui.round(Look.RAISED, 12));
            LinearLayout.LayoutParams sl = new LinearLayout.LayoutParams(WRAP, px(24));
            sl.leftMargin = px(10);
            name.addView(s, sl);
        }
        LinearLayout.LayoutParams nl = lpPx(230, WRAP);
        nl.topMargin = px(12);
        col.addView(name, nl);
        TextView cnt = line(LibraryUi.games(c.count), 17, Look.MUTED, 400);
        LinearLayout.LayoutParams cl = lpPx(230, WRAP);
        cl.topMargin = px(3);
        col.addView(cnt, cl);
        return col;
    }

    /** A picture for a collection without one, from its name. */
    static Icons.Icon iconFor(String name) {
        String n = name == null ? "" : name.toLowerCase(Locale.US);
        if (n.contains("couch") || n.contains("party") || n.contains("friends")) return COUCH;
        if (n.contains("rain") || n.contains("sunday") || n.contains("cozy")) return RAIN;
        if (n.contains("kid") || n.contains("favorite") || n.contains("favourite")) return Icons.I.HEART;
        if (n.contains("speed") || n.contains("race")) return Icons.I.CLOCK;
        return Icons.I.BOOKMARKS;
    }

    /** The end of Your collections: make a new one. */
    View newCollection(Runnable open) {
        LinearLayout t = new LinearLayout(a);
        t.setOrientation(LinearLayout.VERTICAL);
        t.setGravity(Gravity.CENTER);
        t.setBackground(Look.outline(a, Look.KEY, 18, 2));
        ImageView plus = new ImageView(a);
        plus.setImageDrawable(Icons.draw(Icons.I.PLUS, Look.LAVENDER));
        t.addView(plus, lpPx(30, 30));
        TextView l = ui.text("New collection", 20, Look.LAVENDER, 700);
        LinearLayout.LayoutParams ll = LibraryUi.wrap();
        ll.topMargin = px(8);
        t.addView(l, ll);
        TextView s = ui.text("from games you pick", 16, Look.MUTED, 400);
        LinearLayout.LayoutParams sl = LibraryUi.wrap();
        sl.topMargin = px(8);
        t.addView(s, sl);
        tile(t, 18, open, null, null);
        t.setLayoutParams(lpPx(204, 322));
        return t;
    }

    /** A franchise (357x200): three tilted covers on its hue, the name big at the bottom left. */
    View franchise(LibraryActivity.Coll c, Runnable open, Runnable hold) {
        FrameLayout t = new FrameLayout(a);
        int h = hue(c.name);
        t.setBackground(new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, new int[]{toPage(h, .85f), toPage(h, .35f)}));
        ((GradientDrawable) t.getBackground()).setCornerRadius(px(18));
        t.setClipToOutline(true);
        t.setOutlineProvider(ui.outline(18));
        // the board's three covers (88x122 at 85%), placed from the right edge: right -14 / 58 / 128, tilted 10 / 3 / -6
        float[][] pos = {{-14, 22, 10}, {58, 10, 3}, {128, 30, -6}};
        int n = Math.min(3, c.covers.size());
        for (int i = 0; i < 3; i++) {
            ImageView iv = new ImageView(a);
            iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
            iv.setClipToOutline(true);
            iv.setOutlineProvider(ui.outline(10));
            if (i < n) Library.cover(a, iv, c.covers.get(i), px(88), px(122));
            iv.setBackground(ui.round(toPage(h, .3f + .1f * i), 10));
            iv.setElevation(px(2 + i * 2));
            iv.setAlpha(.85f);
            FrameLayout.LayoutParams l = new FrameLayout.LayoutParams(px(88), px(122));
            l.leftMargin = px(357 - pos[i][0] - 88);
            l.topMargin = px(pos[i][1]);
            iv.setRotation(pos[i][2]);
            t.addView(iv, l);
        }
        View shade = new View(a);
        int pg = Look.PAGE & 0x00FFFFFF;
        shade.setBackground(new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, new int[]{pg | 0xEB000000, pg | 0x8C000000, pg | 0x0D000000}));
        shade.setElevation(px(9));
        t.addView(shade, new FrameLayout.LayoutParams(MATCH, MATCH));
        LinearLayout lines = new LinearLayout(a);
        lines.setOrientation(LinearLayout.VERTICAL);
        lines.setElevation(px(10));
        lines.addView(line(c.name, 30, Look.TEXT, 800));
        TextView cnt = ui.text(LibraryUi.games(c.count), 17, Look.SOFT, 400);
        LinearLayout.LayoutParams cl = LibraryUi.wrap();
        cl.topMargin = px(6);
        lines.addView(cnt, cl);
        FrameLayout.LayoutParams ll = new FrameLayout.LayoutParams(MATCH, WRAP, Gravity.BOTTOM);
        ll.setMargins(px(24), 0, px(20), px(20));
        t.addView(lines, ll);
        tile(t, 18, open, hold, null);
        t.setLayoutParams(lpPx(357, 200));
        return t;
    }

    /** A game mode (357x128) or a genre (230x128): icon on a quiet hue, name, games and a short note. */
    View kindTile(LibraryActivity.Coll c, boolean wide, Runnable open, Runnable hold) {
        int h = hue(c.name + (wide ? "m" : "g"));
        int accent = toPage(h, -0.0f);
        LinearLayout t = new LinearLayout(a);
        t.setBackground(quiet(h, 18));
        String note = wide ? modeNote(a, c.name) : "";
        Icons.Icon icon = wide ? modeIcon(c.name) : genreIcon(c.name);
        int iconColor = Look.blend(accent, Look.WHITE, .55f);
        if (wide) { // game mode: icon box 56 (radius 16, icon 30), 18 px gap, text beside it
            t.setGravity(Gravity.CENTER_VERTICAL);
            t.setPadding(px(22), 0, px(22), 0);
            t.addView(iconTile(icon, iconColor, 56, 30, 16, (Look.blend(accent, Look.WHITE, .3f) & 0x00FFFFFF) | 0x33000000));
        } else { // genre: icon box 44 (radius 13) over the text, both centred in the tile's height
            t.setOrientation(LinearLayout.VERTICAL);
            t.setGravity(Gravity.CENTER_VERTICAL);
            t.setPadding(px(20), 0, px(20), 0);
            t.addView(iconTile(icon, iconColor, 44, 24, 13, (Look.blend(accent, Look.WHITE, .3f) & 0x00FFFFFF) | 0x33000000));
        }
        LinearLayout lines = new LinearLayout(a);
        lines.setOrientation(LinearLayout.VERTICAL);
        lines.addView(line(c.name, wide ? 22 : 20, Look.TEXT, 700), lp(MATCH, WRAP));
        TextView s = line(join("  ·  ", LibraryUi.games(c.count), note), 16, Look.MUTED, 400);
        LinearLayout.LayoutParams sl = lp(MATCH, WRAP);
        sl.topMargin = px(3);
        lines.addView(s, sl);
        LinearLayout.LayoutParams ll = wide ? new LinearLayout.LayoutParams(0, WRAP, 1) : lp(MATCH, WRAP);
        if (wide) ll.leftMargin = px(18);
        else ll.topMargin = px(12);
        t.addView(lines, ll);
        tile(t, 18, open, hold, null);
        t.setLayoutParams(lpPx(wide ? 357 : 230, 128));
        return t;
    }

    static String modeNote(android.content.Context ctx, String name) {
        String n = name == null ? "" : name.toLowerCase(Locale.US);
        if (n.contains("split")) return Device.tv(ctx) ? "one TV" : "one screen";
        if (n.contains("co-op") || n.contains("coop") || n.contains("cooperative")) return "same team";
        if (n.contains("massively")) return "many players";
        if (n.contains("battle royale")) return "last one standing";
        if (n.contains("online")) return "back then";
        if (n.contains("multi")) return "2 or more";
        return "";
    }

    static Icons.Icon modeIcon(String name) {
        String n = name == null ? "" : name.toLowerCase(Locale.US);
        if (n.contains("split")) return SPLIT;
        if (n.contains("co-op") || n.contains("coop") || n.contains("cooperative")) return COUCH;
        if (n.contains("online") || n.contains("massively")) return Icons.I.WEB;
        return Icons.I.PEOPLE;
    }

    static Icons.Icon genreIcon(String name) {
        String n = name == null ? "" : name.toLowerCase(Locale.US);
        if (n.contains("platform")) return PLATFORM;
        if (n.contains("role") || n.contains("rpg")) return RPG;
        if (n.contains("sport")) return SPORT;
        if (n.contains("racing") || n.contains("driving")) return RACING;
        if (n.contains("puzzle")) return PUZZLE;
        if (n.contains("shoot")) return SHOOTER;
        if (n.contains("fight")) return FIGHTING;
        if (n.contains("strategy") || n.contains("tactic")) return Icons.I.GRID;
        if (n.contains("adventure")) return Icons.I.STAR;
        if (n.contains("music") || n.contains("rhythm")) return Icons.I.PLAYCIRCLE;
        return Icons.I.SPARKLE;
    }

    /** "More ways to browse" (414x128): Series · 410, the biggest few, chevron. */
    View browse(Icons.Icon icon, String title, int count, List<String> examples, Runnable open) {
        LinearLayout t = new LinearLayout(a);
        t.setGravity(Gravity.CENTER_VERTICAL);
        GradientDrawable bg = ui.round(Look.CARD, 18);
        bg.setStroke(Math.max(1, px(1)), Look.KEY);
        t.setBackground(bg);
        t.setPadding(px(22), 0, px(22), 0);
        t.addView(iconTile(icon, Look.LAVENDER, 56, 28, 16, Look.RAISED));
        LinearLayout lines = new LinearLayout(a);
        lines.setOrientation(LinearLayout.VERTICAL);
        TextView n = line("", 22, Look.TEXT, 700);
        SpannableStringBuilder sb = new SpannableStringBuilder(title);
        if (count >= 0) {
            int st = sb.length();
            sb.append(" · ").append(HomeFeed.num(count));
            sb.setSpan(new ForegroundColorSpan(Look.MUTED), st, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            sb.setSpan(new Look.FontSpan(Look.font(400), px(22)), st, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        n.setText(sb);
        lines.addView(n, lp(MATCH, WRAP));
        StringBuilder ex = new StringBuilder();
        if (examples != null) for (String e : examples) ex.append(ex.length() > 0 ? ", " : "").append(e);
        TextView s = line(ex.length() > 0 ? ex.toString() : "Browse them all", 16, Look.MUTED, 400);
        LinearLayout.LayoutParams sl = lp(MATCH, WRAP);
        sl.topMargin = px(3);
        lines.addView(s, sl);
        LinearLayout.LayoutParams ll = new LinearLayout.LayoutParams(0, WRAP, 1);
        ll.leftMargin = px(18);
        ll.rightMargin = px(12);
        t.addView(lines, ll);
        ImageView chev = new ImageView(a);
        chev.setImageDrawable(Icons.draw(Icons.I.CHEV, Look.DIM));
        t.addView(chev, lpPx(26, 26));
        tile(t, 18, open, null, null);
        t.setLayoutParams(lpPx(414, 128));
        return t;
    }

    // ---- hero chips ---------------------------------------------------------------------------------------------

    /** A fact chip on the billboard: 38 high, dark glass, thin light edge. */
    TextView heroChip(String s, Icons.Icon icon, int iconColor) {
        TextView t = ui.text(s, 18, Look.SOFT, 400);
        t.setSingleLine(true);
        t.setGravity(Gravity.CENTER_VERTICAL);
        t.setPadding(px(15), 0, px(15), 0);
        GradientDrawable bg = ui.round(Look.HERO_CHIP, 19); // a full pill: 38 high
        bg.setStroke(Math.max(1, px(1)), Look.WHITE_14);
        t.setBackground(bg);
        if (icon != null) {
            Drawable d = Icons.draw(icon, iconColor, px(18));
            t.setCompoundDrawables(d, null, null, null);
            t.setCompoundDrawablePadding(px(8));
        }
        return t;
    }

    /** A band behind a whole row (friends: green; anniversaries: purple). */
    LinearLayout band(int fill, int edge) {
        LinearLayout b = new LinearLayout(a);
        b.setOrientation(LinearLayout.VERTICAL);
        b.setClipChildren(false);
        b.setClipToPadding(false);
        GradientDrawable bg = ui.round(fill, 28);
        bg.setStroke(Math.max(1, px(1)), edge);
        b.setBackground(bg);
        b.setPadding(0, px(26), 0, px(18));
        return b;
    }
}
