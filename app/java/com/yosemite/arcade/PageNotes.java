package com.yosemite.arcade;

import android.app.Activity;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * The small notes the website view puts over RomM's page: the "hold Back" hint (top right, when RomM opens and when
 * you come back), the controllers' badge (who is connected, with batteries) and, on a TV in an in-browser game with
 * nobody playing, the nobody card with the phone code (bottom right). Never focused. Its owner (MainActivity) says
 * when; each note decides from the page, the menus and the pads whether it shows. Main thread. Review 2026-12-08,
 * WL-C2 seam 7.
 */
final class PageNotes {

    /** What the notes need from the screen they are drawn on. */
    interface Host {
        /** The page's address now. */
        String url();
        /** A menu is open over the page (the game menu or a panel). */
        boolean menuOpen();
        /** The "can't reach" card is up (PageBanner). */
        boolean cardUp();
        /** The in-browser game's phone code (PagePhones.start), or null when none can be reached. */
        String phoneLink();
    }

    private static final long HINT_MS = 7000;

    private final Activity a;
    private final FrameLayout root;
    private final PadBridge pads;
    private final Handler main;
    private final Host h;

    private FrameLayout hint;
    private boolean hintDue = true;
    private TextView badge;
    private LinearLayout nobody;

    private final Runnable hideHint = () -> { if (hint != null) hint.setVisibility(View.GONE); };
    private final Runnable hideBadge = this::badgeGone;

    PageNotes(Activity a, FrameLayout root, PadBridge pads, Handler main, Host h) {
        this.a = a;
        this.root = root;
        this.pads = pads;
        this.main = main;
        this.h = h;
    }

    /** A controller (or a phone, PadBridge.addPhone) is connected. */
    boolean hasController() {
        for (String n : pads.playerNames()) if (n != null) return true;
        return false;
    }

    // ---- "hold Back" hint ----------------------------------------------------------------

    /** Back on the screen: the hint shows again once the page is there (shortly, or when it has loaded). */
    void hintAgain(boolean pageThere) {
        hintDue = true;
        if (pageThere) main.postDelayed(() -> { if (hintDue) hint(); }, 600);
    }

    /** A page finished loading: the hint, when it is still due. */
    void hintIfDue() { if (hintDue) hint(); }

    /** A menu opened: the hint goes. */
    void hideHint() { if (hint != null) hint.setVisibility(View.GONE); }

    private TextView hintKey(LibraryUi ui, String label) {
        TextView k = ui.key(label);
        ((LinearLayout.LayoutParams) k.getLayoutParams()).rightMargin = Look.px(a, 10 + 4);
        return k;
    }

