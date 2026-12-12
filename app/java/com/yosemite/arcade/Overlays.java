package com.yosemite.arcade;

import android.app.Activity;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * The app's own small layers over RomM: short notices ("Player 2 connected"), the nobody-playing card and the
 * controller status badge. Native views, so they work the same over any page and never touch RomM's own UI. The
 * menus over the website are PlayMenus (PageQuickMenu, PageGameMenu).
 */
final class Overlays {

    private Overlays() { }

    // ---- notices --------------------------------------------------------------------

    /** A short note in the bottom right corner (players joining, settings applied...): the toast pill. */
    static void notice(Activity a, FrameLayout root, String text) { notice(a, root, text, 3000); }

    static void notice(Activity a, FrameLayout root, String text, long ms) {
        Toasts.show(a, root, text, ms, Toasts.INFO);
    }

    /** The same about a person (joined, left, asks, said): their initial in their colour instead of the info mark. */
    static void person(Activity a, FrameLayout root, String name, String text) {
        Toasts.person(a, root, text, name == null || name.isEmpty() ? "?" : name, 3000);
    }

    // ---- nobody playing ---------------------------------------------------------------------

    /**
     * What a TV's game says while nobody plays here (the remote is no player): a quiet card in the bottom right with the
     * phone code itself, "Scan to play" and "or connect a controller", so a phone scans it without opening the menu.
     * link null (no code yet, or none reachable): the words alone. Never focused. Built once and redrawn only when the
     * link changes. The code is drawn large (a quarter of the screen's height; the white square hugs it, Ui.qrFit) and made at the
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
            lp.setMargins(0, 0, Look.px(a, Look.safeX(a, 48)), Look.px(a, Look.noticeBottom(a)));
            root.addView(c, Math.max(0, Math.min(index, root.getChildCount())), lp);
        }
        c.removeAllViews();
        c.setTag(link);
        LibraryUi ui = new LibraryUi(a);
        int pad = Look.px(a, 6); // the code's own 2-square white edge is most of its quiet zone
        android.graphics.Bitmap code = link == null ? null : Ui.qrFit(link, Look.px(a, 270) - 2 * pad); // (never scaled: sharp squares)
        int side = code == null ? 0 : code.getWidth() + 2 * pad; // the white square hugs the code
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
        // the same parts as the big code card (PlayMenu.bigQr), small: what this is, what the code does, the other way in
        words.addView(ui.eyebrow("Nobody is playing yet"));
        TextView head = ui.text(code != null ? "Scan for a phone controller" : "Switch on a controller", 26, Look.TEXT, 700);
        head.setPadding(0, Look.px(a, 6), 0, 0);
        words.addView(head);
        if (code != null) {
            TextView s = ui.text("or switch on a Bluetooth controller", 20, Look.TEXT, 400);
            s.setPadding(0, Look.px(a, 10), 0, 0);
            words.addView(s);
        }
        TextView o = ui.text("Back opens the menu to pair a new one", 18, Look.MUTED, 400);
        o.setPadding(0, Look.px(a, code != null ? 14 : 8), 0, 0);
        words.addView(o);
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
            b = Ui.text(a, "", 13, Look.TEXT);
            b.setPadding(Look.dp(a, 14), Look.dp(a, 8), Look.dp(a, 14), Look.dp(a, 8));
            GradientDrawable bg = new GradientDrawable();
            bg.setColor(Look.BADGE_BG);
            bg.setCornerRadius(Look.dp(a, 12));
            b.setBackground(bg);
            FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP | Gravity.END);
            lp.setMargins(0, Math.max(Look.dp(a, 20), Look.px(a, Look.safeY(a, 0))), Math.max(Look.dp(a, 24), Look.px(a, Look.safeX(a, 0))), 0);
            root.addView(b, lp);
        }
        b.setText(text);
        b.setVisibility(View.VISIBLE);
        b.bringToFront();
        return b;
    }
}
