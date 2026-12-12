package com.yosemite.arcade;

import android.os.Build;
import android.os.Bundle;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;

/**
 * Settings › Updates & about › Third-party licences: the libraries packed into the app and the Apache License they
 * come under, read from assets/third-party-notices.txt (the build copies the repository's THIRD-PARTY-NOTICES there).
 * Laid out like This TV: nothing on the page takes focus, the page itself scrolls with the D-pad.
 */
public class LicencesActivity extends TvActivity {

    static final String ASSET = "third-party-notices.txt";

    private ToolsUi t;
    private FrameLayout content;

    /** Turns with the phone: upright the text takes the narrower page. */
    @Override
    public boolean turns() { return true; }

    @Override
    protected void onResize(int form, boolean newForm) {
        if (newForm) render();
    }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        t = new ToolsUi(this);
        content = t.frame("Back", "Updates & about");
        render();
    }

    private void render() {
        content.removeAllViews();
        ScrollView sv = new ScrollView(this);
        sv.setVerticalScrollBarEnabled(false);
        sv.setFillViewport(true);
        sv.setFocusable(true);
        // no grey focus wash over the whole page (Android 8+ draws one on a focused view without a focus look)
        if (Build.VERSION.SDK_INT >= 26) sv.setDefaultFocusHighlightEnabled(false);
        sv.setOverScrollMode(ScrollView.OVER_SCROLL_NEVER);
        content.addView(sv, ToolsUi.fill());
        LinearLayout col = t.column(80);
        col.setPadding(col.getPaddingLeft(), col.getPaddingTop(), col.getPaddingRight(), t.px(40));
        sv.addView(col, new ScrollView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        col.addView(t.header("Updates & about", "Third-party licenses",
                "The libraries inside Yosemite Arcade, and the license each comes under.", 10));

        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(t.card(24, true));
        card.setPadding(t.px(32), t.px(28), t.px(32), t.px(28));
        col.addView(card, ToolsUi.top(t.px(32)));
        String text = read();
        if (text == null) {
            card.addView(t.body("The license text is missing from this copy of the app. It is in the THIRD-PARTY-NOTICES "
                    + "file of the app's source."));
        } else {
            boolean first = true;
            for (String p : paragraphs(text)) {
                TextView v = t.ui.text(p, 18, Look.SOFT, 400);
                Look.lineHeight(v, 1.45f);
                card.addView(v, ToolsUi.top(first ? 0 : t.px(14)));
                first = false;
            }
        }
        sv.requestFocus();
    }

    private String read() {
        try (InputStream in = getAssets().open(ASSET)) {
            return Romm.read(in);
        } catch (Exception e) {
            return null;
        }
    }

    /**
     * The file's paragraphs (split at blank lines; rule lines of dashes or equals signs dropped). An indented paragraph
     * (the licence's own text) flows as one line, so it wraps to the page's width; one that isn't keeps its lines
     * (a library's name, copyright and address).
     */
    static List<String> paragraphs(String text) {
        List<String> out = new ArrayList<>();
        for (String block : text.replace("\r", "").split("\n[ \t]*\n")) {
            List<String> lines = new ArrayList<>();
            boolean indented = true;
            for (String line : block.split("\n")) {
                String l = line.trim();
                if (l.isEmpty() || l.matches("[-=]{8,}")) continue;
                if (!Character.isWhitespace(line.charAt(0))) indented = false;
                lines.add(l);
            }
            StringBuilder b = new StringBuilder();
            for (String l : lines) {
                if (b.length() > 0) b.append(indented ? ' ' : '\n');
                b.append(l);
            }
            if (b.length() > 0) out.add(b.toString());
        }
        return out;
    }
}
