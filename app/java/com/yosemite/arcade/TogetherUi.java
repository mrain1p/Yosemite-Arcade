package com.yosemite.arcade;

import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * Pieces the Play together, Party and Join screens share on top of LibraryUi: focusable cards with the 7 px ring
 * room, box-art covers in the boards' bigger size, row titles with an icon tile, and small status pills.
 */
final class TogetherUi {

    private TogetherUi() { }

    /** A focusable card: outer carries the ring (7 px around), inner is the visible card (clipped to its corners). */
    static final class Card {
        FrameLayout outer, inner;
        float radius;
    }

    /**
     * w / h: the visible size in design px (w <= 0: as wide as there is room; h <= 0: as tall as what is in it, an
     * upright card whose words wrap). face: the card's own look.
     */
    static Card card(LibraryUi ui, float w, float h, float radius, Drawable face, Runnable click) {
        Card c = new Card();
        c.radius = radius;
        int in = ui.inset();
        c.outer = new FrameLayout(ui.a);
        c.outer.setClipChildren(false);
        c.outer.setBackground(Look.control(ui.a, face, radius));
        Look.noShadow(c.outer);
        c.inner = new FrameLayout(ui.a);
        c.inner.setClipToOutline(true);
        c.inner.setOutlineProvider(ui.outline(radius));
        FrameLayout.LayoutParams il = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
        il.setMargins(in, in, in, in);
        c.outer.addView(c.inner, il);
        c.outer.setLayoutParams(new LinearLayout.LayoutParams(w > 0 ? ui.px(w) + 2 * in : ViewGroup.LayoutParams.MATCH_PARENT,
                h > 0 ? ui.px(h) + 2 * in : ViewGroup.LayoutParams.WRAP_CONTENT));
        if (click != null) ui.clickable(c.outer, click);
        return c;
    }

    /** CARD with a 1 px KEY hairline (the boards' .tcard). */
    static GradientDrawable cardFace(LibraryUi ui, float radius) {
        return stroke(ui, Look.CARD, radius, Look.KEY, 1);
    }

    static GradientDrawable stroke(LibraryUi ui, int fill, float radius, int strokeColor, float width) {
        GradientDrawable g = ui.round(fill, radius);
        if (width > 0) g.setStroke(Math.max(1, ui.px(width)), strokeColor);
        return g;
    }

    /** A box-art cover in the given size (194x272 on these boards): marks, ring, hold OK = the quick menu. */
    static View cover(final LibraryUi ui, final Library.Game g, float w, float h, String sub, Runnable open) {
        return cover(ui, g, w, h, sub, open, null);
    }

    /** tag: a green "4P" in the top left corner (how many can play), or null. */
    static View cover(final LibraryUi ui, final Library.Game g, float w, float h, String sub, Runnable open, String tag) {
        return cover(ui, g, w, h, sub, open, tag, null);
    }

