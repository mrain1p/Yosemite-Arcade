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

    private void build() {
        root.removeAllViews();
        Store.Server s = new Store(this).active();
        List<Profiles.Profile> people = Profiles.list(this);
        Profiles.Profile now = Profiles.active(this);

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setGravity(Gravity.CENTER_HORIZONTAL);
        col.setClipChildren(false);
        col.setClipToPadding(false);

        TextView eyebrow = ui.eyebrow((s == null ? "RomM" : s.displayName()) + " · Yosemite Arcade");
        eyebrow.setGravity(Gravity.CENTER);
        col.addView(eyebrow, LibraryUi.wrap());
        TextView h = ui.line("Who's playing?", 64, LibraryUi.TEXT, true);
        h.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams hl = LibraryUi.wrap();
        hl.topMargin = ui.px(14);
        col.addView(h, hl);

        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER);
        row.setClipChildren(false);
        row.setClipToPadding(false);
        row.setPadding(ui.px(40), ui.px(40), ui.px(40), ui.px(40));
        View first = null;
        for (final Profiles.Profile p : people) {
            boolean isNow = now != null && now.id.equals(p.id);
            View tile = tile(ui.avatar(p.name, Profiles.colour(this, p), 200, 88, 0), p.name, isNow ? "Using the TV now" : "",
                    () -> {
                        if (isNow) { finish(); return; }
                        partyFirst("Switching to " + p.name, "switch", () -> Profiles.switchTo(this, p.id));
                    });
            tile.setOnLongClickListener(v -> { remove(p); return true; });
            row.addView(tile);
            if (isNow || first == null) first = tile;
        }
        View add = tile(plus(), "Add someone", "signs in once", this::add);
        row.addView(add);
        if (first == null) first = add;

        HorizontalScrollView sv = new HorizontalScrollView(this);
        sv.setHorizontalScrollBarEnabled(false);
        sv.setClipChildren(false);
        sv.setClipToPadding(false);
        sv.setFillViewport(true);
        sv.addView(row, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));
        LinearLayout.LayoutParams rl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rl.topMargin = ui.px(36);
        col.addView(sv, rl);

        TextView note = ui.text("Each person uses their own RomM account: their games, saves, favorites and friends. "
                + "Controllers and picture settings belong to the TV.", 21, LibraryUi.MUTED, 400);
        note.setGravity(Gravity.CENTER);
        note.setMaxWidth(ui.px(1100));
        LinearLayout.LayoutParams nl = LibraryUi.wrap();
        nl.topMargin = ui.px(12);
        col.addView(note, nl);

        FrameLayout content = new FrameLayout(this);
        content.setClipChildren(false);
        content.addView(col, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));
        String back = atStart && now != null ? "Keep " + now.name : "Back";
        ui.mountHints(root, content, "OK", "Choose", "Hold OK", "Remove from this TV", "Back", back);
        final View focus = first;
        focus.post(focus::requestFocus);
    }

    /** A person (or "+"): the circle, the name, a line under it; the focus ring goes round all of it. */
    private View tile(View circle, String name, String sub, Runnable click) {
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
        LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(ui.px(300), ViewGroup.LayoutParams.WRAP_CONTENT);
        tl.leftMargin = tl.rightMargin = ui.px(12);
        t.setLayoutParams(tl);
        return t;
    }

    /** The "+" circle: dashed, like an empty seat. */
    private View plus() {
        TextView t = ui.text("+", 96, LibraryUi.MUTED, 400);
        t.setGravity(Gravity.CENTER);
        t.setIncludeFontPadding(false);
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.OVAL);
        g.setColor(Look.CARD);
        g.setStroke(ui.px(3), Look.FAINT, ui.px(10), ui.px(8));
        t.setBackground(g);
        t.setLayoutParams(new LinearLayout.LayoutParams(ui.px(200), ui.px(200)));
        return t;
    }

    private void add() { partyFirst("Adding someone signs you out, which", "add someone", this::startAdd); }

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
        Dlg.confirm(this, "Remove " + p.name + " from this TV?",
                "Their account on " + server + " stays as it is; to use this TV again they sign in again."
                        + (isNow ? " They're using the TV now: it switches to someone else." : ""),
                "Cancel", "Remove " + p.name, true, () -> {
                    if (!isNow) { Profiles.remove(this, p.id); build(); return; }
                    partyFirst("Removing " + p.name, "remove them", () -> Profiles.remove(this, p.id));
                });
    }

    /**
     * Changing who uses the TV can't take a party along. The host is told it ends the party for everyone, a member
     * that they leave it; nothing happens unless they say so. Not in a party: then runs straight away.
     */
    private void partyFirst(String doing, String verb, final Runnable then) {
        if (!Party.in()) { then.run(); return; }
        if (Party.hosting) {
            Dlg.confirm(this, "End the party for everyone?",
                    "You're hosting a party. " + doing + " ends it for everyone in it: they go back to their own "
                            + "screens and the party is gone.",
                    "Stay in the party", "End the party and " + verb, true, then);
        } else {
            Dlg.confirm(this, "Leave the party?",
                    "You're in a party. " + doing + " takes you out of it; it goes on without you.",
                    "Stay in the party", "Leave and " + verb, true, then);
        }
    }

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
