package com.yosemite.arcade;

import android.os.Bundle;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.List;

/** Recent errors and (in debug mode) events from RomM's pages, newest first. */
public class DebugActivity extends TvActivity {

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        render();
    }

    private void render() {
        LinearLayout col = Ui.page(this);
        col.addView(Ui.title(this, "Recent errors & events"));
        Store store = new Store(this);
        col.addView(Ui.text(this, store.debug()
                ? "Debug mode is on: page changes and every press are recorded too. Reproduce the problem, then come back here."
                : "Errors are always recorded. Turn on debug mode (Updates & about) to also record page changes and presses.",
                15, Ui.MUTED));
        TextView clear = Ui.button(this, "Clear the list", v -> { DebugLog.clear(this); render(); });
        col.addView(clear);
        List<String> lines = DebugLog.entries(this);
        if (lines.isEmpty()) {
            col.addView(Ui.text(this, "\nNothing recorded yet.", 16, Ui.TEXT));
        }
        for (int i = lines.size() - 1; i >= 0; i--) {
            String l = lines.get(i);
            int color = l.contains("  ERROR  ") || l.contains("  CRASH  ") || l.contains("  NETWORK  ") ? Ui.BAD
                    : l.contains("  PAGE  ") ? Ui.OK : Ui.TEXT;
            TextView row = Ui.button(this, l, v -> { });
            row.setTextSize(13);
            row.setTypeface(android.graphics.Typeface.MONOSPACE);
            row.setTextColor(color);
            row.setPadding(Ui.dp(this, 14), Ui.dp(this, 8), Ui.dp(this, 14), Ui.dp(this, 8));
            col.addView(row);
        }
        clear.requestFocus();
    }
}
