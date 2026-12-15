package com.yosemite.arcade;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.os.Bundle;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * Settings › Streaming & picture › Screen edges (a TV only): how far in from the screen's edges everything that must
 * be seen or pressed keeps (Look.SAFE_X / SAFE_Y, the TV-safe line). Many TVs zoom the picture and cut its edges, each
 * by its own amount, so the player moves white marks until they just touch the edges of their screen; the line keeps
 * Look.EDGE_MIN (a focus ring's room) further in than the marks.
 * Two rows: Sides and Top and bottom, Left moves those marks in and Right out, EDGE_STEP design px a press; Save keeps
 * it (Store.setEdges, which puts it in force), Reset puts the marks back at the standard line, Back leaves with
 * nothing saved. Everything sits in the middle, far inside any line, and the page has no hints bar (its marks run
 * along the bottom). StartActivity's debug hook (--ez edges true) opens it too.
 */
public class ScreenEdgesActivity extends TvActivity {

    private Store store;
    private LibraryUi ui;
    private Marks marks;
    private View sides, topBottom;
    /** Where the marks are now, design px (not yet saved). */
    private int x, y;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        store = new Store(this);
        ui = new LibraryUi(this);
        x = Look.SAFE_X;
        y = Look.SAFE_Y;

        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Look.PAGE);
        marks = new Marks(this);
        root.addView(marks, ToolsUi.fill());

        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setClipChildren(false);
        card.setClipToPadding(false);
        card.setBackground(ui.round(Look.CARD, 28));
        card.setPadding(ui.px(48), ui.px(40), ui.px(48), ui.px(40));
        card.addView(ui.eyebrow("Streaming & picture"));
        TextView title = ui.text("Screen edges", 44, Look.TEXT, 700);
        card.addView(title, ToolsUi.top(ui.px(8)));
        TextView what = ui.text("Move the white marks until they just touch the edges of your screen, all four still "
                + "showing. Everything in the app stays inside them.", 22, Look.MUTED, 400);
        Look.lineHeight(what, 1.45f);
        card.addView(what, ToolsUi.top(ui.px(12)));

        sides = row("Sides", "The marks on the left and right");
        card.addView(sides, ToolsUi.top(ui.px(28)));
        topBottom = row("Top and bottom", "The marks along the top and the bottom");
        card.addView(topBottom, ToolsUi.top(ui.px(10) - 2 * ui.inset()));

        LinearLayout buttons = new LinearLayout(this);
        buttons.setClipChildren(false);
        buttons.setGravity(Gravity.CENTER_VERTICAL);
        buttons.addView(ui.button(LibraryUi.PRIMARY, "Save", Icons.I.CHECK, LibraryUi.S_64, this::save));
        TextView reset = ui.button(LibraryUi.SECONDARY, "Reset", null, LibraryUi.S_64, this::reset);
        ((LinearLayout.LayoutParams) reset.getLayoutParams()).leftMargin = ui.px(12); // (its own height: the ring's room)
        buttons.addView(reset);
        LinearLayout.LayoutParams bl = ToolsUi.top(ui.px(24) - ui.inset());
        bl.leftMargin = -ui.inset();
        card.addView(buttons, bl);

        LinearLayout keys = new LinearLayout(this);
        keys.setGravity(Gravity.CENTER_VERTICAL);
        String[] pairs = {"Left Right", "Move the marks", "OK", "Save", "Back", "Cancel, nothing saved"};
        for (int i = 0; i < pairs.length; i += 2) {
            keys.addView(ui.key(pairs[i]));
            TextView t = ui.text(pairs[i + 1], 19, Look.MUTED, 400);
            LinearLayout.LayoutParams tl = LibraryUi.wrap();
            if (i + 2 < pairs.length) tl.rightMargin = ui.px(32);
            keys.addView(t, tl);
        }
        card.addView(keys, ToolsUi.top(ui.px(24)));

        root.addView(card, new FrameLayout.LayoutParams(ui.px(960), ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));
        setContentView(root);
        sides.requestFocus();
    }

    /** A row Left / Right moves the marks of (keys); OK on it saves, as the page's own OK. */
    private View row(String label, String sub) {
        LinearLayout r = new LinearLayout(this);
        r.setGravity(Gravity.CENTER_VERTICAL);
        int in = ui.inset();
        r.setPadding(ui.px(24) + in, 0, ui.px(24) + in, 0);
        r.setBackground(Look.control(this, ui.round(Look.RAISED, 18), 18));
        Look.noShadow(r);
        r.setMinimumHeight(ui.px(84) + 2 * in);
        LinearLayout words = new LinearLayout(this);
        words.setOrientation(LinearLayout.VERTICAL);
        words.addView(ui.text(label, 22, Look.TEXT, 700));
        TextView s = ui.text(sub, 17, Look.MUTED, 400);
        words.addView(s, ToolsUi.top(ui.px(4)));
        r.addView(words, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        r.addView(ui.key("Left"));
        r.addView(ui.text("In", 19, Look.SOFT, 400));
        TextView right = ui.key("Right");
        ((LinearLayout.LayoutParams) right.getLayoutParams()).leftMargin = ui.px(28);
        r.addView(right);
        r.addView(ui.text("Out", 19, Look.SOFT, 400));
        ui.clickable(r, this::save);
        ui.lift(r, 1.01f);
        LinearLayout.LayoutParams l = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        l.leftMargin = l.rightMargin = -in;
        r.setLayoutParams(l);
        return r;
    }

    @Override
    protected boolean keys(KeyEvent e) {
        int k = e.getKeyCode();
        View f = getCurrentFocus();
        if ((k == KeyEvent.KEYCODE_DPAD_LEFT || k == KeyEvent.KEYCODE_DPAD_RIGHT) && f != null && (f == sides || f == topBottom)) {
            if (e.getAction() == KeyEvent.ACTION_DOWN) {
                int by = k == KeyEvent.KEYCODE_DPAD_RIGHT ? -Look.EDGE_STEP : Look.EDGE_STEP; // out: a smaller margin
                if (f == sides) x = Look.edgeX(x + by);
                else y = Look.edgeY(y + by);
                marks.invalidate();
            }
            return true;
        }
        return super.keys(e);
    }

    private void save() {
        boolean moved = x != Look.SAFE_X || y != Look.SAFE_Y;
        store.setEdges(x, y);
        DebugLog.add(this, DebugLog.EVENT, "Screen edges: " + x + " / " + y);
        if (moved) Toasts.show(this, "Screen edges saved", Toasts.OK);
        finish();
    }

    private void reset() {
        x = Look.EDGE_X;
        y = Look.EDGE_Y;
        marks.invalidate();
        if (sides != null) sides.requestFocus();
    }

    /**
     * The marks, EDGE_MIN outside the line: a thin frame all round, white corners and an arrow in the middle of each
     * side pointing at the screen's edge, each lying just inside the frame; what lies outside it a shade lighter.
     */
    private final class Marks extends View {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path arrow = new Path();

        Marks(Context c) { super(c); }

        @Override
        protected void onDraw(Canvas c) {
            int w = getWidth(), h = getHeight();
            float k = ui.k, l = (x - Look.EDGE_MIN) * k, t = (y - Look.EDGE_MIN) * k, r = w - l, b = h - t;
            float thick = Math.max(3, 8 * k), len = 96 * k, line = Math.max(1, 2 * k), head = 30 * k;
            p.setStyle(Paint.Style.FILL);
            p.setColor(Look.RAISED); // outside the line
            c.drawRect(0, 0, w, t, p);
            c.drawRect(0, b, w, h, p);
            c.drawRect(0, t, l, b, p);
            c.drawRect(r, t, w, b, p);
            p.setColor(Look.LAVENDER); // the frame
            c.drawRect(l, t, r, t + line, p);
            c.drawRect(l, b - line, r, b, p);
            c.drawRect(l, t, l + line, b, p);
            c.drawRect(r - line, t, r, b, p);
            p.setColor(Look.WHITE); // the corners
            c.drawRect(l, t, l + len, t + thick, p);
            c.drawRect(l, t, l + thick, t + len, p);
            c.drawRect(r - len, t, r, t + thick, p);
            c.drawRect(r - thick, t, r, t + len, p);
            c.drawRect(l, b - thick, l + len, b, p);
            c.drawRect(l, b - len, l + thick, b, p);
            c.drawRect(r - len, b - thick, r, b, p);
            c.drawRect(r - thick, b - len, r, b, p);
            float mx = w / 2f, my = h / 2f; // the arrows, their points on the line
            tri(c, mx, t, mx - head, t + head, mx + head, t + head);
            tri(c, mx, b, mx - head, b - head, mx + head, b - head);
            tri(c, l, my, l + head, my - head, l + head, my + head);
            tri(c, r, my, r - head, my - head, r - head, my + head);
        }

        private void tri(Canvas c, float ax, float ay, float bx, float by, float cx, float cy) {
            arrow.reset();
            arrow.moveTo(ax, ay);
            arrow.lineTo(bx, by);
            arrow.lineTo(cx, cy);
            arrow.close();
            c.drawPath(arrow, p);
        }
    }
}
