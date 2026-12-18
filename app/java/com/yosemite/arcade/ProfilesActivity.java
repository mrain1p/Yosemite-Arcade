package com.yosemite.arcade;

import android.content.Intent;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.List;

/**
 * "Who's playing?": the people who use this TV, each with their own RomM account, and "+" to add someone (they
 * sign in once, the normal way). Asked when the app starts while two or more people are here; also from the
 * library's top bar (the face next to Settings) and Settings > Server & sign-in.
 */
public class ProfilesActivity extends TvActivity {
    /** Opened as the app starts: Back keeps the person from last time. */
    static final String EXTRA_AT_START = "atStart";
    private static final int REQ_ADD = 41;

    private LibraryUi ui;
    private FrameLayout root;
    private boolean atStart;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        ui = new LibraryUi(this);
        atStart = getIntent().getBooleanExtra(EXTRA_AT_START, false);
        root = new FrameLayout(this);
        root.setBackgroundColor(LibraryUi.BG);
        setContentView(root);
        build();
    }

    /** Turns with the phone: upright, the people sit two to a line. */
    @Override
    public boolean turns() { return true; }

    /**
     * The phone turned (or a Fold opened or closed): the page is made again for its new width. It only shows the
     * people kept on this phone (Profiles.list): nothing is typed here and nothing is asked of the server.
     */
    @Override
    protected void onResize(int form, boolean newForm) {
        if (newForm || Look.narrow(this)) build();
    }

    /** Made again (a person was removed from a dialog: ProfilePin's Forgot PIN). */
    void rebuild() { if (Ui.alive(this)) build(); }

    private void build() {
        root.removeAllViews();
        Store.Server s = new Store(this).active();
        List<Profiles.Profile> people = Profiles.list(this);
        Profiles.Profile now = Profiles.active(this);
        boolean narrow = Look.narrow(this); // upright on a phone: a grid of two, smaller circles
        int edge = ui.px(Look.edge(this)), page = ui.px(Look.dw(this) - 2 * Look.edge(this));

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setGravity(Gravity.CENTER_HORIZONTAL);
        col.setClipChildren(false);
        col.setClipToPadding(false);
        if (narrow) col.setPadding(edge, ui.px(48), edge, ui.px(48));

        TextView eyebrow = ui.eyebrow((s == null ? "RomM" : s.displayName()) + " · Yosemite Arcade");
        eyebrow.setGravity(Gravity.CENTER);
        col.addView(eyebrow, LibraryUi.wrap());
        TextView h = ui.line("Who's playing?", narrow ? 48 : 64, LibraryUi.TEXT, true);
        h.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams hl = LibraryUi.wrap();
        hl.topMargin = ui.px(14);
        col.addView(h, hl);

        // sideways (and on a TV): one row that scrolls across; upright: lines of two, "Add someone" the last cell
        ViewGroup row;
        if (narrow) {
            row = new FlowRow(this, 0, ui.px(8));
            row.setPadding(0, ui.px(32), 0, ui.px(32));
        } else {
            LinearLayout line = new LinearLayout(this);
            line.setGravity(Gravity.CENTER);
            line.setClipChildren(false);
            line.setClipToPadding(false);
            line.setPadding(ui.px(40), ui.px(40), ui.px(40), ui.px(40));
            row = line;
        }
        int cell = narrow ? page / 2 : 0, circle = narrow ? 160 : 200;
        View first = null;
        for (final Profiles.Profile p : people) {
            boolean isNow = now != null && now.id.equals(p.id);
            View tile = tile(ui.avatar(p.name, Profiles.colour(this, p), circle, circle * 88 / 200, 0), p.name,
                    isNow ? (Device.tv(this) ? "Using the TV now" : "Using " + Device.here(this) + " now") : p.pin != null ? "PIN" : "", cell,
                    () -> {
                        if (isNow) { finish(); return; }
                        if (Who.stillInGame(this, "switch to " + p.name)) return;
                        // their PIN, when they set one, after the party question (Cancel on the PIN leaves the party as it is)
                        partyFirst("Switching to " + p.name, "switch", () -> ProfilePin.ask(this, p, () -> Profiles.switchTo(this, p.id)));
                    });
            tile.setOnLongClickListener(v -> { remove(p); return true; });
            row.addView(tile);
            if (isNow || first == null) first = tile;
        }
        View add = tile(plus(circle), "Add someone", "signs in once", cell, this::add);
        row.addView(add);
        if (first == null) first = add;

        LinearLayout.LayoutParams rl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rl.topMargin = ui.px(narrow ? 20 : 36);
        if (narrow) col.addView(row, rl);
        else {
            HorizontalScrollView sv = new HorizontalScrollView(this);
            sv.setHorizontalScrollBarEnabled(false);
            sv.setClipChildren(false);
            sv.setClipToPadding(false);
            sv.setFillViewport(true);
            sv.addView(row, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));
            col.addView(sv, rl);
        }

        TextView note = ui.text("Each person uses their own RomM account: their games, saves and favorites. "
                + (Device.tv(this) ? "Controllers and picture settings belong to the TV." : "Controllers and picture settings belong to " + Device.here(this) + "."), 21, LibraryUi.MUTED, 400);
        note.setGravity(Gravity.CENTER);
        note.setMaxWidth(narrow ? page : ui.px(1100));
        LinearLayout.LayoutParams nl = LibraryUi.wrap();
        nl.topMargin = ui.px(12);
        col.addView(note, nl);

        FrameLayout content = new FrameLayout(this);
        content.setClipChildren(false);
        if (narrow) {
            // upright the people can run past the bottom: the page scrolls, centred while it fits
            android.widget.ScrollView sv = new android.widget.ScrollView(this);
            sv.setFillViewport(true);
            sv.setVerticalScrollBarEnabled(false);
            sv.setClipChildren(false);
            FrameLayout in = new FrameLayout(this);
            in.setClipChildren(false);
            in.addView(col, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));
            sv.addView(in, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            content.addView(sv, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        } else content.addView(col, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));
        String back = atStart && now != null ? "Keep " + now.name : "Back";
        ui.mountHints(root, content, "OK", "Choose", "Hold OK", "Remove from " + Device.here(this), "Back", back);
        final View focus = first;
        focus.post(focus::requestFocus);
    }

    /**
     * A person (or "+"): the circle, the name, a line under it; the focus ring goes round all of it. cell: upright,
     * the px of the page's half it fills (0: the 300 px tile of the row across).
     */
    private View tile(View circle, String name, String sub, int cell, Runnable click) {
        LinearLayout t = new LinearLayout(this);
        t.setOrientation(LinearLayout.VERTICAL);
        t.setGravity(Gravity.CENTER_HORIZONTAL);
        t.setPadding(ui.px(28), ui.px(28), ui.px(28), ui.px(22));
        t.setBackground(Look.control(this, ui.round(0, 32), 32));
        Look.noShadow(t);
        t.addView(circle);
        TextView n = ui.text(name, 30, LibraryUi.TEXT, 700);
        n.setSingleLine(true);
        n.setGravity(Gravity.CENTER);
        n.setMaxWidth(ui.px(260));
        n.setEllipsize(android.text.TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams nl = LibraryUi.wrap();
        nl.topMargin = ui.px(18);
        t.addView(n, nl);
        TextView sl = ui.text(sub, 19, sub.startsWith("Using") ? LibraryUi.GREEN : LibraryUi.MUTED, 600);
        sl.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams ll = LibraryUi.wrap();
        ll.topMargin = ui.px(4);
        t.addView(sl, ll);
        ui.clickable(t, click);
        ui.lift(t);
        int side = ui.px(12);
        LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(cell > 0 ? cell - 2 * side : ui.px(300), ViewGroup.LayoutParams.WRAP_CONTENT);
        tl.leftMargin = tl.rightMargin = side;
        t.setLayoutParams(tl);
        return t;
    }

    /** The "+" circle: dashed, like an empty seat. size: as a person's circle (200; 160 upright). */
    private View plus(int size) {
        TextView t = ui.text("+", size * 96 / 200, LibraryUi.MUTED, 400);
        t.setGravity(Gravity.CENTER);
        t.setIncludeFontPadding(false);
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.OVAL);
        g.setColor(Look.CARD);
        g.setStroke(ui.px(3), Look.FAINT, ui.px(10), ui.px(8));
        t.setBackground(g);
        t.setLayoutParams(new LinearLayout.LayoutParams(ui.px(size), ui.px(size)));
        return t;
    }

    private void add() { if (Who.stillInGame(this, "add someone")) return; partyFirst("Adding someone signs you out, which", "add someone", this::startAdd); }

    private void startAdd() {
        Profiles.startAdding(this);
        startActivityForResult(new Intent(this, SignInActivity.class)
                .putExtra(SignInActivity.EXTRA_SETUP, true)
                .putExtra(SignInActivity.EXTRA_BACK, "Cancel"), REQ_ADD);
    }

    @Override
    protected void onActivityResult(int req, int result, Intent data) {
        super.onActivityResult(req, result, data);
        if (req != REQ_ADD) return;
        if (result == SignInActivity.RESULT_WEB) {
            // this server signs in on its own website: whoever signs in there becomes a profile when the library loads
            Profiles.addOnWebsite(); // (nobody signs in there: the library puts the last person back)
            startActivity(new Intent(this, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT));
            finish();
            return;
        }
        Profiles.addResult(this, result == RESULT_OK);
    }

    private void remove(final Profiles.Profile p) {
        Store.Server s = new Store(this).active();
        String server = s == null ? "the server" : s.displayName();
        boolean isNow = Profiles.active(this) != null && Profiles.active(this).id.equals(p.id);
        Dlg.confirm(this, "Remove " + p.name + " from " + Device.here(this) + "?",
                "They're signed out of " + Device.here(this) + ". Their account on " + server + " stays as it is; to use " + Device.here(this) + " again they sign in again."
                        + (isNow ? (Device.tv(this) ? " They're using the TV now:" : " They're using " + Device.here(this) + " now:") + " it switches to someone else." : ""),
                "Cancel", "Remove " + p.name, true, () -> {
                    if (!isNow) { Profiles.remove(this, p.id); build(); return; }
                    if (Who.stillInGame(this, "remove " + p.name)) return;
                    partyFirst("Removing " + p.name, "remove them", () -> Profiles.remove(this, p.id));
                });
    }

    private void partyFirst(String doing, String verb, Runnable then) { Party.askFirst(this, doing, verb, then); }

    @Override
    protected boolean keys(KeyEvent e) {
        // X (or ≡ on a remote) = the same as holding OK on a person
        if (e.getKeyCode() == KeyEvent.KEYCODE_BUTTON_X && e.getAction() == KeyEvent.ACTION_UP) {
            View f = getCurrentFocus();
            if (f != null && f.isLongClickable()) { f.performLongClick(); return true; }
        }
        return super.keys(e);
    }
}
