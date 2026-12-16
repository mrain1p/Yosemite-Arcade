package com.yosemite.arcade;

import android.app.Activity;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.ShapeDrawable;
import android.graphics.drawable.shapes.RectShape;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.TextUtils;
import android.text.style.ForegroundColorSpan;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AbsListView;
import android.widget.FrameLayout;
import android.widget.GridView;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.json.JSONObject;

import java.util.Locale;

/**
 * Pieces of the browse screens (boards "Console page", "Games grid", "All collections of one kind"): the board's
 * cover (194 x 272, console tag, info tag, title, flag + language + how it plays), the All tile at a row's end,
 * row titles with a coloured icon tile, the letter slider down the right edge, and the header that scrolls away
 * with a grid. Sizes are design px (LibraryUi.px).
 */
final class BrowseUi {

    static final float CW = 194, CH = 272;
    /** One grid / row line: cover, title and the line under it. */
    static final float CELL_H = 350;

    final Activity a;
    final LibraryUi ui;

    BrowseUi(Activity a, LibraryUi ui) {
        this.a = a;
        this.ui = ui;
    }

    int px(float v) { return ui.px(v); }

    // ---- colours -----------------------------------------------------------------------------------

    /** CSS hsl(): h 0-360, s and l 0-100. */
    static int hsl(float h, float s, float l) {
        return Color.HSVToColor(hsv(((h % 360) + 360) % 360, s / 100f, l / 100f));
    }

    private static float[] hsv(float h, float s, float l) {
        float v = l + s * Math.min(l, 1 - l);
        float sv = v == 0 ? 0 : 2 * (1 - l / v);
        return new float[]{h, sv, v};
    }

    /** A console's colour on the boards (Consoles; others: from the name). */
    static int hue(String slug) {
        int h = Consoles.hue(slug);
        return h >= 0 ? h : nameHue(slug);
    }

    static int nameHue(String s) {
        return Math.abs((s == null ? "" : s.toLowerCase(Locale.ROOT)).hashCode() % 360);
    }

