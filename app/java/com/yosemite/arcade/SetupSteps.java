package com.yosemite.arcade;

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
 * The first run's step header (design/first-run-build.md §1): Server · Sign in · Check · Make it yours. One per screen,
 * used by StartActivity (step 1), SignInActivity in the first run (step 2) and WelcomeActivity (steps 3 and 4); the Tour
 * has none.
 * <ul>
 * <li>Wide (a TV always): the app's mark and name on the left, the stepper on the right. A finished step is a green
 *     tick with its answer (the server, the person, "Checked") in place of its name; the step showing is white; the
 *     ones to come are rings. The caller puts it at Look.safeX / safeY from the page's edges.</li>
 * <li>Upright on a phone: four bars and "Step n of 4 · ..." under them. The caller puts it Look.edge from the sides.</li>
 * </ul>
 * In the hand both forms are built and a turn only shows the other (arrange, rule 16).
 */
final class SetupSteps {

    static final int SERVER = 1, SIGN_IN = 2, CHECK = 3, YOURS = 4;

    private static final int STEPS = 4;

    private final TvActivity a;
    private final LibraryUi ui;
    /** The answer each finished step shows (index 1..4; null: the step's own name, in green). */
    private final String[] answers = new String[STEPS + 1];
    private int current;
    /** The header last built (null before bar()): its wide and upright forms, each null where not built. */
    private View wide, narrow;
    private View logo;
    private final TextView[] labels = new TextView[STEPS + 1];

    SetupSteps(TvActivity a, LibraryUi ui) {
        this.a = a;
        this.ui = ui;
    }

    /** The step's name in the stepper (wide) and in the upright line. */
    private static String label(int step, boolean upright) {
        switch (step) {
            case SERVER: return "Server";
            case SIGN_IN: return upright ? "Your account" : "Sign in";
            case CHECK: return "Check";
            default: return "Make it yours";
        }
    }

