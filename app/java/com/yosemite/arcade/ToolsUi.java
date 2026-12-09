package com.yosemite.arcade;

import android.app.Activity;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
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
 * Pieces shared by the set-up and tool screens (boards Setup, SignIn, ControllerTest, ConnectionTest, ThisTv,
 * Errors): the page with its hints bar, the eyebrow + title + line header, the fact cards (.tcard) and the advice
 * card with its coloured stripe (.tadvice). Sizes are design px (LibraryUi.px).
 */
final class ToolsUi {

    static final int PLAIN = 0, GOOD = 1, WARN = 2, BAD = 3;

    /** A network socket (wired connection), drawn like the redesign's icons (24 grid, stroke 2). */
    static final Icons.Icon ETHERNET = new Icons.Icon("M5 9h14v10H5zM9 9V6h6v3M8.5 13.5v2.5M12 13.5v2.5M15.5 13.5v2.5",
            null, 2, false, false);

    final Activity a;
    final LibraryUi ui;
    FrameLayout root;

    ToolsUi(Activity a) {
        this.a = a;
        ui = new LibraryUi(a);
    }

    int px(float v) { return ui.px(v); }

    static int tone(int t) {
        return t == GOOD ? Look.GREEN : t == WARN ? Look.AMBER : t == BAD ? Look.RED : Look.TEXT;
    }

    /** The screen: page background, the content area (LibraryUi.contentHeight) and the hints bar under it (none when no pairs). */
    FrameLayout frame(String... hints) {
        root = new FrameLayout(a);
        root.setBackgroundColor(Look.PAGE);
        root.setClipChildren(false);
        FrameLayout content = new FrameLayout(a);
        content.setClipChildren(false);
        content.setClipToPadding(false);
        a.setContentView(root);
        if (hints != null && hints.length >= 2) ui.mountHints(root, content, hints);
        else root.addView(content, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        return content;
    }

    /** A column with the page's side margins (96; upright on a phone, Look.edge) and the given top padding. */
    LinearLayout column(float top) {
        LinearLayout c = new LinearLayout(a);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setClipChildren(false);
        c.setClipToPadding(false);
        int edge = px(Look.edge(a));
        c.setPadding(edge, px(top), edge, 0);
        return c;
    }

    static FrameLayout.LayoutParams fill() {
        return new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
    }

    static LinearLayout.LayoutParams top(int px) {
        LinearLayout.LayoutParams l = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        l.topMargin = px;
        return l;
    }

    /** Eyebrow, h1 (56/700), and a body line (22 MUTED) under it. Returns the column; the line is its 3rd child. */
    LinearLayout header(String eyebrow, String title, String line, float lineTop) {
        LinearLayout h = new LinearLayout(a);
        h.setOrientation(LinearLayout.VERTICAL);
        h.addView(ui.eyebrow(eyebrow));
        TextView t = ui.text(title, Look.narrow(a) ? 44 : 56, Look.TEXT, 700); // upright: a phone's width
        Look.lineHeight(t, 1.05f);
        h.addView(t, top(px(10)));
        TextView l = body(line == null ? "" : line);
        h.addView(l, top(px(lineTop)));
        return h;
    }

    TextView headerLine(LinearLayout header) { return (TextView) header.getChildAt(2); }

    /** Body text: 22 MUTED, line height 1.45. */
    TextView body(String s) {
        TextView t = ui.text(s, 22, Look.MUTED, 400);
        Look.lineHeight(t, 1.45f);
        return t;
    }

    /** A card face: CARD, radius r, with a 1 px KEY hairline when asked. */
    GradientDrawable card(float radius, boolean hairline) {
        GradientDrawable g = ui.round(Look.CARD, radius);
        if (hairline) g.setStroke(Math.max(1, px(1)), Look.KEY);
        return g;
    }

    /** A small caps title inside a card (14/700, ls .12). */
    TextView cardTitle(String s, int color) {
        TextView t = ui.text(s, 14, color, 700);
        Look.caps(t, .12f);
        return t;
    }

    // ---- fact card (.tcard) -----------------------------------------------------------------------------

    static final class Fact {
        LinearLayout view, head;
        TextView label, value, sub;
        View push; // upright: pushes the value to the right end of the head line
    }

    /** Icon + caps label (LAVENDER), a big value (34/700), a line under it (18 MUTED). */
    Fact fact(Icons.Icon icon, String label) {
        Fact f = new Fact();
        LinearLayout c = new LinearLayout(a);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setBackground(card(22, true));
        c.setPadding(px(26), px(24), px(26), px(24));
        c.setMinimumHeight(px(176));
        LinearLayout hd = new LinearLayout(a);
        hd.setGravity(Gravity.CENTER_VERTICAL);
        hd.addView(ui.iconView(icon, Look.LAVENDER, 22));
        TextView l = ui.text(label, 17, Look.LAVENDER, 700);
        l.setSingleLine(true); // before caps: setSingleLine replaces the all-caps transformation
        Look.caps(l, .12f);
        LinearLayout.LayoutParams ll = LibraryUi.wrap();
        ll.leftMargin = px(12);
        hd.addView(l, ll);
        c.addView(hd);
        f.value = ui.text("…", 34, Look.TEXT, 700);
        f.value.setSingleLine(true);
        f.value.setEllipsize(TextUtils.TruncateAt.END);
        c.addView(f.value, top(px(14)));
        f.sub = ui.text("", 18, Look.MUTED, 400);
        Look.lineHeight(f.sub, 1.35f);
        f.sub.setMaxLines(2);
        f.sub.setEllipsize(TextUtils.TruncateAt.END);
        c.addView(f.sub, top(px(6)));
        f.view = c;
        f.head = hd;
        f.label = l;
        return f;
    }

    void set(Fact f, String value, String sub, int tone) {
        f.value.setText(value);
        f.value.setTextColor(tone(tone));
        f.sub.setText(sub == null ? "" : sub);
    }

    /** Three cards side by side, 18 apart (upright on a phone: one under the other, see arrange). */
    LinearLayout row3(Fact x, Fact y, Fact z) {
        LinearLayout r = new LinearLayout(a);
        Fact[] all = {x, y, z};
        for (int i = 0; i < all.length; i++) {
            LinearLayout.LayoutParams l = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1);
            if (i > 0) l.leftMargin = px(18);
            r.addView(all[i].view, l);
        }
        if (Device.touch(a)) {
            rows.add(r);
            facts.add(all);
            arrange(r, all);
        }
        return r;
    }