    /** The boards' stand-in for a missing cover: hsl(h 55% 42%) to hsl(h+30 60% 22%). */
    static GradientDrawable grad(int h, float radiusPx) {
        GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.TL_BR, new int[]{hsl(h, 55, 42), hsl(h + 30, 60, 22)});
        g.setCornerRadius(radiusPx);
        return g;
    }

    /**
     * A CSS linear-gradient(angle, color pos, ...) as a drawable: angle 0 = towards the top, 90 = towards the right;
     * the gradient line is as long as CSS makes it, so the stops land where the boards put them.
     */
    static Drawable linear(final float angleDeg, final int[] colors, final float[] stops) {
        ShapeDrawable d = new ShapeDrawable(new RectShape());
        d.setShaderFactory(new ShapeDrawable.ShaderFactory() {
            @Override public Shader resize(int w, int h) {
                double a = Math.toRadians(angleDeg);
                float dx = (float) Math.sin(a), dy = (float) -Math.cos(a);
                float half = (float) (Math.abs(w * Math.sin(a)) + Math.abs(h * Math.cos(a))) / 2f;
                float cx = w / 2f, cy = h / 2f;
                return new LinearGradient(cx - dx * half, cy - dy * half, cx + dx * half, cy + dy * half,
                        colors, stops, Shader.TileMode.CLAMP);
            }
        });
        return d;
    }

    /** The page colour at an alpha 0-1 (the boards' shades fade into the page). */
    static int shade(float alpha) {
        return (Math.round(alpha * 255) << 24) | (LibraryUi.BG & 0x00FFFFFF);
    }

    /**
     * "a" or "an" before a console's name, as it is said: "an Amstrad CPC", "an Atari ST/STE", "an NES", "an MSX",
     * but "a GameCube", "a 3DO", "a Uzebox". Letters read out one by one (a first word in capitals) go by their sound.
     */
    static String aOrAn(String name) {
        String n = name == null ? "" : name.trim();
        if (n.isEmpty()) return "a";
        String first = n.split("[\\s/-]", 2)[0];
        char c = Character.toLowerCase(n.charAt(0));
        boolean spelled = first.length() >= 2 && first.length() <= 4 && Character.isLetter(first.charAt(0))
                && first.equals(first.toUpperCase(java.util.Locale.ROOT)) && !first.equals("SEGA") && !first.equals("NUON");
        if (spelled) return "aefhilmnorsx".indexOf(c) >= 0 ? "an" : "a"; // "an F", "an N", "an S", "an X"; "a U", "a P"
        if (c == 'u') return n.toLowerCase(java.util.Locale.ROOT).matches("u(ni|se|si|su|ze|ra|ro|ti).*") ? "a" : "an";
        return "aeiox".indexOf(c) >= 0 ? "an" : "a"; // "an Xbox"
    }

    /** A console's name without its maker when the rest stands alone ("Nintendo GameCube" -> "GameCube"). */
    static String plainConsoleName(String name) {
        if (name == null) return "";
        String[] makers = {"Nintendo ", "Sony ", "Sega ", "SEGA ", "Microsoft "};
        for (String m : makers) {
            if (!name.startsWith(m)) continue;
            String rest = name.substring(m.length()).trim();
            // "Nintendo 64", "Nintendo Entertainment System" need the maker
            if (rest.isEmpty() || !Character.isLetter(rest.charAt(0)) || rest.startsWith("Entertainment")) return name;
            return rest;
        }
        return name;
    }

    /*
     * A console's names, all here: plainConsoleName (titles: "GameCube · all games"), shortName (the tag on covers),
     * chipName (Search's Console control).
     */

    /**
     * A short console name for the tag on covers ("GC", "N64"): one table (Consoles) for every cover (Home, Browse,
     * Library, Search, the game page's chip), so a console's tag reads the same everywhere. displayName (RomM's) is used for
     * consoles the table doesn't list.
     */
    static String shortName(String slug, String displayName) {
        String known = Consoles.tag(slug);
        if (known != null) return known;
        // not listed: RomM's name when it's short, else its initials ("Fairchild Channel F" -> "FCF")
        String n = displayName == null ? "" : displayName.trim();
        if (!n.isEmpty() && !n.equals(slug)) {
            if (n.length() <= 6) return n.toUpperCase(Locale.ROOT);
            StringBuilder b = new StringBuilder();
            for (String w : n.split("[\\s/-]+")) {
                if (w.isEmpty()) continue;
                if (w.length() <= 3 || w.matches(".*[0-9].*")) b.append(w); else b.append(w.charAt(0));
            }
            String t = b.toString().toUpperCase(Locale.ROOT);
            if (!t.isEmpty()) return t.length() > 6 ? t.substring(0, 6) : t;
        }
        String s = slug == null ? "" : slug.replaceAll("[^A-Za-z0-9]", "").toUpperCase(Locale.ROOT);
        return s.length() > 5 ? s.substring(0, 5) : s;
    }

    /**
     * A console's name on Search's Console control, as on the board ("GameCube", "Game Boy"; a word where the cover tag
     * has letters); others: the name without its maker.
     */
    static String chipName(String slug, String name) {
        String s = Consoles.chip(slug);
        if (s != null) return s;
        if (name == null || name.isEmpty()) return slug;
        for (String maker : new String[]{"Nintendo ", "Sega ", "Sony ", "Microsoft ", "SNK ", "NEC ", "Bandai "}) {
            if (name.startsWith(maker) && name.length() > maker.length() + 2 && Character.isLetter(name.charAt(maker.length()))) {
                return name.substring(maker.length());
            }
        }
        return name;
    }

    /**
     * A console's name on Home's console card: in full when it fits the card (fits), else its short name, Search's chip
     * ("Nintendo Entertainment System" -> "NES", "Nintendo Switch" -> "Switch", "Amstrad CPC" -> "Amstrad").
     */
    static String tileName(String slug, String name, boolean fits) {
        if (fits || name == null || name.isEmpty()) return name == null ? "" : name;
        return chipName(slug, name);
    }

    // ---- the line under a cover ---------------------------------------------------------------------

    /** "🇺🇸 EN · Streamed": first region flag, first language (+ how many more), how it plays. Settings decide the first part. */
    static String metaLine(Activity a, Library.Game g) {
        StringBuilder sb = new StringBuilder(Marks.cover(g.marks, UiPrefs.coverLanguage(a)));
        String how = Library.how(g.platform).cover(Device.here(a));
        if (!how.isEmpty()) sb.append(sb.length() > 0 ? "  ·  " : "").append(how);
        return sb.toString();
    }

    /** "Today", "Last night", "Yesterday", "Nov 28": when you last played (tag on Continue playing covers). */
    static String playedTag(long t) {
        if (t <= 0) return null;
        String w = StreamScreens.when(t);
        int comma = w.lastIndexOf(", ");
        return comma > 0 ? w.substring(0, comma) : w;
    }

    // ---- info tags on covers (from RomM's answer) ---------------------------------------------------

    /** The score as on the boards ("97"), or null. */
    static String scoreTag(JSONObject o) {
        if (o == null) return null;
        JSONObject m = o.optJSONObject("metadatum");
        double v = m == null || m.isNull("average_rating") ? 0 : m.optDouble("average_rating", 0);
        if (!(v > 0)) {
            JSONObject igdb = o.optJSONObject("igdb_metadata");
            v = igdb == null ? 0 : igdb.optDouble("total_rating", 0);
        }
        if (!(v > 0)) return null;
        return String.valueOf(Math.round(v <= 10 ? v * 10 : v));
    }

    /** "4P" for a game for up to four players (null for one player or not known). */
    static String playersTag(JSONObject o) {
        JSONObject m = o == null ? null : o.optJSONObject("metadatum");
        String pc = m == null || m.isNull("player_count") ? "" : m.optString("player_count", "");
        int max = 0;
        for (String part : pc.split("[^0-9]+")) {
            if (part.isEmpty()) continue;
            try { max = Math.max(max, Integer.parseInt(part)); } catch (NumberFormatException ignored) { }
        }
        return max > 1 ? max + "P" : null;
    }

    /** "Today", "Yesterday", "Nov 30" for games added in the last two weeks (null otherwise). */
    static String addedTag(JSONObject o) {
        return addedTag(o == null ? 0 : StreamScreens.isoTime(o.optString("created_at", "")));
    }

    /** The same for a moment in ms. */
    static String addedTag(long t) {
        if (t <= 0) return null;
        long days = LibraryFeed.calendarDaysAgo(t);
        if (days <= 0) return "Today";
        if (days == 1) return "Yesterday";
        if (days < 14) return new java.text.SimpleDateFormat("MMM d", Locale.getDefault()).format(new java.util.Date(t));
        return null;
    }

    // ---- a cover ------------------------------------------------------------------------------------

    /**
     * A board cover: the art sits 7 px inside its box (the ring is drawn in that margin), title and line under it.
     * Rows make the box focusable; grids leave focus to the GridView and show `ring` on the selected cell.
     */
    final class Cover {
        final LinearLayout col;
        final FrameLayout box, art, marks;
        final ImageView img;
        final TextView title, meta;
        View ring;

        /** How big this tile's art is: a row's follows its cover (Covers); a grid's is its column, fixed. */
        final int cw, ch;
        final boolean grid;

        Cover(boolean grid) { this(grid, px(CW), px(CH)); }

        /**
         * cw x ch: the art's size in pixels (a console's own grid uses that console's box shape; upright a grid's
         * cover fills its column, as tall as its shape makes it).
         */
        Cover(boolean grid, int cw, int ch) {
            this.cw = cw;
            this.ch = ch;
            this.grid = grid;
            int in = ui.inset();
            col = new LinearLayout(a);
            col.setOrientation(LinearLayout.VERTICAL);
            col.setClipChildren(false);
            col.setClipToPadding(false);
            box = new FrameLayout(a);
            box.setClipChildren(false);
            box.setPadding(in, in, in, in);
            art = new FrameLayout(a);
            art.setClipToOutline(true);
            art.setOutlineProvider(ui.outline(14));
            img = new ImageView(a);
            img.setScaleType(ImageView.ScaleType.CENTER_CROP);
            art.addView(img, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            art.setBackground(ui.round(LibraryUi.CHIP, 14));
            marks = new FrameLayout(a);
            art.addView(marks, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            box.addView(art, new FrameLayout.LayoutParams(cw, ch));
            if (grid) {
                ring = new View(a);
                ring.setBackground(ui.ringShape(14));
                ring.setVisibility(View.INVISIBLE);
                box.addView(ring, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            } else {
                box.setBackground(Look.control(a, new GradientDrawable(), 14));
                Look.noShadow(box);
            }
            col.addView(box, new LinearLayout.LayoutParams(cw + 2 * in, ch + 2 * in));
            title = ui.line("", 20, LibraryUi.TEXT, false);
            title.setTypeface(Look.font(500));
            LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(cw, px(26));
            tl.leftMargin = in;
            tl.topMargin = px(10) - in;
            col.addView(title, tl);
            meta = ui.line("", 18, LibraryUi.MUTED, false);
            LinearLayout.LayoutParams ml = new LinearLayout.LayoutParams(cw, px(24));
            ml.leftMargin = in;
            ml.topMargin = px(4);
            col.addView(meta, ml);
        }

        /** tag: the info tag top left ("97", "4P", "Today"), or null. */
        void bind(Library.Game g, String tag, boolean showConsole) {
            marks.removeAllViews();
            marks.setBackground(null);
            boolean titles = UiPrefs.coverTitles(a);
            title.setVisibility(titles ? View.VISIBLE : View.INVISIBLE);
            meta.setVisibility(titles ? View.VISIBLE : View.INVISIBLE);
            if (g == null) {
                title.setText("");
                meta.setText("");
                img.setTag(null);
                img.setImageDrawable(null);
                LibraryUi.veil(img, false);
                return;
            }
            title.setText(g.name);
            meta.setText(metaLine(a, g));
            Favorites.mark(marks, Favorites.is(g));
            if (grid) Covers.same(a, img, g, cw, ch);
            else Covers.into(a, img, g, col, cw, ch, ui.inset());
            boolean veil = CoverMarks.unplayable(g);
            LibraryUi.veil(img, veil);
            if (veil) ui.veilMarks(marks);
            if (tag != null) marks.addView(infoTag(tag), at(Gravity.TOP | Gravity.START));
            if (g.versions > 1) {
                // how many versions this tile stands for: top left, or above the bottom edge when a tag is there
                TextView v = infoTag(g.versions + (g.disks ? " disks" : " versions"));
                FrameLayout.LayoutParams vl = at(tag != null ? Gravity.BOTTOM | Gravity.START : Gravity.TOP | Gravity.START);
                if (tag != null && veil) vl.bottomMargin = px(ui.veilRoom());
                marks.addView(v, vl);
            }
            if (showConsole && UiPrefs.coverConsole(a) && !g.platform.isEmpty()) {
                FrameLayout.LayoutParams cl = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, px(ui.badgeH()), Gravity.TOP | Gravity.END);
                cl.setMargins(px(10), px(10), px(10), px(10));
                marks.addView(CoverMarks.consoleBadge(ui, g), cl);
            }
        }

        /** Grids: the selected cell shows its ring and grows a little. */
        void mark(boolean on) {
            if (ring != null) ring.setVisibility(on ? View.VISIBLE : View.INVISIBLE);
            float s = on ? Look.FOCUS_SCALE : 1f;
            box.animate().scaleX(s).scaleY(s).setDuration(Look.FOCUS_MS).setInterpolator(Look.EASE).start();
        }
    }

    /** LibraryUi.infoTag, never across the console tag or off the cover. */
    private TextView infoTag(String s) {
        TextView t = ui.infoTag(s);
        t.setMaxWidth(px(CW - 70));
        t.setEllipsize(TextUtils.TruncateAt.END);
        return t;
    }

    private FrameLayout.LayoutParams at(int gravity) {
        FrameLayout.LayoutParams l = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, px(ui.badgeH()), gravity);
        l.setMargins(px(10), px(10), px(10), px(10));
        return l;
    }

    /** A focusable cover for a row: OK opens, hold OK = the quick menu, Y (the tag) favorites. */
    View rowCover(final Library.Game g, String tag, boolean showConsole, Runnable open) {
        Cover c = new Cover(false);
        c.bind(g, tag, showConsole);
        ui.clickable(c.box, open);
        c.box.setOnLongClickListener(x -> { QuickActions.show(a, new Store(a), g, null, c.marks); return true; });
        c.box.setTag((Runnable) () -> Favorites.toggle(a, new Store(a), g, c.marks)); // the quick button: favorite
        ui.lift(c.box);
        return c.col;
    }

    /** The tile at a row's end: chevron, "All", how many. */
    View allTile(String count, Runnable open) {
        int in = ui.inset();
        LinearLayout t = new LinearLayout(a);
        t.setOrientation(LinearLayout.VERTICAL);
        t.setGravity(Gravity.CENTER);
        t.setBackground(Look.control(a, ui.round(LibraryUi.CARD, 14), 14));
        Look.noShadow(t);
        ImageView arrow = new ImageView(a);
        arrow.setImageDrawable(Icons.draw(Icons.I.CHEV, LibraryUi.TEXT));
        t.addView(arrow, new LinearLayout.LayoutParams(px(36), px(36)));
        TextView l = ui.text("All", 18, LibraryUi.MUTED, 400);
        LinearLayout.LayoutParams ll = LibraryUi.wrap();
        ll.topMargin = px(10);
        t.addView(l, ll);
        if (count != null && !count.isEmpty()) {
            TextView n = ui.text(count, 17, LibraryUi.MUTED, 400);
            LinearLayout.LayoutParams nl = LibraryUi.wrap();
            nl.topMargin = px(6);
            t.addView(n, nl);
        }
        ui.clickable(t, open);
        ui.lift(t);
        LinearLayout col = new LinearLayout(a);
        col.setOrientation(LinearLayout.VERTICAL);
        col.addView(t, new LinearLayout.LayoutParams(px(202) + 2 * in, px(CH) + 2 * in));
        return col;
    }

    // ---- rows ---------------------------------------------------------------------------------------

    /**
     * A row's title: icon tile (its colour at low alpha), title 30/700, hint 19 DIM. In the hand a hint longer than
     * the room beside the title (upright: "your Nintendo Entertainment System games, last played first") ends in an
     * ellipsis, never cut off at the page's edge.
     */
    View rowTitle(Icons.Icon icon, int color, String title, String hint) {
        LinearLayout h = new LinearLayout(a);
        h.setGravity(Gravity.CENTER_VERTICAL);
        if (icon != null) {
            ImageView iv = ui.iconTile(icon, color, 44, 24, 14, Look.tint(color));
            ((LinearLayout.LayoutParams) iv.getLayoutParams()).rightMargin = px(18);
            h.addView(iv);
        }
        h.addView(ui.text(title, 30, LibraryUi.TEXT, 700));
        if (hint != null && !hint.isEmpty()) {
            TextView t = ui.text(hint, 19, LibraryUi.DIM, 400);
            t.setSingleLine(true);
            if (Device.touch(a)) t.setEllipsize(TextUtils.TruncateAt.END); // as Home's rows (LibraryTiles.head)
            LinearLayout.LayoutParams tl = LibraryUi.wrap();
            tl.leftMargin = px(18);
            tl.topMargin = px(6);
            h.addView(t, tl);
        }
        return h;
    }

    /** A sideways row: items 24 apart (designed), the first art at x = 96. */
    LinearLayout rowItems(LinearLayout section, float gap) {
        int in = ui.inset();
        HorizontalScrollView sc = new HorizontalScrollView(a);
        sc.setHorizontalScrollBarEnabled(false);
        sc.setClipChildren(false);
        sc.setClipToPadding(false);
        sc.setFadingEdgeLength(0);
        sc.setOverScrollMode(View.OVER_SCROLL_NEVER);
        sc.setPadding(px(96) - in, 0, px(96) - in, 0);
        LinearLayout items = new LinearLayout(a);
        items.setClipChildren(false);
        items.setClipToPadding(false);
        items.setTag(gap);
        sc.addView(items);
        LinearLayout.LayoutParams sl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        sl.leftMargin = -px(96);
        sl.rightMargin = -px(96);
        sl.topMargin = px(16) - in;
        section.addView(sc, sl);
        return items;
    }

    void add(LinearLayout items, View v) {
        float gap = items.getTag() instanceof Float ? (Float) items.getTag() : 24f;
        LinearLayout.LayoutParams lp = LibraryUi.wrap();
        // a view with a set height keeps it (the genre chips are 52 high: with wrap they shrank to their text)
        ViewGroup.LayoutParams had = v.getLayoutParams();
        if (had != null && had.height > 0) lp.height = had.height;
        if (had != null && had.width > 0) lp.width = had.width;
        if (items.getChildCount() > 0) lp.leftMargin = px(gap) - 2 * ui.inset();
        items.addView(v, lp);
    }

    /** An empty space of a set width inside a text (the 10 px between a genre and its count). */
    static final class Gap extends android.text.style.ReplacementSpan {
        final int w;

        Gap(int w) { this.w = w; }

        @Override public int getSize(android.graphics.Paint p, CharSequence t, int s, int e, android.graphics.Paint.FontMetricsInt fm) { return w; }

        @Override public void draw(android.graphics.Canvas c, CharSequence t, int s, int e, float x, int top, int y, int bottom, android.graphics.Paint p) { }
    }

    // ---- title line with a count ----------------------------------------------------------------------

    /** "Multiplayer · 6,124 games" (count DIM 400) and an optional LAVENDER note ("· showing your favorites"). */
    CharSequence titleLine(String title, String count, String note) { return titleLine(title, count, note, false); }

    /**
     * stacked (upright on a phone, where the title is 40): the count on a line of its own under the title, a size
     * below it, so neither is cut; the TV's and sideways title keep "Title · 1,964 games" on one line.
     */
    CharSequence titleLine(String title, String count, String note, boolean stacked) {
        SpannableStringBuilder sb = new SpannableStringBuilder(title == null ? "" : title);
        if (count != null && !count.isEmpty()) {
            int st = sb.length();
            sb.append(stacked ? "\n" : " · ").append(count);
            sb.setSpan(new ForegroundColorSpan(LibraryUi.DIM), st, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            sb.setSpan(new Look.FontSpan(Look.font(400), px(stacked ? 28 : 56)), st, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        if (note != null && !note.isEmpty()) {
            int st = sb.length();
            sb.append(note);
            sb.setSpan(new ForegroundColorSpan(Look.LAVENDER), st, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            sb.setSpan(new Look.FontSpan(Look.font(500), px(24)), st, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        return sb;
    }

    // ---- the header that scrolls away with a grid ------------------------------------------------------

    /** The header moves up as the grid's first row does, and is gone once the first row has left. */
    static void follow(final GridView grid, final View header, final View slider, final int headerH0, final AbsListView.OnScrollListener more) {
        // by finger the header is in front of the grid: a grid takes every touch on it, its empty top included, so
        // the chips of a header behind it never heard a tap (keys reach them by focus, so a TV stays as it is)
        if (Device.touch(grid.getContext())) header.bringToFront();
        grid.setOnScrollListener(new AbsListView.OnScrollListener() {
            @Override public void onScrollStateChanged(AbsListView v, int state) { if (more != null) more.onScrollStateChanged(v, state); }

            @Override public void onScroll(AbsListView v, int first, int visible, int total) {
                // headerH 0: the header's own height (upright on a phone it wraps its title and chips)
                int headerH = headerH0 > 0 ? headerH0 : header.getHeight();
                // an empty or still loading grid leaves the header where it is
                int off = 0;
                if (first > 0) off = headerH;
                else if (v.getChildCount() > 0) off = Math.max(0, Math.min(headerH, v.getPaddingTop() - v.getChildAt(0).getTop()));
                header.setTranslationY(-off);
                if (slider != null) slider.setTranslationY(-Math.min(off, headerH / 2));
                if (more != null) more.onScroll(v, first, visible, total);
            }
        });
    }

    // ---- a list page's grid ----------------------------------------------------------------------------

    /** A cell shows it is the selected one (its ring, a little larger) or not. */
    interface Marker { void mark(View cell, boolean on); }

    /** The grid selected the cell at pos (with the keys or the remote). */
    interface Selected { void at(int pos); }

    /**
     * A list page's grid (LetterGrid's, Search's results): by finger an AutoGrid that counts its columns from its
     * width, on a TV cols fixed columns; colW px a column (the cells carry the ring's room), gap px between two
     * columns, rowGap between rows. No selector, scroll bar or overscroll and nothing clipped: the cells draw their
     * own ring (marker), on the selected cell while the grid has the focus. selected (may be null) hears each one.
     * The owner sets its stretch mode, padding, size and adapter.
     */
    static GridView listGrid(Activity a, int colW, int gap, int cols, int rowGap, Marker marker, Selected selected) {
        final GridView grid = Device.touch(a) ? new AutoGrid(a, colW, gap) : new GridView(a);
        grid.setNumColumns(cols);
        grid.setColumnWidth(colW);
        grid.setHorizontalSpacing(gap);
        grid.setVerticalSpacing(rowGap);
        grid.setVerticalScrollBarEnabled(false);
        grid.setOverScrollMode(View.OVER_SCROLL_NEVER);
        grid.setClipToPadding(false);
        grid.setClipChildren(false);
        grid.setSelector(new android.graphics.drawable.ColorDrawable(0));
        grid.setOnItemSelectedListener(new android.widget.AdapterView.OnItemSelectedListener() {
            View last;
            @Override public void onItemSelected(android.widget.AdapterView<?> p, View v, int pos, long id) {
                boolean focused = grid.hasFocus();
                if (last != null && (last != v || !focused)) marker.mark(last, false);
                if (focused) marker.mark(v, true);
                last = v;
                if (selected != null) selected.at(pos);
            }
            @Override public void onNothingSelected(android.widget.AdapterView<?> p) { }
        });
        grid.setOnFocusChangeListener((v, has) -> { View s = grid.getSelectedView(); if (s != null) marker.mark(s, has); });
        return grid;
    }

    /**
     * A grid that counts its columns from its own width (touch only: the TV keeps its fixed grid). A turn re-counts
     * them by itself.
     * Sideways: as many tiles of the column width as fit (gapPx between them), at least two; the caller picks how
     * spare room is shared (setStretchMode).
     * Upright ({@link #fill}): tiles of a family (Device.COVER, CARD, ...) fill the line (Device.grid), and the grid
     * tells its owner the tiles' new width, which builds its cells at that size.
     */
    static final class AutoGrid extends GridView {
        /** The owner of a filling grid: its tiles are now w px wide (the art, without the ring's room). */
        interface Sizing { void tile(int w); }

        private final int colW, gap;
        private int[] family;
        private int ring;
        private Sizing sizing;
        private int tileW = -1;

        AutoGrid(android.content.Context c, int colWidthPx, int gapPx) {
            super(c);
            colW = colWidthPx;
            gap = gapPx;
            setColumnWidth(colWidthPx);
            setHorizontalSpacing(gapPx);
        }

        /**
         * Upright: tiles of this family fill each line, each cell the tile plus ring px of room on each side
         * (the family's gap is between the tiles themselves); s hears each new width. Null: sideways again, the
         * column width and gap it was made with (the caller sets its stretch mode and its cells' size back).
         */
        void fill(int[] family, int ring, Sizing s) {
            this.family = family;
            this.ring = ring;
            sizing = s;
            tileW = -1;
            if (family == null) {
                setColumnWidth(colW);
                setHorizontalSpacing(gap);
            } else {
                setStretchMode(STRETCH_COLUMN_WIDTH); // (only the last px or two of rounding)
            }
            requestLayout();
        }

        /**
         * A list page's grid for the way the phone is held (by finger an AutoGrid; a TV's GridView is left as it
         * is): upright, tiles of family fill each line (fill); sideways, the column width it was made with, the
         * gaps stretched, and wide sets the owner's cells back to their TV size.
         */
        static void hold(GridView g, boolean narrow, int[] family, int ring, Sizing s, Runnable wide) {
            if (!(g instanceof AutoGrid)) return;
            AutoGrid ag = (AutoGrid) g;
            if (narrow) { ag.fill(family, ring, s); return; }
            ag.fill(null, 0, null);
            g.setStretchMode(STRETCH_SPACING);
            wide.run();
        }

        @Override protected void onMeasure(int w, int h) {
            int inner = MeasureSpec.getSize(w) - getPaddingLeft() - getPaddingRight();
            if (MeasureSpec.getMode(w) != MeasureSpec.UNSPECIFIED && inner > 0) {
                int[] c = Device.cells(inner, colW, gap, family, ring, Look.k(getContext()));
                if (c[0] != getNumColumns()) setNumColumns(c[0]);
                if (family != null) {
                    setColumnWidth(c[1]);
                    setHorizontalSpacing(c[2]);
                    // the cells are built again at the new size before this measure asks for its first one
                    if (c[3] != tileW) { tileW = c[3]; if (sizing != null) sizing.tile(tileW); }
                }
            }
            super.onMeasure(w, h);
        }
    }

    // ---- the letter slider ---------------------------------------------------------------------------

    static final String LETTERS = "#ABCDEFGHIJKLMNOPQRSTUVWXYZ";

    /** The letter of a name on the slider: 0 = "#" (digits and signs), 1-26 = A-Z. */
    static int letterOf(String name) {
        if (name == null || name.isEmpty()) return 0;
        char c = Character.toUpperCase(java.text.Normalizer.normalize(name.substring(0, 1), java.text.Normalizer.Form.NFD).charAt(0));
        return c >= 'A' && c <= 'Z' ? c - 'A' + 1 : 0;
    }

    interface LetterPick { void pick(int letter); }

    /**
     * Down the right edge (.azslider.sm): one focusable control. Up / Down move to the next letter that has
     * something and jump the list there; OK or Left goes back into the list.
     */
    final class Slider extends LinearLayout {
        final TextView[] cells = new TextView[LETTERS.length()];
        final boolean[] have = new boolean[LETTERS.length()];
        int cur = -1;
        LetterPick pick;
        Runnable done;

        Slider() {
            super(BrowseUi.this.a);
            setOrientation(VERTICAL);
            setGravity(Gravity.CENTER_HORIZONTAL);
            int in = ui.inset();
            setPadding(in, in + px(10), in, in + px(10));
            GradientDrawable face = ui.round(LibraryUi.CARD, 26);
            face.setStroke(Math.max(1, px(1)), LibraryUi.KEY);
            setBackground(Look.control(a, face, 26));
            Look.noShadow(this);
            setFocusable(true);
            setClickable(true);
            for (int i = 0; i < cells.length; i++) {
                TextView t = ui.text(String.valueOf(LETTERS.charAt(i)), 14, LibraryUi.DIM, 700);
                t.setGravity(Gravity.CENTER);
                LinearLayout.LayoutParams l = new LinearLayout.LayoutParams(px(38), px(24));
                if (i > 0) l.topMargin = px(1);
                addView(t, l);
                cells[i] = t;
            }
            setOnClickListener(v -> { if (done != null) done.run(); });
            ui.lift(this);
        }

        private boolean hand;
        private TextView bubble;

        /**
         * The letters' sizes in design px, the chosen one larger: a TV's 14 / 17, by thumb 20 / 23. Not through
         * Look.text on purpose (its exception for the letter slider): 26 letters must fit the strip's height, and the
         * hand floor would make them all 24 or more.
         */
        private static final float TV_OFF = 14, TV_ON = 17, HAND_OFF = 20, HAND_ON = 23;

        /**
         * Upright on a phone the strip is made for a thumb: bigger letters, a touch that reaches the screen's edge
         * and a little to the left of the strip, and the letter under the thumb shown large beside it (bubble).
         * Sideways and on a TV it is as drawn. Called when the list is arranged for the way the phone is held.
         */
        void hand(boolean narrow) {
            hand = narrow && Device.touch(a);
            int in = ui.inset(), l = hand ? px(12) : 0, r = hand ? px(36) - in : 0;
            GradientDrawable face = ui.round(LibraryUi.CARD, 26);
            face.setStroke(Math.max(1, px(1)), LibraryUi.KEY);
            android.graphics.drawable.Drawable bg = Look.control(a, face, 26);
            setBackground(hand ? new android.graphics.drawable.InsetDrawable(bg, l, 0, r, 0) : bg);
            setPadding(in + l, in + px(10), in + r, in + px(10));
            ViewGroup.LayoutParams lp = getLayoutParams();
            if (lp instanceof FrameLayout.LayoutParams) {
                lp.width = px(52) + 2 * in + l + r;
                ((FrameLayout.LayoutParams) lp).rightMargin = px(36) - in - r;
                setLayoutParams(lp);
            }
            if (!hand && bubble != null) bubble.setVisibility(GONE);
            show(cur);
        }

        /**
         * For a thumb the letters share the height there is under the header, up to 44 design px each (a TV's are
         * 24): a tall phone gets a strip most of the way down the screen.
         */
        @Override protected void onMeasure(int w, int h) {
            int each = px(24);
            if (hand && MeasureSpec.getMode(h) != MeasureSpec.UNSPECIFIED) {
                int room = MeasureSpec.getSize(h) - getPaddingTop() - getPaddingBottom() - px(16) - (cells.length - 1) * px(1);
                each = Math.max(px(24), Math.min(px(44), room / cells.length));
            } else if (MeasureSpec.getMode(h) != MeasureSpec.UNSPECIFIED) {
                // a TV: all 27 fit the height there is (with "#" the strip was one letter too tall: Z was cut off)
                int room = MeasureSpec.getSize(h) - getPaddingTop() - getPaddingBottom() - (cells.length - 1) * px(1);
                each = Math.min(px(24), room / cells.length);
            }
            for (TextView t : cells) t.getLayoutParams().height = each; // (measured right below)
            super.onMeasure(w, h);
        }

        /** The letter under the thumb, large, left of the strip at the thumb's height (-1: away). */
        private void bubble(int at) {
            if (at < 0 || !hand || !(getParent() instanceof FrameLayout)) {
                if (bubble != null) bubble.setVisibility(GONE);
                return;
            }
            if (bubble == null) {
                bubble = ui.text("", 52, Look.WHITE, 700);
                bubble.setGravity(Gravity.CENTER);
                bubble.setBackground(ui.round(Look.ACCENT, 32));
                FrameLayout.LayoutParams bl = new FrameLayout.LayoutParams(px(112), px(112), Gravity.TOP | Gravity.END);
                bl.rightMargin = getWidth() + px(4);
                ((FrameLayout) getParent()).addView(bubble, bl);
            }
            bubble.setText(String.valueOf(LETTERS.charAt(at)));
            float mid = (cells[at].getTop() + cells[at].getBottom()) / 2f;
            bubble.setTranslationY(Math.max(0, getTop() + getTranslationY() + mid - px(56)));
            bubble.setVisibility(VISIBLE);
            bubble.bringToFront();
        }

        /**
         * By finger: the letter under the finger (the nearest one that has games) is picked as it moves, and the
         * list follows; lifting the finger leaves the slider (as OK does).
         */
        @Override public boolean onTouchEvent(android.view.MotionEvent e) {
            if (Device.tv(a)) return super.onTouchEvent(e);
            int act = e.getActionMasked();
            if (act == android.view.MotionEvent.ACTION_DOWN || act == android.view.MotionEvent.ACTION_MOVE) {
                getParent().requestDisallowInterceptTouchEvent(true);
                int at = cellAt(e.getY());
                if (at >= 0 && at != cur) {
                    show(at);
                    if (pick != null) pick.pick(at);
                }
                bubble(at >= 0 ? at : cur);
                return true;
            }
            if (act == android.view.MotionEvent.ACTION_UP) {
                bubble(-1);
                if (done != null) done.run();
                return true;
            }
            if (act == android.view.MotionEvent.ACTION_CANCEL) bubble(-1);
            return act == android.view.MotionEvent.ACTION_CANCEL || super.onTouchEvent(e);
        }

        /** The letter that has something nearest the height y (in this view), or -1. */
        private int cellAt(float y) {
            int best = -1;
            float far = Float.MAX_VALUE;
            for (int i = 0; i < cells.length; i++) {
                if (!have[i]) continue;
                float mid = (cells[i].getTop() + cells[i].getBottom()) / 2f, d = Math.abs(mid - y);
                if (d < far) { far = d; best = i; }
            }
            return best;
        }

        /** The slider's size on screen (design px 52 wide, 694 high, plus the ring's room). */
        FrameLayout.LayoutParams params() {
            int in = ui.inset();
            FrameLayout.LayoutParams l = new FrameLayout.LayoutParams(px(52) + 2 * in, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP | Gravity.END);
            l.rightMargin = px(36) - in;
            return l;
        }

        void setHave(boolean[] h) {
            for (int i = 0; i < have.length; i++) have[i] = h != null && i < h.length && h[i];
            show(cur);
        }

        void show(int letter) {
            cur = letter;
            for (int i = 0; i < cells.length; i++) {
                boolean on = i == letter;
                TextView t = cells[i];
                t.setTextColor(on ? Look.WHITE : have[i] ? LibraryUi.DIM : Look.FAINT);
                t.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, px(hand ? (on ? HAND_ON : HAND_OFF) : on ? TV_ON : TV_OFF));
                t.setBackground(on ? ui.round(Look.ACCENT, 16) : null);
            }
        }

        @Override public boolean onKeyDown(int code, KeyEvent e) {
            if (code == KeyEvent.KEYCODE_DPAD_UP || code == KeyEvent.KEYCODE_DPAD_DOWN) {
                int step = code == KeyEvent.KEYCODE_DPAD_UP ? -1 : 1;
                for (int i = (cur < 0 ? (step > 0 ? -1 : cells.length) : cur) + step; i >= 0 && i < cells.length; i += step) {
                    if (!have[i]) continue;
                    show(i);
                    if (pick != null) pick.pick(i);
                    break;
                }
                return true; // the letters move; focus stays here
            }
            if (code == KeyEvent.KEYCODE_DPAD_LEFT) { // back into the list, on what the letter jumped to (as OK)
                if (done != null) done.run();
                return true;
            }
            return super.onKeyDown(code, e);
        }
    }
}
