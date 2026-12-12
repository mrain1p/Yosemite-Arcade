package com.yosemite.arcade;

import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

/**
 * Recent errors and events (board "Errors"): the app's own log, newest first. Chips "Show errors only · N" and
 * "Clear"; each line is time, kind, message (errors on a red row). Lines take focus so a long log scrolls with the
 * D-pad; the focused line opens to its full text.
 */
public class DebugActivity extends TvActivity {

    private boolean errorsOnly;
    private ToolsUi t;
    private FrameLayout content;

    private static boolean isError(String l) {
        return l.contains("  ERROR  ") || l.contains("  CRASH  ") || l.contains("  NETWORK  ");
    }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        t = new ToolsUi(this);
        content = t.frame("OK", "Choose", "Back", "Updates & about");
        render(true);
    }

    private void render(boolean focusChip) {
        content.removeAllViews();
        LinearLayout col = t.column(96);
        content.addView(col, ToolsUi.fill());
        LibraryUi ui = t.ui;
        int in = ui.inset();

        // header: eyebrow, title, where the file is; the two chips at the right, on the last line
        LinearLayout head = new LinearLayout(this);
        head.setGravity(Gravity.BOTTOM);
        head.setClipChildren(false);
        Store store = new Store(this);
        LinearLayout left = t.header("Updates & about", "Recent errors & events",
                store.debug() ? "600 lines kept · also at /sdcard/Android/data/" + getPackageName() + "/files/debug-log.txt"
                        : "600 lines kept", 10); // (the file is there only while Debug mode is on, ST-D12)
        TextView note = ui.text(store.debug()
                ? "Debug mode is on: presses and page changes are recorded too."
                : "Errors are always recorded. Debug mode (Updates & about) also records presses and page changes.",
                18, Look.DIM, 400);
        left.addView(note, ToolsUi.top(t.px(4)));
        head.addView(left, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        final int errors = DebugLog.errorCount(this);
        final TextView only = ui.chipI(null, "Show errors only · " + errors, () -> {
            errorsOnly = !errorsOnly;
            render(true);
            Toasts.show(this, errorsOnly ? (errors == 1 ? "Showing 1 error" : "Showing " + errors + " errors") : "Showing everything");
        });
        ui.chipOn(only, errorsOnly);
        LinearLayout.LayoutParams ol = (LinearLayout.LayoutParams) only.getLayoutParams();
        ol.bottomMargin = -in;
        head.addView(only, ol);
        if (store.debug()) { // every kind of pop-up with made-up words, to look at them side by side
            final TextView pops = ui.chipI(null, "Every pop-up", () -> startActivity(new android.content.Intent(this, PopupsActivity.class)));
            LinearLayout.LayoutParams pl = (LinearLayout.LayoutParams) pops.getLayoutParams();
            pl.leftMargin = t.px(14) - 2 * in;
            pl.bottomMargin = -in;
            head.addView(pops, pl);
        }
        // a plain chip, as on the board: the confirm dialog says what it removes
        final TextView clear = ui.chipI(null, "Clear", this::askClear);
        LinearLayout.LayoutParams cl = (LinearLayout.LayoutParams) clear.getLayoutParams();
        cl.leftMargin = t.px(14) - 2 * in;
        cl.rightMargin = -in;
        cl.bottomMargin = -in;
        head.addView(clear, cl);
        col.addView(head);

        // the log in a card: as tall as its lines, up to the room left on the page (then it scrolls inside)
        FrameLayout card = new ToolsUi.CapFrame(this);
        card.setBackground(t.card(24, false));
        int pad = Math.max(0, t.px(20) - in);
        card.setPadding(pad, pad, pad, pad);
        LinearLayout.LayoutParams kl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1);
        kl.topMargin = t.px(32);
        kl.bottomMargin = t.px(30);
        col.addView(card, kl);
        ScrollView sv = new ScrollView(this);
        sv.setVerticalScrollBarEnabled(false);
        sv.setClipToPadding(false);
        sv.setOverScrollMode(ScrollView.OVER_SCROLL_NEVER);
        card.addView(sv, ToolsUi.fill());
        LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setClipChildren(false);
        sv.addView(list, new ScrollView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        List<String> lines = DebugLog.entries(this);
        final List<String> show = new ArrayList<>();
        for (int i = lines.size() - 1; i >= 0; i--) {
            String l = lines.get(i);
            if (!errorsOnly || isError(l)) show.add(l);
        }
        if (show.isEmpty()) {
            TextView none = t.body(lines.isEmpty() ? "Nothing recorded yet." : "No errors recorded. Every line is an event.");
            none.setPadding(t.px(20), t.px(14), t.px(20), t.px(14));
            list.addView(none);
        }
        // a full log is 600 rows: the first screenful now, the rest a batch per frame (no freeze on the TV)
        final int gen = ++generation;
        addRows(list, show, 0, gen);
        if (focusChip) only.requestFocus();
    }

    private static final int BATCH = 60;
    private int generation;

    private void addRows(final LinearLayout list, final List<String> show, final int from, final int gen) {
        if (gen != generation || !alive()) return; // re-rendered meanwhile (toggle, Clear)
        int in = t.ui.inset();
        int to = Math.min(show.size(), from + BATCH);
        for (int i = from; i < to; i++) {
            LinearLayout.LayoutParams rl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            if (i > 0) rl.topMargin = t.px(4) - 2 * in;
            list.addView(row(show.get(i)), rl);
        }
        if (to < show.size()) list.post(() -> addRows(list, show, to, gen));
    }

    /** One log line: time (90 wide, DIM), kind (80 wide), the message; red row for errors. */
    private View row(String l) {
        LibraryUi ui = t.ui;
        int in = ui.inset();
        boolean err = isError(l);
        String time = l, kind = "", msg = "";
        String[] p = l.split("  ", 3);
        if (p.length == 3) { time = p[0]; kind = p[1]; msg = p[2]; }
        LinearLayout r = new LinearLayout(this);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setMinimumHeight(t.px(40) + 2 * in);
        r.setPadding(t.px(20) + in, in + t.px(7), t.px(20) + in, in + t.px(7));
        GradientDrawable face = ui.round(err ? Look.ERROR_ROW : 0, 10);
        r.setBackground(Look.control(this, face, 10, Look.CARD, t.px(3), t.px(3)));
        Look.noShadow(r);
        r.setFocusable(true);
        r.setClickable(true);
        TextView tt = mono(time, Look.DIM, false);
        r.addView(tt, new LinearLayout.LayoutParams(t.px(90), ViewGroup.LayoutParams.WRAP_CONTENT));
        TextView kt = mono(kind, err ? Look.RED : kind.equals("PAGE") ? Look.GREEN : Look.MUTED, err);
        LinearLayout.LayoutParams kl = new LinearLayout.LayoutParams(t.px(80) + t.px(20), ViewGroup.LayoutParams.WRAP_CONTENT);
        kl.leftMargin = t.px(20);
        r.addView(kt, kl);
        final TextView mt = mono(msg, Look.SOFT, false);
        mt.setSingleLine(true);
        mt.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams ml = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
        r.addView(mt, ml);
        r.setOnFocusChangeListener((v, has) -> {
            // the focused line shows all of its text
            mt.setSingleLine(!has);
            if (has) { mt.setMaxLines(8); mt.setEllipsize(null); }
            else mt.setEllipsize(TextUtils.TruncateAt.END);
        });
        Look.lift(r, 1f);
        return r;
    }

    private TextView mono(String s, int color, boolean bold) {
        TextView v = t.ui.text(s, 18, color, bold ? 700 : 400);
        v.setTypeface(Typeface.create(Typeface.MONOSPACE, bold ? Typeface.BOLD : Typeface.NORMAL));
        v.setSingleLine(true);
        return v;
    }

    private void askClear() {
        int n = DebugLog.entries(this).size();
        if (n == 0) { Toasts.show(this, "The log is already empty"); return; }
        Dlg.confirm(this, "Clear the log?", "Removes all " + n + " lines. New errors are recorded again from now on.",
                "Cancel", "Clear", true, () -> {
                    DebugLog.clear(this);
                    errorsOnly = false;
                    render(true);
                    Toasts.show(this, "Log cleared", Toasts.OK);
                });
    }
}