    private final java.util.List<LinearLayout> rows = new java.util.ArrayList<>();
    private final java.util.List<Fact[]> facts = new java.util.ArrayList<>();

    /**
     * In the hand, for the form the screen is in now (call it again after a turn): the rows of cards side by side,
     * or upright one card per line across the page, each a label / value line with its note under it. Only places
     * and sizes change: what the cards say stays (a test running carries on).
     */
    void arrange() {
        for (int i = 0; i < rows.size(); i++) arrange(rows.get(i), facts.get(i));
    }

    private void arrange(LinearLayout r, Fact[] all) {
        boolean n = Look.narrow(a);
        r.setOrientation(n ? LinearLayout.VERTICAL : LinearLayout.HORIZONTAL);
        for (int i = 0; i < all.length; i++) {
            LinearLayout.LayoutParams l = n ? new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                    : new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1);
            if (i > 0) { if (n) l.topMargin = px(14); else l.leftMargin = px(18); }
            all[i].view.setLayoutParams(l);
            arrange(all[i], n);
        }
    }

    /** Upright: the value at the right end of the label's line, a little smaller; sideways: under it, as the board. */
    private void arrange(Fact f, boolean narrow) {
        if (narrow == (f.value.getParent() == f.head)) return;
        ((ViewGroup) f.value.getParent()).removeView(f.value);
        if (narrow) {
            if (f.push == null) f.push = spacer();
            f.head.addView(f.push, new LinearLayout.LayoutParams(0, 1, 1));
            LinearLayout.LayoutParams vl = LibraryUi.wrap();
            vl.leftMargin = px(16);
            f.head.addView(f.value, vl);
        } else {
            f.head.removeView(f.push);
            f.view.addView(f.value, 1, top(px(14)));
        }
        f.value.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, px(narrow ? 28 : 34));
        f.label.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, px(Look.text(a, 17)));
        f.sub.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, px(Look.text(a, 18)));
        f.view.setMinimumHeight(narrow ? 0 : px(176));
        ((LinearLayout.LayoutParams) f.sub.getLayoutParams()).topMargin = px(narrow ? 10 : 6);
    }

    // ---- advice card (.tadvice) ------------------------------------------------------------------------

    static final class Advice {
        LinearLayout view;
        FrameLayout tile;
        ImageView icon;
        TextView title, body;
        Stripe bg;
    }

    /** Info tile, a title (24/700) and the advice (22 MUTED); a coloured stripe down the left edge. */
    Advice advice(String title) {
        Advice v = new Advice();
        LinearLayout c = new LinearLayout(a);
        c.setClipChildren(false);
        c.setClipToPadding(false);
        v.bg = new Stripe(px(22), Math.max(1, px(1)), px(6));
        c.setBackground(v.bg);
        c.setPadding(px(28), px(24), px(28), px(24));
        v.tile = new FrameLayout(a);
        v.icon = new ImageView(a);
        v.tile.addView(v.icon, new FrameLayout.LayoutParams(px(26), px(26), Gravity.CENTER));
        LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(px(52), px(52));
        tl.gravity = Gravity.TOP;
        c.addView(v.tile, tl);
        LinearLayout text = new LinearLayout(a);
        text.setOrientation(LinearLayout.VERTICAL);
        v.title = ui.text(title, 24, Look.TEXT, 700);
        text.addView(v.title);
        v.body = body("");
        text.addView(v.body, top(px(6)));
        LinearLayout.LayoutParams xl = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
        xl.leftMargin = px(20);
        xl.gravity = Gravity.CENTER_VERTICAL;
        c.addView(text, xl);
        v.view = c;
        tone(v, GOOD);
        return v;
    }

    void tone(Advice v, int tone) {
        int c = tone == WARN ? Look.AMBER : tone == BAD ? Look.RED : Look.GREEN;
        int bg = tone == WARN ? Look.AMBER_BG : tone == BAD ? Look.RED_BG : Look.GREEN_BG;
        v.bg.setStripe(c);
        v.tile.setBackground(ui.round(bg, 16));
        v.icon.setImageDrawable(Icons.draw(Icons.I.INFO, c));
    }

    /** CARD with a 1 px KEY hairline and a coloured stripe along the left edge (inset box-shadow on the boards). */
    static final class Stripe extends Drawable {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path path = new Path();
        private final RectF r = new RectF();
        private final float radius;
        private final int line, stripe;
        private int stripeColor = Look.GREEN;

        Stripe(float radiusPx, int linePx, int stripePx) {
            radius = radiusPx;
            line = linePx;
            stripe = stripePx;
        }

        void setStripe(int c) { stripeColor = c; invalidateSelf(); }

        @Override protected void onBoundsChange(Rect b) {
            r.set(b);
            path.reset();
            path.addRoundRect(r, radius, radius, Path.Direction.CW);
        }

        @Override public void draw(Canvas c) {
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(Look.CARD);
            c.drawPath(path, paint);
            int save = c.save();
            c.clipPath(path);
            paint.setColor(stripeColor);
            c.drawRect(r.left, r.top, r.left + stripe, r.bottom, paint);
            c.restoreToCount(save);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(line);
            paint.setColor(Look.KEY);
            RectF in = new RectF(r.left + line / 2f, r.top + line / 2f, r.right - line / 2f, r.bottom - line / 2f);
            c.drawRoundRect(in, radius, radius, paint);
        }

        @Override public void setAlpha(int al) { paint.setAlpha(al); }
        @Override public void setColorFilter(ColorFilter f) { paint.setColorFilter(f); }
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }

    /**
     * A frame as tall as its content, but never taller than the room it's given (a weighted child of a column): a
     * card that wraps a short list and scrolls a long one inside the page.
     */
    static final class CapFrame extends FrameLayout {
        CapFrame(android.content.Context c) { super(c); }

        @Override protected void onMeasure(int w, int h) {
            if (MeasureSpec.getMode(h) == MeasureSpec.EXACTLY) h = MeasureSpec.makeMeasureSpec(MeasureSpec.getSize(h), MeasureSpec.AT_MOST);
            super.onMeasure(w, h);
        }
    }

    /** A view that takes no focus and shows nothing (spacers). */
    View spacer() {
        View v = new View(a);
        v.setFocusable(false);
        return v;
    }
}