    /** quickPlay: what Y on a controller does on this cover (the box's tag, as LibraryUi.cover), or null. */
    static View cover(final LibraryUi ui, final Library.Game g, float w, float h, String sub, Runnable open, String tag, Runnable quickPlay) {
        LinearLayout col = new LinearLayout(ui.a);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setClipChildren(false);
        FrameLayout box = new FrameLayout(ui.a);
        box.setBackground(ui.round(Look.RAISED, 14));
        box.setForeground(ui.ring(14));
        ImageView iv = new ImageView(ui.a);
        iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
        iv.setClipToOutline(true);
        iv.setOutlineProvider(ui.outline(14));
        box.addView(iv, new FrameLayout.LayoutParams(ui.px(w), ui.px(h)));
        if (g.cover.isEmpty()) {
            TextView t = ui.text(g.name, 22, Look.MUTED, 700);
            t.setGravity(Gravity.CENTER);
            t.setPadding(ui.px(14), 0, ui.px(14), 0);
            box.addView(t, new FrameLayout.LayoutParams(ui.px(w), ui.px(h), Gravity.CENTER));
        }
        FrameLayout marks = new FrameLayout(ui.a);
        box.addView(marks, new FrameLayout.LayoutParams(ui.px(w), ui.px(h)));
        ui.badges(marks, g);
        if (tag != null) {
            TextView t = ui.text(tag, 14, Look.GREEN_TEXT, 700);
            t.setGravity(Gravity.CENTER);
            t.setPadding(ui.px(10), 0, ui.px(10), 0);
            t.setBackground(ui.round(Look.GREEN, 8));
            FrameLayout.LayoutParams tl = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ui.px(28), Gravity.TOP | Gravity.START);
            tl.leftMargin = ui.px(10);
            tl.topMargin = ui.px(10);
            box.addView(t, tl);
            for (int i = 0; i < marks.getChildCount(); i++) { // "3 versions" (top left too) moves under the tag
                ViewGroup.LayoutParams p = marks.getChildAt(i).getLayoutParams();
                if (p instanceof FrameLayout.LayoutParams && ((FrameLayout.LayoutParams) p).gravity == (Gravity.TOP | Gravity.START))
                    ((FrameLayout.LayoutParams) p).topMargin += ui.px(28 + 6);
            }
        }
        ui.clickable(box, open);
        box.setOnLongClickListener(x -> { QuickActions.show(ui.a, new Store(ui.a), g, null); return true; });
        box.setTag(quickPlay); // Y on a controller (the screens read it)
        ui.lift(box);
        col.addView(box, new LinearLayout.LayoutParams(ui.px(w), ui.px(h)));
        if (!g.cover.isEmpty()) Covers.into(ui.a, iv, g.cover, g.platform, col, ui.px(w), ui.px(h), 0);
        TextView n = one(ui, g.name, 20, Look.TEXT, 500);
        LinearLayout.LayoutParams nl = new LinearLayout.LayoutParams(ui.px(w), ViewGroup.LayoutParams.WRAP_CONTENT);
        nl.topMargin = ui.px(10);
        col.addView(n, nl);
        if (sub != null && !sub.isEmpty()) {
            TextView s = one(ui, sub, 18, Look.MUTED, 400);
            LinearLayout.LayoutParams sl = new LinearLayout.LayoutParams(ui.px(w), ViewGroup.LayoutParams.WRAP_CONTENT);
            sl.topMargin = ui.px(4);
            col.addView(s, sl);
        }
        col.setLayoutParams(new LinearLayout.LayoutParams(ui.px(w), ViewGroup.LayoutParams.WRAP_CONTENT));
        return col;
    }

    /** "EN · Streamed" under a cover. */
    static String sub(android.content.Context c, Library.Game g) {
        String how = Library.isStreamed(g.platform) ? "Streamed" : Library.worksOnThisTv(g.platform) ? "On " + Device.here(c) : "";
        if (g.marks.isEmpty()) return how;
        return how.isEmpty() ? g.marks : g.marks + "  ·  " + how;
    }

    /**
     * A row title: icon tile (44, r14, the colour at 22 alpha), title 30/700, hint 19 DIM. Upright on a phone the hint
     * goes under the title (one line beside it has no room).
     */
    static LinearLayout rowTitle(LibraryUi ui, Icons.Icon icon, int color, String title, String hint) {
        LinearLayout r = new LinearLayout(ui.a);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.addView(iconTile(ui, icon, color, 44, 14, 24));
        if (Look.narrow(ui.a) && hint != null && !hint.isEmpty()) {
            LinearLayout words = new LinearLayout(ui.a);
            words.setOrientation(LinearLayout.VERTICAL);
            words.addView(one(ui, title, 30, Look.TEXT, 700));
            LinearLayout.LayoutParams hl = LibraryUi.wrap();
            hl.topMargin = ui.px(4);
            words.addView(one(ui, hint, 19, Look.DIM, 400), hl);
            LinearLayout.LayoutParams wl = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
            wl.leftMargin = ui.px(18);
            r.addView(words, wl);
            return r;
        }
        TextView t = ui.text(title, 30, Look.TEXT, 700);
        LinearLayout.LayoutParams tl = LibraryUi.wrap();
        tl.leftMargin = ui.px(18);
        r.addView(t, tl);
        if (hint != null && !hint.isEmpty()) {
            TextView h = one(ui, hint, 19, Look.DIM, 400);
            LinearLayout.LayoutParams hl = LibraryUi.wrap();
            hl.leftMargin = ui.px(18);
            r.addView(h, hl);
        }
        return r;
    }

    /** An icon on a rounded tile of its colour at 22 alpha (or a fill: bg != 0). */
    static ImageView iconTile(LibraryUi ui, Icons.Icon icon, int color, float size, float radius, float iconSize) {
        ImageView iv = new ImageView(ui.a);
        iv.setImageDrawable(Icons.draw(icon, color, ui.px(iconSize)));
        int p = (ui.px(size) - ui.px(iconSize)) / 2; // icons have no size of their own: the padding sets it
        iv.setPadding(p, p, p, p);
        iv.setBackground(ui.round(Look.tint(color), radius));
        iv.setLayoutParams(new LinearLayout.LayoutParams(ui.px(size), ui.px(size)));
        return iv;
    }

    /** A status pill (not focusable): text in its colour on a fill, with an optional dot. */
    static TextView pill(LibraryUi ui, String text, int fill, int color, float h, float size, boolean dot) {
        TextView t = ui.text(text, size, color, 700);
        t.setSingleLine(true);
        t.setEllipsize(TextUtils.TruncateAt.END);
        t.setGravity(Gravity.CENTER_VERTICAL);
        t.setPadding(ui.px(dot ? 14 : 16), 0, ui.px(16), 0);
        t.setBackground(ui.round(fill, LibraryUi.PILL));
        if (dot) {
            GradientDrawable d = Look.oval(color);
            d.setBounds(0, 0, ui.px(10), ui.px(10));
            t.setCompoundDrawables(d, null, null, null);
            t.setCompoundDrawablePadding(ui.px(10));
        }
        t.setFocusable(false);
        t.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ui.px(h)));
        return t;
    }

    /** A two-colour gradient card face (the boards' 160deg action cards: close to top to bottom). */
    static GradientDrawable gradient(LibraryUi ui, int from, int to, float radius) {
        GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, new int[]{from, to});
        g.setCornerRadius(ui.px(radius));
        return g;
    }

    /** A view at a spot of a FrameLayout, in design px (focusable: the ring's room is added around it). */
    static void put(LibraryUi ui, FrameLayout parent, View v, float x, float y, float w, float h, boolean focusable) {
        int in = focusable ? ui.inset() : 0;
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(w <= 0 ? ViewGroup.LayoutParams.WRAP_CONTENT : ui.px(w) + 2 * in,
                h <= 0 ? ViewGroup.LayoutParams.WRAP_CONTENT : ui.px(h) + 2 * in, Gravity.TOP | Gravity.START);
        lp.leftMargin = ui.px(x) - in;
        lp.topMargin = ui.px(y) - in;
        parent.addView(v, lp);
    }

    /** A blurred, faded copy of a game's box art behind a card (blur from Android 12; older: just faded). */
    static ImageView backdrop(LibraryUi ui, float alpha) {
        ImageView bg = new ImageView(ui.a);
        bg.setScaleType(ImageView.ScaleType.CENTER_CROP);
        bg.setAlpha(android.os.Build.VERSION.SDK_INT >= 31 ? alpha : alpha * .6f);
        if (android.os.Build.VERSION.SDK_INT >= 31) {
            bg.setRenderEffect(android.graphics.RenderEffect.createBlurEffect(ui.px(30), ui.px(30), android.graphics.Shader.TileMode.CLAMP));
        }
        return bg;
    }

    static String hex(int c) { return String.format(java.util.Locale.ROOT, "#%06X", c & 0xFFFFFF); }

    /** The first letter of a name, upper case ("?" for none). */
    static String initial(String name) {
        String n = name == null ? "" : name.trim();
        return n.isEmpty() ? "?" : n.substring(0, 1).toUpperCase(java.util.Locale.ROOT);
    }

    /** One line of text in a weight, cut with an ellipsis. */
    static TextView one(LibraryUi ui, String s, float size, int color, int weight) {
        TextView t = ui.text(s, size, color, weight);
        t.setSingleLine(true);
        t.setEllipsize(TextUtils.TruncateAt.END);
        return t;
    }

    /** A vertical gap. */
    static View gap(LibraryUi ui, float h) {
        View v = new View(ui.a);
        v.setLayoutParams(new LinearLayout.LayoutParams(1, ui.px(h)));
        return v;
    }
}
