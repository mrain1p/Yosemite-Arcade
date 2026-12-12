package com.yosemite.arcade;

import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/**
 * Every pop-up (Recent errors & events, while Debug mode is on): one chip per kind of pop-up the app has, by family.
 * OK shows it here, with made-up people and games (Popups). For reviewing how they look, read and move in one place;
 * tests/device/popups.sh photographs them all.
 */
public class PopupsActivity extends TvActivity {

    /** Turns with the phone: upright a question is a sheet along the bottom, and that is looked at here too. */
    @Override
    public boolean turns() { return true; }

    /**
     * Turned to the other form: drawn again in the new form's sizes (a debug screen: no server, nothing running), and
     * its place kept, the chip in focus and the family at the top as they were (rule 16).
     */
    @Override
    protected void onResize(int form, boolean newForm) {
        if (!newForm) return;
        String focused = null;
        View f = getCurrentFocus();
        for (java.util.Map.Entry<String, TextView> e : chips.entrySet()) if (e.getValue() == f) focused = e.getKey();
        Look.Anchor at = Look.anchor(sv);
        render(focused);
        Look.restore(sv, at);
    }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        render(null);
    }

    private ScrollView sv;
    /** Each sample's chip, by its key (Popups.Sample.key). */
    private final java.util.Map<String, TextView> chips = new java.util.HashMap<>();

    /** focus: the key of the chip to focus (null: the first). */
    private void render(String focus) {
        ToolsUi t = new ToolsUi(this);
        FrameLayout content = t.frame("OK", "Show it", "Back", "Recent errors & events");
        chips.clear();
        sv = new ScrollView(this);
        sv.setVerticalScrollBarEnabled(false);
        sv.setClipChildren(false);
        sv.setClipToPadding(false);
        sv.setOverScrollMode(ScrollView.OVER_SCROLL_NEVER);
        content.addView(sv, ToolsUi.fill());
        LinearLayout col = t.column(80);
        col.setPadding(col.getPaddingLeft(), col.getPaddingTop(), col.getPaddingRight(), t.px(60));
        sv.addView(col, new ScrollView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        col.addView(t.header("Recent errors & events", "Every pop-up",
                "One of each kind, with made-up people and games. Nothing here reaches your server.", 10));
        LibraryUi ui = t.ui;
        int in = ui.inset();
        String group = null;
        FlowRow row = null;
        TextView first = null;
        for (final Popups.Sample s : Popups.all()) {
            if (!s.group.equals(group)) {
                group = s.group;
                TextView eyebrow = ui.eyebrow(group);
                Look.mark(eyebrow, "group " + group);
                col.addView(eyebrow, ToolsUi.top(t.px(34)));
                row = new FlowRow(this, t.px(14) - 2 * in, t.px(14) - 2 * in);
                LinearLayout.LayoutParams rl = ToolsUi.top(t.px(12) - in);
                rl.leftMargin = -in;
                col.addView(row, rl);
            }
            TextView chip = ui.chipI(null, s.label, () -> s.show.on(this));
            Look.mark(chip, s.key);
            chips.put(s.key, chip);
            row.addView(chip, new ViewGroup.MarginLayoutParams(chip.getLayoutParams()));
            if (first == null) first = chip;
        }
        TextView to = focus != null && chips.containsKey(focus) ? chips.get(focus) : first;
        if (to != null) to.requestFocus();
    }
}
