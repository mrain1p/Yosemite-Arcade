package com.yosemite.arcade;

import android.app.Activity;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/**
 * The app's own on-screen layers over RomM: menu panels (Quick Menu, Quick
 * Settings, in-game menu), short notices ("Player 2 connected") and the
 * controller status badge. Native views, so they work the same over any page
 * and never touch RomM's own UI.
 */
final class Overlays {

    private Overlays() { }

    /** A focusable menu card. Build with add*, then show(). */
    static final class Panel {
        final Activity a;
        final FrameLayout root;
        final LinearLayout list;
        final View view;
        final int gravity;
        Runnable onClose;
        private View firstFocus;

        Panel(Activity a, FrameLayout root, String title, String subtitle, int gravity) {
            this.a = a;
            this.root = root;
            this.gravity = gravity;
            LinearLayout card = new LinearLayout(a);
            card.setOrientation(LinearLayout.VERTICAL);
            card.setPadding(Ui.dp(a, 24), Ui.dp(a, 22), Ui.dp(a, 24), Ui.dp(a, 14));
            GradientDrawable bg = new GradientDrawable();
            bg.setColor(0xF4180630);
            bg.setCornerRadius(Ui.dp(a, 20));
            bg.setStroke(Ui.dp(a, 1), 0x553F1F66);
            card.setBackground(bg);
            TextView t = Ui.text(a, title, 22, Ui.TEXT);
            t.setTypeface(Typeface.DEFAULT_BOLD);
            card.addView(t);
            if (subtitle != null) {
                TextView st = Ui.text(a, subtitle, 13, Ui.MUTED);
                st.setPadding(0, Ui.dp(a, 2), 0, 0);
                card.addView(st);
            }
            View gap = new View(a);
            card.addView(gap, new LinearLayout.LayoutParams(1, Ui.dp(a, 14)));
            ScrollView sv = new ScrollView(a);
            sv.setVerticalScrollBarEnabled(false);
            list = new LinearLayout(a);
            list.setOrientation(LinearLayout.VERTICAL);
            sv.addView(list);
            card.addView(sv, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));
            view = card;
        }

        Panel button(String label, Runnable r) {
            TextView b = Ui.button(a, label, v -> r.run());
            b.setTextSize(17);
            add(b);
            return this;
        }

        Panel toggle(String label, boolean on, Ui.ToggleListener l) {
            TextView b = Ui.toggle(a, label, on, l);
            b.setTextSize(17);
            add(b);
            return this;
        }

        Panel choice(String label, String[] names, int current, Ui.ChoiceListener l) {
            TextView b = Ui.choice(a, label, names, current, l);
            b.setTextSize(17);
            add(b);
            return this;
        }

        Panel note(String text) {
            TextView t = Ui.text(a, text, 13, Ui.MUTED);
            t.setPadding(Ui.dp(a, 4), Ui.dp(a, 6), 0, Ui.dp(a, 8));
            list.addView(t);
            return this;
        }

        private void add(View v) {
            list.addView(v);
            if (firstFocus == null) firstFocus = v;
        }

        Panel show() {
            boolean side = gravity != Gravity.CENTER;
            int h = a.getResources().getDisplayMetrics().heightPixels;
            FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(Ui.dp(a, side ? 400 : 480),
                    side ? h - Ui.dp(a, 48) : ViewGroup.LayoutParams.WRAP_CONTENT, gravity | Gravity.CENTER_VERTICAL);
            lp.setMargins(Ui.dp(a, 24), Ui.dp(a, 24), Ui.dp(a, 24), Ui.dp(a, 24));
            root.addView(view, lp);
            if (firstFocus != null) firstFocus.requestFocus();
            return this;
        }

        void close() {
            root.removeView(view);
            if (onClose != null) onClose.run();
        }
    }

    // ---- notices --------------------------------------------------------------------

    private static TextView notice;
    private static final Handler main = new Handler(Looper.getMainLooper());
    private static final Runnable hideNotice = () -> {
        if (notice != null && notice.getParent() != null) ((ViewGroup) notice.getParent()).removeView(notice);
        notice = null;
    };

    /** A short message in the lower-left corner (players joining, settings applied...). */
    static void notice(Activity a, FrameLayout root, String text) { notice(a, root, text, 3500); }

    static void notice(Activity a, FrameLayout root, String text, long ms) {
        main.removeCallbacks(hideNotice);
        if (notice == null || notice.getParent() != root) {
            hideNotice.run();
            notice = Ui.text(a, "", 16, Ui.TEXT);
            notice.setPadding(Ui.dp(a, 18), Ui.dp(a, 12), Ui.dp(a, 18), Ui.dp(a, 12));
            GradientDrawable bg = new GradientDrawable();
            bg.setColor(0xEE1F0838);
            bg.setCornerRadius(Ui.dp(a, 14));
            notice.setBackground(bg);
            FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM | Gravity.START);
            lp.setMargins(Ui.dp(a, 32), 0, 0, Ui.dp(a, 32));
            root.addView(notice, lp);
        }
        notice.setText(text);
        main.postDelayed(hideNotice, ms);
    }

    // ---- controller status badge --------------------------------------------------------

    /** "P1 Xbox 80%  ·  P2 ...": shown briefly on changes and while a menu is open. */
    static TextView badge(Activity a, FrameLayout root, TextView existing, String text) {
        TextView b = existing;
        if (b == null) {
            b = Ui.text(a, "", 13, Ui.TEXT);
            b.setPadding(Ui.dp(a, 14), Ui.dp(a, 8), Ui.dp(a, 14), Ui.dp(a, 8));
            GradientDrawable bg = new GradientDrawable();
            bg.setColor(0xCC120420);
            bg.setCornerRadius(Ui.dp(a, 12));
            b.setBackground(bg);
            FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP | Gravity.END);
            lp.setMargins(0, Ui.dp(a, 20), Ui.dp(a, 24), 0);
            root.addView(b, lp);
        }
        b.setText(text);
        b.setVisibility(View.VISIBLE);
        b.bringToFront();
        return b;
    }
}