    /**
     * The header with step current showing; server and person are the answers of steps 1 and 2 (person may be null:
     * answer() brings it later). Step 3's answer is "Checked" once it is behind.
     */
    View bar(int current, String server, String person) {
        this.current = current;
        if (server != null) answers[SERVER] = server;
        if (person != null) answers[SIGN_IN] = person;
        answers[CHECK] = "Checked";
        java.util.Arrays.fill(labels, null);
        FrameLayout box = new FrameLayout(a);
        box.setClipChildren(false);
        box.setClipToPadding(false);
        boolean was = ui.floors(false); // the wide header is the same whichever way the phone was held when it was made
        try { wide = wideBar(); } finally { ui.floors(was); }
        box.addView(wide, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        narrow = null;
        if (Device.touch(a)) {
            narrow = narrowBar();
            box.addView(narrow, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        }
        arrange();
        return box;
    }

    /** The form the page is in now: only that header shows (a TV has only the wide one). */
    void arrange() {
        boolean n = narrow != null && Look.narrow(a);
        if (wide != null) wide.setVisibility(n ? View.GONE : View.VISIBLE);
        if (narrow != null) narrow.setVisibility(n ? View.VISIBLE : View.GONE);
    }

    /** A step's answer came later ("Sam" once RomM said who signed in): shown at once if that step is behind. */
    void answer(int step, String value) {
        if (step < 1 || step > STEPS || value == null || value.isEmpty()) return;
        answers[step] = value;
        if (step < current && labels[step] != null) labels[step].setText(value);
    }

    /** The accent changed: the mark's tile takes the new colours (read from Look, rule 13). */
    void restyle() {
        if (logo != null) logo.setBackground(logoFace());
    }

    // ---- wide: the mark, the name, the stepper ----------------------------------------------------------------------

    private GradientDrawable logoFace() {
        GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                new int[]{Look.PRIMARY_A, Look.PRIMARY_B, Look.PRIMARY_C});
        g.setCornerRadius(ui.px(16));
        return g;
    }

    private View wideBar() {
        LinearLayout row = new LinearLayout(a);
        row.setGravity(Gravity.CENTER_VERTICAL);
        FrameLayout tile = new FrameLayout(a);
        tile.setBackground(logoFace());
        logo = tile;
        tile.addView(ui.iconView(Icons.I.PAD, Look.WHITE, 32),
                new FrameLayout.LayoutParams(ui.px(32), ui.px(32), Gravity.CENTER));
        row.addView(tile, new LinearLayout.LayoutParams(ui.px(56), ui.px(56)));
        TextView name = ui.text("Yosemite Arcade", 26, Look.TEXT, 700);
        name.setSingleLine(true);
        LinearLayout.LayoutParams nl = LibraryUi.wrap();
        nl.leftMargin = ui.px(18);
        row.addView(name, nl);
        row.addView(new View(a), new LinearLayout.LayoutParams(0, 1, 1));
        for (int s = 1; s <= STEPS; s++) {
            if (s > 1) {
                View line = new View(a);
                line.setBackgroundColor(s - 1 < current ? Look.GREEN : Look.RAISED);
                LinearLayout.LayoutParams ll = new LinearLayout.LayoutParams(ui.px(36), Math.max(1, ui.px(2)));
                ll.leftMargin = ll.rightMargin = ui.px(10);
                row.addView(line, ll);
            }
            row.addView(stepCircle(s), new LinearLayout.LayoutParams(ui.px(30), ui.px(30)));
            boolean done = s < current, now = s == current;
            String text = done && answers[s] != null ? answers[s] : label(s, false);
            TextView l = ui.text(text, 18, done ? Look.GREEN : now ? Look.TEXT : Look.MUTED, done || now ? 700 : 400);
            l.setSingleLine(true);
            l.setEllipsize(TextUtils.TruncateAt.END);
            l.setMaxWidth(ui.px(240)); // (a long server name stays on the line)
            LinearLayout.LayoutParams tl = LibraryUi.wrap();
            tl.leftMargin = ui.px(10);
            row.addView(l, tl);
            labels[s] = l;
        }
        return row;
    }

    /** A step's 30 px circle: a green tick (finished), white with its number (showing), a ring (to come). */
    private View stepCircle(int s) {
        if (s < current) {
            FrameLayout c = new FrameLayout(a);
            c.setBackground(Look.oval(Look.GREEN));
            c.addView(ui.iconView(Icons.I.CHECK, Look.GREEN_TEXT, 16), new FrameLayout.LayoutParams(ui.px(16), ui.px(16), Gravity.CENTER));
            return c;
        }
        boolean now = s == current;
        TextView n = ui.text(String.valueOf(s), 16, now ? Look.PAGE : Look.MUTED, 700);
        n.setGravity(Gravity.CENTER);
        if (now) n.setBackground(Look.oval(Look.TEXT));
        else {
            GradientDrawable ring = Look.oval(0);
            ring.setStroke(Math.max(1, ui.px(2)), Look.KEY);
            n.setBackground(ring);
        }
        return n;
    }

    // ---- upright: four bars and a line -------------------------------------------------------------------------------

    private View narrowBar() {
        LinearLayout col = new LinearLayout(a);
        col.setOrientation(LinearLayout.VERTICAL);
        LinearLayout bars = new LinearLayout(a);
        for (int s = 1; s <= STEPS; s++) {
            View b = new View(a);
            b.setBackground(ui.round(s < current ? Look.GREEN : s == current ? Look.TEXT : Look.RAISED, 4));
            LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(0, ui.px(8), 1);
            if (s > 1) bl.leftMargin = ui.px(12);
            bars.addView(b, bl);
        }
        col.addView(bars, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        int shown = Math.max(1, Math.min(STEPS, current));
        TextView line = ui.text("Step " + shown + " of " + STEPS + " · " + label(shown, true), 28, Look.MUTED, 400);
        col.addView(line, ToolsUi.top(ui.px(12)));
        return col;
    }

    // ---- the buttons at the foot of a step ---------------------------------------------------------------------------

    /**
     * A step's buttons for a page that is a FrameLayout: upright on a phone the purple one across the foot (96 high,
     * Look.edge from the sides, 56 from the bottom) with the quiet one (a text button, 80 high) under it; otherwise a
     * row at the bottom right, the quiet one first. quiet may be null. arrangePinned places it again after a turn.
     */
    static View pinned(TvActivity a, LibraryUi ui, View primary, View quiet) {
        LinearLayout box = new LinearLayout(a);
        box.setClipChildren(false);
        box.setClipToPadding(false);
        box.setTag(new View[]{primary, quiet});
        arrangePinned(a, ui, box);
        return box;
    }

    /** The buttons pinned() made, laid out for the form the page is in now. */
    static void arrangePinned(TvActivity a, LibraryUi ui, View pinned) {
        if (!(pinned instanceof LinearLayout) || !(pinned.getTag() instanceof View[])) return;
        LinearLayout box = (LinearLayout) pinned;
        View[] two = (View[]) pinned.getTag();
        View primary = two[0], quiet = two[1];
        box.removeAllViews();
        int in = ui.inset();
        if (Look.narrow(a)) {
            box.setOrientation(LinearLayout.VERTICAL);
            box.setGravity(Gravity.CENTER_HORIZONTAL);
            LinearLayout.LayoutParams pl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ui.px(96) + 2 * in);
            pl.leftMargin = pl.rightMargin = -in;
            box.addView(primary, pl);
            if (quiet != null) {
                LinearLayout.LayoutParams ql = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ui.px(Look.HAND_N) + 2 * in);
                ql.leftMargin = ql.rightMargin = -in;
                box.addView(quiet, ql);
            }
            int edge = ui.px(Look.edge(a));
            FrameLayout.LayoutParams bl = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM);
            bl.leftMargin = bl.rightMargin = edge;
            bl.bottomMargin = ui.px(56) - in;
            box.setLayoutParams(bl);
        } else {
            box.setOrientation(LinearLayout.HORIZONTAL);
            box.setGravity(Gravity.CENTER_VERTICAL);
            // fixed heights (the purple 76, the quiet text button 62, as built sideways): an upright pass before set 96 / 80
            if (quiet != null) {
                LinearLayout.LayoutParams ql = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ui.px(62) + 2 * in);
                ql.rightMargin = ui.px(18) - 2 * in;
                box.addView(quiet, ql);
            }
            box.addView(primary, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ui.px(76) + 2 * in));
            FrameLayout.LayoutParams bl = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM | Gravity.END);
            bl.rightMargin = ui.px(Look.safeX(a, 96)) - in;
            bl.bottomMargin = ui.px(Look.safeY(a, 40)) - in;
            box.setLayoutParams(bl);
        }
    }
}
