package com.yosemite.arcade;

import android.app.Activity;
import android.content.Context;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.function.IntConsumer;

/**
 * Building blocks of the Settings screens (boards Settings*, ServerEdit): cards, the rows a page is made of (toggle,
 * link, a choice, a switch that opens a dialog, a fixed row), a column that keeps the boards' gaps while focusable
 * controls carry their 7 px ring room, a scroll view that leaves scrolling to Look.scrollIntoView. A page builds its
 * rows here, never by hand; a row given a key is remembered under it (Keys), so a rebuild puts focus back there.
 */
final class SettingsKit {

    /** Where a screen remembers its focusable views by name (SettingsActivity.key). */
    interface Keys { void key(String k, View v); }

    final Activity a;
    final LibraryUi ui;
    final int in; // the ring room around a focusable control
    private final Keys keys;

    SettingsKit(Activity a) { this(a, null); }

    SettingsKit(Activity a, Keys keys) {
        this.a = a;
        this.keys = keys;
        ui = new LibraryUi(a);
        in = ui.inset();
    }

    int px(float v) { return ui.px(v); }

    /** Remembers v under k (a screen without Keys remembers nothing). */
    <T extends View> T key(String k, T v) {
        if (keys != null) keys.key(k, v);
        return v;
    }

    /** Names a segmented control's options "prefix_n" so a rebuild can return focus there. */
    void keySeg(String prefix, LinearLayout seg) {
        for (int i = 0; i < seg.getChildCount(); i++) key(prefix + "_" + i, seg.getChildAt(i));
    }

    // ---- layout --------------------------------------------------------------------------------------------

    /** A vertical stack with a designed gap between its children's visible edges. */
    static final class Col {
        LinearLayout v;
        float gap;
        boolean lastRing;
    }

    /** A Col's view, so a screen can tell which column a focused control stands in (ownColumn). */
    static final class ColView extends LinearLayout {
        ColView(Context c) { super(c); }
    }

    /**
     * Up or Down from f, kept in f's own column: the nearest control that way inside the innermost column that has
     * one, or null when f's columns end there. Android's own search weighs how far a control is and whether it lines
     * up, so from a row of choices it could jump to the column beside it and pass over the row straight above (the
     * choices there are narrower): that row was then reachable only from the one choice that happened to line up.
     */
    static View ownColumn(View f, int dir) {
        for (View p = f; p != null; p = p.getParent() instanceof View ? (View) p.getParent() : null) {
            if (!(p instanceof ColView)) continue;
            View next = android.view.FocusFinder.getInstance().findNextFocus((ViewGroup) p, f, dir);
            if (next != null && next != f) return next;
        }
        return null;
    }

    Col column(float gap) {
        Col c = new Col();
        c.v = new ColView(a);
        c.v.setOrientation(LinearLayout.VERTICAL);
        c.v.setClipChildren(false);
        c.v.setClipToPadding(false);
        c.gap = gap;
        return c;
    }

    /** ring: the child is (or is a row of) focusable controls laid out with ring room around their visible shape. */
    void add(Col c, View child, boolean ring) {
        add(c, child, ring, c.v.getChildCount() == 0 ? 0 : c.gap);
    }