    /** Top-right reminder of how to reach the Yosemite Arcade menu: when RomM opens and when you come back. */
    private void hint() {
        hintDue = false;
        if (PageRoutes.isGame(h.url()) || h.menuOpen() || h.cardUp()) return;
        if (hint != null) root.removeView(hint); // rebuilt: the controller part comes and goes
        // a phone or tablet: Back is a gesture there and can't be held, so only a controller's Hold Select is told
        // (and nothing when no controller is connected)
        final boolean finger = Device.touch(a);
        if (finger && !hasController()) { hint = null; return; }
        // [Hold Back] Yosemite Arcade menu · [Hold Select] on a controller, with a bar that runs out with the 7 s
        LibraryUi ui = new LibraryUi(a);
        LinearLayout row = new LinearLayout(a);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(Look.px(a, 10), 0, Look.px(a, 20), 0);
        // (the board: keys 38 high with 10 after them, 4 between all the parts, 19 px text)
        if (!finger) {
            row.addView(hintKey(ui, DeviceCheckActivity.isFireTv(a) ? "Menu ☰ / Hold Back" : "Hold Back"));
            row.addView(ui.text("Yosemite Arcade menu", 19, Look.TEXT, 400));
        }
        if (hasController()) {
            if (!finger) {
                TextView dot = ui.text("·", 19, Look.FAINT, 400);
                dot.setPadding(Look.px(a, 12 + 4), 0, Look.px(a, 12 + 4), 0);
                row.addView(dot);
            }
            row.addView(hintKey(ui, "Hold Select"));
            row.addView(ui.text(finger ? "on a controller: Yosemite Arcade menu" : "on a controller", 19, Look.TEXT, 400));
        }
        hint = new FrameLayout(a);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Look.CARD_92);
        bg.setCornerRadius(Look.px(a, 16));
        bg.setStroke(Math.max(1, Look.px(a, 1)), Look.KEY);
        hint.setBackground(bg);
        hint.setClipToOutline(true);
        hint.addView(row, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, Look.px(a, 56)));
        View bar = new View(a);
        bar.setBackgroundColor(Look.LAVENDER);
        bar.setPivotX(0);
        hint.addView(bar, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                Look.px(a, 3), Gravity.BOTTOM));
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP | Gravity.END);
        lp.setMargins(0, Look.px(a, Look.safeY(a, 24)), Look.px(a, Look.safeX(a, 48)), 0);
        root.addView(hint, lp);
        bar.setScaleX(1f);
        bar.animate().scaleX(0f).setDuration(HINT_MS).setInterpolator(new android.view.animation.LinearInterpolator()).start();
        hint.setVisibility(View.VISIBLE);
        hint.bringToFront();
        main.removeCallbacks(hideHint);
        main.postDelayed(hideHint, HINT_MS);
    }

    // ---- nobody playing -----------------------------------------------------------------

    /**
     * A TV in an in-browser game with nobody playing (no controller, no phone; the remote is no player) shows the
     * phone code in the bottom right, as a streamed game does (StreamActivity.nobodyNote): quiet, never focused, gone
     * behind a menu, the error card or a corner card (a message, an invite: the same corner) and as soon as anyone
     * plays. Asked again whenever one of those may have changed.
     */
    void nobody() {
        if (!Ui.alive(a)) return;
        boolean show = Device.tv(a) && PageRoutes.isPlayer(h.url()) && !h.menuOpen() && !h.cardUp()
                && !hasController() // (a phone in an in-browser game is a pad here too: PadBridge.addPhone)
                && !PlayingWatch.cardsOn(a);
        if (!show) { if (nobody != null) nobody.setVisibility(View.GONE); return; }
        // the menu's own phone code (Players & invites), seating phones in this game as that does
        nobody = Overlays.nobodyCard(a, root, root.getChildCount(), nobody, h.phoneLink());
        nobody.setVisibility(View.VISIBLE);
        nobody.bringToFront(); // over the full-screen game (customView)
    }

    // ---- controller status badge ----------------------------------------------------

    /** Shows who's connected; durationMs 0 = until the menu closes (badgeAfterMenu). */
    void badge(long durationMs) {
        String[] names = pads.playerNames();
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < names.length; i++) {
            if (names[i] == null) continue;
            if (sb.length() > 0) sb.append("     ");
            sb.append("P").append(i + 1).append("  ").append(shortName(names[i]));
            int bat = pads.battery(i);
            if (bat >= 0) sb.append("  ").append(bat).append("%");
        }
        if (sb.length() == 0) sb.append("No controllers connected");
        badge = Overlays.badge(a, root, badge, sb.toString());
        main.removeCallbacks(hideBadge);
        if (durationMs > 0) main.postDelayed(hideBadge, durationMs);
    }

    private void badgeGone() { if (badge != null && !h.menuOpen()) badge.setVisibility(View.GONE); }

    /** The menu closed: a badge shown for it goes a moment later. */
    void badgeAfterMenu() {
        main.removeCallbacks(hideBadge);
        main.postDelayed(hideBadge, 300);
    }

    private static String shortName(String n) {
        String s = n.replace("Wireless Controller", "").replace("Controller", "").trim();
        if (s.isEmpty()) s = n;
        return s.length() > 18 ? s.substring(0, 18) + "…" : s;
    }
}
