package com.yosemite.arcade;

import android.app.Activity;
import android.content.Intent;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * The website view's own words over the page while it has none: "Connecting to ..." in the middle, and the card when
 * the server can't be reached (Try again, the other address, Servers, home). Main thread. Review 2026-12-08, WL-C2
 * seam 7.
 */
final class PageBanner {

    /** What the card's buttons do. */
    interface Host {
        /** Connect again: to this address, or (null) the one the home-or-away choice picks. */
        void connect(String address);
        /** Yosemite Arcade's library. */
        void home();
        /** The card came (up) or went: the corner note steps aside or back; once it went the page takes the focus back. */
        void changed(boolean up);
    }

    private final Activity a;
    private final FrameLayout root;
    private final Host host;
    private View status, banner;

    PageBanner(Activity a, FrameLayout root, Host host) {
        this.a = a;
        this.root = root;
        this.host = host;
    }

    /** The "can't reach" card is up (keys go to it, not the page). */
    boolean up() { return banner != null; }

    void showStatus(String text) {
        hideStatus();
        TextView t = Ui.text(a, text, 20, Look.MUTED);
        t.setGravity(Gravity.CENTER);
        status = t;
        root.addView(t, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT, Gravity.CENTER));
    }

    void hideStatus() {
        if (status != null) root.removeView(status);
        status = null;
    }

    /** The server can't be reached at the site's address: what to do about it. */
    void show(PageSite site, String title, String detail) {
        hide();
        String base = site == null ? null : site.base;
        LinearLayout card = card(a);
        card.addView(Ui.title(a, title));
        String where = base == null ? "" : Romm.shortForm(base);
        card.addView(Ui.text(a, where + (detail == null || detail.isEmpty() ? "" : "\n" + detail), 15, Look.MUTED));
        View spacer = new View(a);
        card.addView(spacer, new LinearLayout.LayoutParams(1, Look.dp(a, 16)));
        TextView retry = Ui.button(a, "Try again", v -> host.connect(null));
        card.addView(retry);
        final String other = site == null ? null : site.other(base);
        if (other != null) {
            String label = other.equals(site.server.local) ? "Use the home address" : "Use the away address";
            card.addView(Ui.button(a, label + "  (" + Romm.shortForm(other) + ")", v -> host.connect(other)));
        }
        card.addView(Ui.button(a, "Servers", v -> a.startActivity(new Intent(a, ServersActivity.class))));
        card.addView(Ui.button(a, "Yosemite Arcade home", v -> host.home()));
        banner = card;
        root.addView(card, new FrameLayout.LayoutParams(Look.dp(a, 560), ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER));
        retry.requestFocus();
        host.changed(true);
    }

    void hide() {
        if (banner != null) root.removeView(banner);
        banner = null;
        host.changed(false);
    }

    /** The website view's card: a rounded panel with the key colour's edge (this card, the phone sign-in's). */
    static LinearLayout card(Activity a) {
        LinearLayout c = new LinearLayout(a);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setPadding(Look.dp(a, 28), Look.dp(a, 24), Look.dp(a, 28), Look.dp(a, 20));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Look.CARD_96);
        bg.setCornerRadius(Look.dp(a, 18));
        bg.setStroke(Math.max(1, Look.px(a, 1)), Look.KEY);
        c.setBackground(bg);
        return c;
    }
}