    void add(Col c, View child, boolean ring, float gapBefore) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        ViewGroup.LayoutParams had = child.getLayoutParams();
        if (had != null && had.height > 0) lp.height = had.height;
        int top = c.v.getChildCount() == 0 ? 0 : px(gapBefore);
        if (c.v.getChildCount() > 0 && c.lastRing) top -= in;
        if (ring) {
            top -= in; // its visible edge, not its ring room, sits at the gap
            lp.leftMargin = -in;
            lp.rightMargin = -in;
        }
        lp.topMargin = top;
        c.v.addView(child, lp);
        c.lastRing = ring;
    }

    /** A horizontal row of focusable controls with a designed gap between them (add the row to a Col with ring = true). */
    LinearLayout controls(float gap, View... views) {
        LinearLayout r = hrow();
        for (View v : views) {
            if (v == null) continue;
            ViewGroup.LayoutParams p = v.getLayoutParams();
            LinearLayout.LayoutParams lp = p instanceof LinearLayout.LayoutParams ? (LinearLayout.LayoutParams) p
                    : new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            if (r.getChildCount() > 0) lp.leftMargin = px(gap) - 2 * in;
            r.addView(v, lp);
        }
        return r;
    }

    /**
     * controls(), except upright on a phone: there the buttons wrap onto a second line when the row is too wide for
     * the page (a TV's row of four buttons is wider than a phone held upright).
     */
    ViewGroup buttons(float gap, View... views) {
        if (!Look.narrow(a)) return controls(gap, views);
        FlowRow r = new FlowRow(a, px(gap) - 2 * in, px(gap) - 2 * in);
        for (View v : views) {
            if (v == null) continue;
            ViewGroup.LayoutParams p = v.getLayoutParams();
            r.addView(v, p instanceof LinearLayout.LayoutParams ? p
                    : new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        }
        return r;
    }

    /**
     * Equal columns of focusable rows (the boards' grids of toggles). Upright on a phone: one column (a screen that
     * turns lays its page out again for its new form, so the grid follows).
     */
    LinearLayout grid(float gap, int columns, View... views) {
        return grid(gap, columns, 1, views);
    }

    /** grid(), with its own number of columns upright on a phone (the four seat cards: two by two). */
    LinearLayout grid(float gap, int columns, int narrowColumns, View... views) {
        if (Look.narrow(a)) columns = narrowColumns;
        LinearLayout out = new LinearLayout(a);
        out.setOrientation(LinearLayout.VERTICAL);
        out.setClipChildren(false);
        out.setClipToPadding(false);
        LinearLayout row = null;
        int n = 0;
        for (View v : views) {
            if (v == null) continue;
            if (n % columns == 0) {
                row = hrow();
                row.setGravity(Gravity.TOP);
                LinearLayout.LayoutParams rl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                if (n > 0) rl.topMargin = px(gap) - 2 * in;
                out.addView(row, rl);
            }
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1);
            if (n % columns > 0) lp.leftMargin = px(gap) - 2 * in;
            row.addView(v, lp);
            n++;
        }
        // an unfinished last row keeps the column widths
        while (row != null && n % columns != 0) {
            View pad = new View(a);
            // MATCH_PARENT like the cards: a fixed-height filler would set the row's height (1 px) and squash them
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1);
            lp.leftMargin = px(gap) - 2 * in;
            row.addView(pad, lp);
            n++;
        }
        return out;
    }

    LinearLayout hrow() {
        LinearLayout r = new LinearLayout(a);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setClipChildren(false);
        r.setClipToPadding(false);
        return r;
    }

    LinearLayout vcol() {
        LinearLayout c = new LinearLayout(a);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setClipChildren(false);
        c.setClipToPadding(false);
        return c;
    }

    static LinearLayout.LayoutParams weight() {
        return new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
    }

    // ---- surfaces ------------------------------------------------------------------------------------------

    /** A card (.card2): CARD, radius 24. click != null: focusable, with the ring around it (add with ring = true). */
    LinearLayout card(float padV, float padH, Runnable click) {
        LinearLayout c = new LinearLayout(a);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setClipChildren(false);
        c.setClipToPadding(false);
        if (click != null) {
            c.setBackground(Look.control(a, ui.round(Look.CARD, 24), 24));
            Look.noShadow(c);
            c.setPadding(px(padH) + in, px(padV) + in, px(padH) + in, px(padV) + in);
            ui.clickable(c, click);
            ui.lift(c);
        } else {
            c.setBackground(ui.round(Look.CARD, 24));
            c.setPadding(px(padH), px(padV), px(padH), px(padV));
        }
        return c;
    }

    /** A card with a hairline round it, not focusable (Reset's red line, a seat's panel). */
    LinearLayout lined(float padV, float padH, int line) {
        LinearLayout c = card(padV, padH, null);
        GradientDrawable g = ui.round(Look.CARD, 24);
        g.setStroke(Math.max(1, px(1)), line);
        c.setBackground(g);
        return c;
    }

    /**
     * A card's words, then its control (a focusable button; null: none yet): in a line sideways, the words taking the
     * room and the control at the card's right end; one under the other upright, where there is no room beside them.
     */
    void lineUp(LinearLayout card, View words, View control, float beside, float under) {
        boolean n = Look.narrow(a);
        card.setOrientation(n ? LinearLayout.VERTICAL : LinearLayout.HORIZONTAL);
        card.setGravity(n ? Gravity.START : Gravity.CENTER_VERTICAL);
        card.addView(words, n ? LibraryUi.wrap() : weight());
        if (control == null) return;
        LinearLayout.LayoutParams l = follows(control, beside, under);
        if (!n) l.rightMargin = -in;
        card.addView(control, l);
    }

    /** Where a focusable control that follows its words sits: `beside` them sideways, `under` them upright. */
    LinearLayout.LayoutParams follows(View control, float beside, float under) {
        ViewGroup.LayoutParams p = control.getLayoutParams();
        LinearLayout.LayoutParams l = p instanceof LinearLayout.LayoutParams ? (LinearLayout.LayoutParams) p : LibraryUi.wrap();
        if (Look.narrow(a)) { l.leftMargin = -in; l.topMargin = px(under) - in; }
        else l.leftMargin = px(beside);
        return l;
    }

    /** A row of buttons under the rest of a panel. */
    void buttonsUnder(LinearLayout panel, View... buttons) {
        LinearLayout acts = controls(12, buttons);
        LinearLayout.LayoutParams l = LibraryUi.wrap();
        l.topMargin = px(16) - in;
        l.leftMargin = -in;
        panel.addView(acts, l);
    }

    /** A card with a coloured stripe down its left edge (update ready, "when you press Save"). */
    Drawable striped(int stripe, float stripeW, float radius) {
        GradientDrawable edge = ui.round(stripe, radius);
        GradientDrawable body = ui.round(Look.CARD, radius);
        LayerDrawable l = new LayerDrawable(new Drawable[]{edge, body});
        l.setLayerInset(1, px(stripeW), 0, 0, 0);
        return l;
    }

    /** The 96 px rounded tile with a big lavender icon (server, stream player, website cards). */
    View iconTile(Icons.Icon icon, float size, float iconSize) {
        FrameLayout f = new FrameLayout(a);
        f.setBackground(ui.round(Look.RAISED, 24));
        ImageView iv = new ImageView(a);
        iv.setImageDrawable(Icons.draw(icon, Look.LAVENDER));
        f.addView(iv, new FrameLayout.LayoutParams(px(iconSize), px(iconSize), Gravity.CENTER));
        f.setLayoutParams(new LinearLayout.LayoutParams(px(size), px(size)));
        return f;
    }

    /** A card that opens something (no server yet, the website): the icon tile, a title and its line, a chevron. */
    LinearLayout opensCard(Icons.Icon icon, String title, float tSize, String sub, float sSize, float subTop, Runnable click) {
        LinearLayout c = card(28, 30, click);
        c.setOrientation(LinearLayout.HORIZONTAL);
        c.setGravity(Gravity.CENTER_VERTICAL);
        c.addView(iconTile(icon, 96, 48));
        LinearLayout.LayoutParams tl = weight();
        tl.leftMargin = px(28);
        c.addView(titled(title, tSize, sub, sSize, subTop), tl);
        ImageView chev = ui.iconView(Icons.I.CHEV, Look.MUTED, 32);
        ((LinearLayout.LayoutParams) chev.getLayoutParams()).leftMargin = px(16);
        c.addView(chev);
        return c;
    }

    TextView title(String s, float size) {
        return ui.text(s, size, Look.TEXT, 700);
    }

    TextView sub(String s, float size) {
        TextView t = ui.text(s, size, Look.MUTED, 400);
        Look.lineHeight(t, 1.4f);
        return t;
    }

    /** Title + sub-line block (sub may be null). */
    LinearLayout titled(String t, float tSize, String s, float sSize, float subTop) {
        LinearLayout c = vcol();
        c.addView(title(t, tSize));
        if (s != null && !s.isEmpty()) {
            TextView st = sub(s, sSize);
            LinearLayout.LayoutParams l = LibraryUi.wrap();
            l.topMargin = px(subTop);
            c.addView(st, l);
        }
        return c;
    }

    /**
     * A plain card: title and sub-line on the left, a control (seg, button) at the right. Upright on a phone there is
     * no room beside the text: the control goes under it (stackCard), and slides sideways when it is wider than the page.
     */
    LinearLayout sideCard(String t, String s, View control) {
        if (Look.narrow(a)) return stackCard(t, s, control, true);
        LinearLayout card = card(28, 30, null);
        card.setOrientation(LinearLayout.HORIZONTAL);
        card.setGravity(Gravity.CENTER_VERTICAL);
        card.addView(titled(t, 24, s, 18, 4), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        if (control != null) {
            LinearLayout.LayoutParams l = LibraryUi.wrap();
            l.leftMargin = px(24);
            card.addView(control, l);
        }
        return card;
    }

    /** A plain card: title and sub-line, the control under them (Home & library's cards). */
    LinearLayout stackCard(String t, String s, View control) { return stackCard(t, s, control, false); }

    private LinearLayout stackCard(String t, String s, View control, boolean slide) {
        LinearLayout card = card(22, 26, null);
        card.addView(titled(t, 22, s, 17, 4));
        if (control != null) {
            LinearLayout.LayoutParams l = LibraryUi.wrap();
            l.topMargin = px(14) - in;
            l.leftMargin = -in;
            if (Look.narrow(a)) {
                // upright: a choice pill as wide as the card when its options fit (easy to hit), else it slides sideways
                if (ui.fill(control, px(Look.dw(a) - 2 * Look.edge(a) - 2 * 26) + 2 * in)) {
                    l.width = ViewGroup.LayoutParams.MATCH_PARENT;
                    l.rightMargin = -in;
                } else if (slide) control = sliding(control);
            }
            card.addView(control, l);
        }
        return card;
    }

    /** A control in a strip that slides sideways when it is wider than the card (a seg of long options, upright). */
    private View sliding(View control) {
        android.widget.HorizontalScrollView hs = new android.widget.HorizontalScrollView(a);
        hs.setHorizontalScrollBarEnabled(false);
        hs.setOverScrollMode(View.OVER_SCROLL_NEVER);
        hs.setClipChildren(false);
        hs.addView(control, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return hs;
    }

    // ---- rows ----------------------------------------------------------------------------------------------

    private LinearLayout rowBase(float h, float padL, float padR, float radius, int fill) {
        LinearLayout r = hrow();
        r.setBackground(Look.control(a, ui.round(fill, radius), radius));
        Look.noShadow(r);
        r.setPadding(px(padL) + in, 0, px(padR) + in, 0);
        r.setMinimumHeight(px(h) + 2 * in);
        return r;
    }

    private LinearLayout labels(String label, float size, int weight, String sub, float subSize) {
        LinearLayout c = vcol();
        TextView l = ui.text(label, size, Look.TEXT, weight);
        c.addView(l);
        if (sub != null && !sub.isEmpty()) {
            TextView s = ui.text(sub, subSize, Look.MUTED, 400);
            LinearLayout.LayoutParams sl = LibraryUi.wrap();
            sl.topMargin = px(3);
            c.addView(s, sl);
        }
        return c;
    }

    /** A row with the switch and its On / Off at the right: an icon (may be null), label (+ sub-line). */
    private LinearLayout switchRow(Icons.Icon icon, String label, String sub, float h, View sw, boolean oneLine) {
        LinearLayout r = rowBase(h, 20, 20, 16, Look.CARD);
        if (icon != null) r.addView(ui.iconView(icon, Look.DIM, 22));
        LinearLayout words = labels(label, 21, 500, sub, 17);
        if (oneLine) {
            TextView t = (TextView) words.getChildAt(0);
            t.setSingleLine(true);
            t.setEllipsize(TextUtils.TruncateAt.END);
        }
        LinearLayout.LayoutParams wl = weight();
        if (icon != null) wl.leftMargin = px(16);
        r.addView(words, wl);
        LinearLayout.LayoutParams sl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, px(34));
        sl.leftMargin = px(16);
        r.addView(sw, sl);
        return r;
    }

    private static void flip(LibraryUi.OnOff sw, Ui.ToggleListener l) {
        boolean now = !sw.isOn();
        sw.show(now, true);
        if (l != null) l.onToggle(now);
    }

    /** A toggle row (.tog): label (+ sub-line), the switch with On / Off at the right; OK flips it, then tells l. */
    LinearLayout tog(String label, String sub, boolean on, float h, final Ui.ToggleListener l) {
        final LibraryUi.OnOff sw = (LibraryUi.OnOff) ui.onOff("On", "Off", on);
        LinearLayout r = switchRow(null, label, sub, h, sw, false);
        ui.clickable(r, () -> flip(sw, l));
        ui.lift(r);
        return r;
    }

    /**
     * A toggle row's look whose OK opens something instead of flipping it (a dialog that sets it: Background music,
     * a row of Home), its name on one line.
     */
    LinearLayout switchLink(Icons.Icon icon, String label, String sub, boolean on, float h, Runnable click) {
        LinearLayout r = switchRow(icon, label, sub, h, ui.onOff("On", "Off", on), true);
        ui.clickable(r, click);
        ui.lift(r);
        return r;
    }

    /** The switch on its own, as an option row's control (Rumble): focusable, OK flips it, then tells l. */
    View switchButton(boolean on, final Ui.ToggleListener l) {
        FrameLayout f = new FrameLayout(a);
        f.setBackground(Look.control(a, ui.round(0, 22), 22));
        Look.noShadow(f);
        f.setPadding(px(10) + in, px(6) + in, px(10) + in, px(6) + in);
        final LibraryUi.OnOff sw = (LibraryUi.OnOff) ui.onOff("On", "Off", on);
        f.addView(sw, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, px(34)));
        ui.clickable(f, () -> flip(sw, l));
        ui.lift(f);
        return f;
    }

    /** A row nothing here changes (Home's "always first" rows): outlined, muted, with its rule at the right. */
    LinearLayout fixedRow(Icons.Icon icon, String label, String value, float h) {
        LinearLayout r = hrow();
        GradientDrawable b = ui.round(0, 16);
        b.setStroke(Math.max(1, px(1)), Look.RAISED);
        r.setBackground(b);
        r.setPadding(px(20), 0, px(20), 0);
        r.setMinimumHeight(px(h));
        r.addView(ui.iconView(icon, Look.MUTED, 22));
        TextView t = ui.text(label, 21, Look.MUTED, 500);
        t.setSingleLine(true);
        t.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams tl = weight();
        tl.leftMargin = px(16);
        r.addView(t, tl);
        r.addView(ui.text(value, 17, Look.DIM, 400));
        return r;
    }

    /**
     * A setting with a few choices (a seg): a plain card with its title and sub-line, the choices beside them (under
     * them upright). The choices are keyed "key_0", "key_1"...; pick hears the one chosen.
     */
    LinearLayout choice(String key, String title, String sub, String[] names, int at, Ui.ChoiceListener pick) {
        return sideCard(title, sub, choices(key, names, at, pick));
    }

    /** choice(), with the choices always under the words (Home & library's narrow cards). */
    LinearLayout choiceUnder(String key, String title, String sub, String[] names, int at, Ui.ChoiceListener pick) {
        return stackCard(title, sub, choices(key, names, at, pick));
    }

    private LinearLayout choices(String key, String[] names, int at, Ui.ChoiceListener pick) {
        LinearLayout seg = ui.seg(names, at, pick);
        keySeg(key, seg);
        return seg;
    }

    /** A row that opens something: label (+ sub-line), a value and a chevron at the right. */
    LinearLayout link(String label, String sub, CharSequence value, float h, Runnable click) {
        LinearLayout r = rowBase(h, 20, 20, 16, Look.CARD);
        r.addView(labels(label, 21, 500, sub, 17), weight());
        if (value != null) {
            TextView v = ui.text("", 19, Look.MUTED, 700); // the board's value: 19 / 700
            v.setText(value);
            v.setSingleLine(true);
            LinearLayout.LayoutParams vl = LibraryUi.wrap();
            vl.leftMargin = px(16);
            r.addView(v, vl);
        }
        ImageView chev = ui.iconView(Icons.I.CHEV, Look.MUTED, 22);
        LinearLayout.LayoutParams cl = new LinearLayout.LayoutParams(px(22), px(22));
        cl.leftMargin = px(10);
        r.addView(chev, cl);
        ui.clickable(r, click);
        ui.lift(r);
        return r;
    }

    /** An option row inside a card (.orow): darker, label 21/700 (+ sub 16), a control at the right. */
    LinearLayout orow(String label, String sub, View control) {
        LinearLayout r = hrow();
        r.setBackground(ui.round(Look.OROW, 18));
        r.setPadding(px(22), 0, px(12), 0);
        r.setMinimumHeight(px(76));
        r.addView(labels(label, 21, 700, sub, 16), weight());
        if (control != null) {
            LinearLayout.LayoutParams l = LibraryUi.wrap();
            l.leftMargin = px(16);
            r.addView(control, l);
        }
        return r;
    }

    /** "label  value  meta" (the server card's details): key 14 caps lavender, value 19, meta 17 dim. */
    LinearLayout detail(String key, String value, String meta, int valueColor) {
        if (Look.narrow(a)) return detailStacked(key, value, meta, valueColor);
        LinearLayout r = hrow();
        r.setGravity(Gravity.CENTER_VERTICAL);
        TextView k = ui.text(key, 14, Look.LAVENDER, 700);
        Look.caps(k, .14f);
        r.addView(k, new LinearLayout.LayoutParams(px(96), ViewGroup.LayoutParams.WRAP_CONTENT));
        TextView v = ui.text(value, 19, valueColor, 400);
        v.setSingleLine(true);
        v.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams vl = LibraryUi.wrap();
        vl.leftMargin = px(16);
        r.addView(v, vl);
        if (meta != null && !meta.isEmpty()) {
            TextView m = ui.text(meta, 17, Look.DIM, 400);
            m.setSingleLine(true);
            m.setEllipsize(TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams ml = LibraryUi.wrap();
            ml.leftMargin = px(16);
            r.addView(m, ml);
        }
        return r;
    }

    /** detail() upright on a phone: the label over the value, the meta under it in full (no room for one line). */
    private LinearLayout detailStacked(String key, String value, String meta, int valueColor) {
        LinearLayout r = vcol();
        TextView k = ui.text(key, 14, Look.LAVENDER, 700);
        Look.caps(k, .14f);
        r.addView(k);
        TextView v = ui.text(value, 19, valueColor, 400);
        v.setSingleLine(true);
        v.setEllipsize(TextUtils.TruncateAt.MIDDLE); // an address: both its ends matter
        LinearLayout.LayoutParams vl = LibraryUi.wrap();
        vl.topMargin = px(2);
        r.addView(v, vl);
        if (meta != null && !meta.isEmpty()) {
            TextView m = ui.text(meta, 17, Look.DIM, 400);
            Look.lineHeight(m, 1.3f);
            r.addView(m, LibraryUi.wrap());
        }
        return r;
    }

    // ---- the accent colours --------------------------------------------------------------------------------

    /**
     * The accent colours (Settings › Home & library, the first run's Make it yours): one focusable circle each, `size`
     * design px across, keyed key_0, key_1...; the chosen one is ringed in white with a clear gap (what is behind). pick
     * hears the one picked: the caller saves it and builds its screen again, so the new accent shows on everything.
     * swatchesAt lays the row out again (a turn: another size, or spread across the card).
     */
    LinearLayout swatches(String key, float size, final IntConsumer pick) {
        LinearLayout row = hrow();
        for (int i = 0; i < UiPrefs.ACCENT_COLORS.length; i++) {
            final int idx = i;
            View sw = new View(a);
            sw.setTag(idx);
            sw.setContentDescription(UiPrefs.ACCENT_NAMES[i]);
            Look.noShadow(sw);
            ui.clickable(sw, () -> { if (pick != null) pick.accept(idx); });
            ui.lift(sw);
            row.addView(key(key + "_" + i, sw));
        }
        swatchesAt(row, size, false);
        return row;
    }

    /**
     * The circles of swatches() at `size` design px: 14 apart, or (spread) shared out across the row, which the caller
     * then makes as wide as its card.
     */
    void swatchesAt(LinearLayout row, float size, boolean spread) { swatchesAt(row, size, spread, Look.CARD); }

    /** The same, with behind: the colour under the row while one of them has the focus (the focus ring's gap). */
    void swatchesAt(LinearLayout row, float size, boolean spread, int behind) {
        java.util.List<View> circles = new java.util.ArrayList<>();
        for (int i = 0; i < row.getChildCount(); i++) if (row.getChildAt(i).getTag() instanceof Integer) circles.add(row.getChildAt(i));
        row.removeAllViews();
        int on = UiPrefs.accent(a), face = px(size + 12), cell = face + 2 * in;
        for (int i = 0; i < circles.size(); i++) {
            View sw = circles.get(i);
            int c = (Integer) sw.getTag();
            Drawable colour = Look.oval(UiPrefs.ACCENT_COLORS[c]);
            LayerDrawable l;
            if (c == on) { // a white ring, a clear gap (whatever is behind shows), then the colour
                android.graphics.drawable.GradientDrawable ring = Look.oval(0);
                ring.setStroke(px(3), Look.TEXT);
                l = new LayerDrawable(new Drawable[]{ring, colour});
                l.setLayerInset(1, px(6), px(6), px(6), px(6));
            } else {
                l = new LayerDrawable(new Drawable[]{colour});
                l.setLayerInset(0, px(6), px(6), px(6), px(6));
            }
            sw.setBackground(Look.control(a, l, (size + 12) / 2f, behind, px(3), px(4)));
            if (i > 0 && spread) {
                row.addView(new View(a), new LinearLayout.LayoutParams(0, 1, 1));
            }
            LinearLayout.LayoutParams sl = new LinearLayout.LayoutParams(cell, cell);
            if (i > 0 && !spread) sl.leftMargin = px(2) - 2 * in; // the colours 14 apart
            row.addView(sw, sl);
        }
    }

    /** A small round dot. */
    View dot(int color, float size) {
        View d = new View(a);
        d.setBackground(Look.oval(color));
        LinearLayout.LayoutParams l = new LinearLayout.LayoutParams(px(size), px(size));
        l.gravity = Gravity.CENTER_VERTICAL;
        d.setLayoutParams(l);
        return d;
    }

    /** A bar (picture cache, battery): track + fill at `part` (0..1). */
    View bar(float w, float h, int track, int fill, float part) {
        FrameLayout f = new FrameLayout(a);
        f.setBackground(ui.round(track, h / 2));
        f.setClipToOutline(true);
        f.setOutlineProvider(ui.outline(h / 2));
        View b = new View(a);
        b.setBackground(ui.round(fill, 0));
        f.addView(b, new FrameLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT));
        f.setTag(b);
        f.setLayoutParams(new LinearLayout.LayoutParams(w <= 0 ? ViewGroup.LayoutParams.MATCH_PARENT : px(w), px(h)));
        setBar(f, part);
        return f;
    }

    static void setBar(final View bar, final float part) {
        if (!(bar.getTag() instanceof View)) return;
        final View b = (View) bar.getTag();
        bar.post(() -> {
            ViewGroup.LayoutParams p = b.getLayoutParams();
            p.width = Math.round(bar.getWidth() * Math.max(0, Math.min(1, part)));
            b.setLayoutParams(p);
        });
    }

    // ---- scrolling -----------------------------------------------------------------------------------------

    /**
     * A scroll view that doesn't jump to a newly focused view by itself: the screen animates it into the band the
     * boards keep focus in (Look.scrollIntoView), so the two never fight.
     */
    static final class Scroll extends ScrollView {
        Scroll(Context c) {
            super(c);
            setVerticalScrollBarEnabled(false);
            setOverScrollMode(OVER_SCROLL_NEVER);
            setFadingEdgeLength(0);
            setClipToPadding(false);
            setClipChildren(false);
        }

        @Override protected int computeScrollDeltaToGetChildRectOnScreen(android.graphics.Rect rect) { return 0; }
    }

    /** Keeps the focused view of `sv` in view, the boards' way. */
    static void follow(final Activity a, final View sv) {
        sv.getViewTreeObserver().addOnGlobalFocusChangeListener((old, now) -> {
            if (now == null) return;
            for (View p = now; p != null; p = p.getParent() instanceof View ? (View) p.getParent() : null) {
                if (p == sv) { Look.scrollIntoView(sv, now); return; }
            }
        });
    }

    static boolean inside(View v, View parent) {
        for (View p = v; p != null; p = p.getParent() instanceof View ? (View) p.getParent() : null) if (p == parent) return true;
        return false;
    }

    // ---- words the Settings screens share (their checks run on Work.SOON: never behind the library's slow RomM
    // queries on Work.NET, which can take minutes) ----------------------------------------------------------------

    static String time(Context c, long when) {
        return android.text.format.DateFormat.getTimeFormat(c).format(new java.util.Date(when));
    }

    static String count(int n) {
        return String.format(java.util.Locale.US, "%,d", n);
    }
}
