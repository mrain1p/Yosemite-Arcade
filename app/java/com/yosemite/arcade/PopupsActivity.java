package com.yosemite.arcade;

import android.os.Bundle;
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

    @Override
    protected void onResize(int form, boolean newForm) {
        if (newForm) render();
    }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        render();
    }

    private void render() {
        ToolsUi t = new ToolsUi(this);
        FrameLayout content = t.frame("OK", "Show it", "Back", "Recent errors & events");
        ScrollView sv = new ScrollView(this);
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
                col.addView(ui.eyebrow(group), ToolsUi.top(t.px(34)));
                row = new FlowRow(this, t.px(14) - 2 * in, t.px(14) - 2 * in);
                LinearLayout.LayoutParams rl = ToolsUi.top(t.px(12) - in);
                rl.leftMargin = -in;
                col.addView(row, rl);
            }
            TextView chip = ui.chipI(null, s.label, () -> s.show.on(this));
            row.addView(chip, new ViewGroup.MarginLayoutParams(chip.getLayoutParams()));
            if (first == null) first = chip;
        }
        if (first != null) first.requestFocus();
    }
}
