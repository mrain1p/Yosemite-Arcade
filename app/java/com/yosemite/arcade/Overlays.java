package com.yosemite.arcade;

import android.app.Activity;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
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
            bg.setColor(Look.PANEL_97);
            bg.setCornerRadius(Ui.dp(a, 20));
            bg.setStroke(Math.max(1, Look.px(a, 1)), Look.KEY);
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
            TextView b = Ui.button(a, label, v -> r.run(), Look.PANEL_OPAQUE);
            b.setTextSize(17);
            add(b);
            return this;
        }

        Panel toggle(String label, boolean on, Ui.ToggleListener l) {
            TextView b = Ui.toggle(a, label, on, l, Look.PANEL_OPAQUE);
            b.setTextSize(17);
            add(b);
            return this;
        }

        Panel choice(String label, String[] names, int current, Ui.ChoiceListener l) {
            TextView b = Ui.choice(a, label, names, current, l, Look.PANEL_OPAQUE);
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
            int h = Device.height(a);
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

    /** A short message in the lower-left corner (players joining, settings applied...): the toast pill. */
    static void notice(Activity a, FrameLayout root, String text) { notice(a, root, text, 3000); }

    static void notice(Activity a, FrameLayout root, String text, long ms) {
        Toasts.show(a, root, text, ms, Toasts.INFO);
    }

    // ---- nobody playing ---------------------------------------------------------------------

    /**
     * What a TV's game says while nobody plays here (the remote is no player): a quiet card in the bottom right with the
     * phone code itself, "Scan to play" and "or connect a controller", so a phone scans it without opening the menu.
     * link null (no code yet, or none reachable): the words alone. Never focused. Built once and redrawn only when the
     * link changes. The code is drawn large (a quarter of the screen's height, on a wide white edge) and made at the
     * very size it is shown, so every square is whole pixels with sharp edges: its link is long (about 260 letters),
     * and it is scanned from the sofa, across the room. The caller shows, hides and keeps it, and hides it while a
     * corner card (a message, an invite) is up in the same corner (PlayingWatch.cardsOn). It sits on the line toasts and those cards share (Look.noticeBottom).
     * index: where in root it goes (under a loading screen and menu).
     */
    static LinearLayout nobodyCard(Activity a, FrameLayout root, int index, LinearLayout existing, String link) {
        String was = existing == null ? null : (String) existing.getTag();
        if (existing != null && (link == null ? was == null : link.equals(was))) return existing;
        LinearLayout c = existing;
        if (c == null) {
            c = new LinearLayout(a);
            c.setGravity(Gravity.CENTER_VERTICAL);
            c.setFocusable(false);
            GradientDrawable bg = new GradientDrawable();
            bg.setColor(Look.CARD_92);
            bg.setCornerRadius(Look.px(a, 20));
            c.setBackground(bg);
            FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM | Gravity.END);
            lp.setMargins(0, 0, Look.px(a, 48), Look.px(a, Look.noticeBottom(a)));
            root.addView(c, Math.max(0, Math.min(index, root.getChildCount())), lp);
        }
        c.removeAllViews();
        c.setTag(link);
        LibraryUi ui = new LibraryUi(a);
        int side = Look.px(a, 270), pad = Look.px(a, 12);
        android.graphics.Bitmap code = link == null ? null : Ui.qr(link, side - 2 * pad); // (never scaled: sharp squares)
        if (code != null) {
            c.setPadding(Look.px(a, 16), Look.px(a, 16), Look.px(a, 32), Look.px(a, 16));
            android.widget.ImageView q = new android.widget.ImageView(a);
            q.setImageBitmap(code);
            q.setContentDescription("A code to scan with a phone");
            q.setPadding(pad, pad, pad, pad);
            q.setScaleType(android.widget.ImageView.ScaleType.CENTER);
            q.setBackground(ui.round(Look.WHITE, 10)); // as every QR's backing (PlayMenu.qrCard)
            c.addView(q, new LinearLayout.LayoutParams(side, side));
        } else {
            c.setPadding(Look.px(a, 24), Look.px(a, 16), Look.px(a, 24), Look.px(a, 16));
        }
        LinearLayout words = new LinearLayout(a);
        words.setOrientation(LinearLayout.VERTICAL);
        words.addView(ui.text(code != null ? "Scan to play" : "To play, connect a controller", code != null ? 26 : 19, Look.TEXT, 700));
        if (code != null) {
            TextView s = ui.text("with a phone, or connect\na controller", 20, Look.MUTED, 400);
            s.setPadding(0, Look.px(a, 8), 0, 0);
            words.addView(s);
        }
        LinearLayout.LayoutParams wl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        if (code != null) wl.leftMargin = Look.px(a, 24);
        c.addView(words, wl);
        return c;
    }

    // ---- controller status badge --------------------------------------------------------

    /** "P1 Xbox 80%  ·  P2 ...": shown briefly on changes and while a menu is open. */
    static TextView badge(Activity a, FrameLayout root, TextView existing, String text) {
        TextView b = existing;
        if (b == null) {
            b = Ui.text(a, "", 13, Ui.TEXT);
            b.setPadding(Ui.dp(a, 14), Ui.dp(a, 8), Ui.dp(a, 14), Ui.dp(a, 8));
            GradientDrawable bg = new GradientDrawable();
            bg.setColor(Look.BADGE_BG);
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
