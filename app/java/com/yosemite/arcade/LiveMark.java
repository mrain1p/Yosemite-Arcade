package com.yosemite.arcade;

import android.app.Activity;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * The standing mark that this device's mic or camera is on: a small green pill, top right (where standing status
 * goes), on whichever screen is in front, for as long as one of them is live. So nobody is heard or seen without it
 * being on screen (the owner's rule, 2026-12-23). It takes no focus and no touch. Who is live is the caller's to
 * know: the party's call on the menu screens (PartyCall, from the page's real tracks), a game's room on a TV's game
 * screen (StreamActivity, from MineControl). Main thread.
 */
final class LiveMark {

    private LiveMark() { }

    /** The mark's height in design px. */
    static final int H = 40;

    private static final class Pill extends LinearLayout {
        String key;
        Pill(Activity a) { super(a); }
    }

    /** The words beside the icons, also what a screen reader says. */
    static String words(boolean mic, boolean cam) {
        return mic && cam ? "Mic and camera on" : mic ? "Mic on" : cam ? "Camera on" : "";
    }

    /**
     * Shows the mark on a's screen, changes it, or takes it off (neither on). top, right: design px from the screen's
     * top and right edge to the pill; words: "Mic on" beside the icons (the menus), or the icons alone (over a game).
     */
    static void show(Activity a, boolean mic, boolean cam, float top, float right, boolean words) {
        if (a == null) return;
        FrameLayout root = (FrameLayout) a.findViewById(android.R.id.content);
        if (root == null) return;
        Pill old = null;
        for (int i = root.getChildCount() - 1; i >= 0 && old == null; i--)
            if (root.getChildAt(i) instanceof Pill) old = (Pill) root.getChildAt(i);
        if (!mic && !cam) { if (old != null) root.removeView(old); return; }
        String key = mic + "/" + cam + "/" + top + "/" + right + "/" + words;
        if (old != null && key.equals(old.key) && root.indexOfChild(old) == root.getChildCount() - 1) return;
        if (old != null) root.removeView(old);
        LibraryUi ui = new LibraryUi(a);
        Pill p = new Pill(a);
        p.key = key;
        p.setOrientation(LinearLayout.HORIZONTAL);
        p.setGravity(Gravity.CENTER_VERTICAL);
        p.setBackground(ui.round(Look.GREEN_BG, LibraryUi.PILL));
        p.setPadding(ui.px(14), 0, ui.px(words ? 18 : 14), 0);
        p.setFocusable(false);
        p.setClickable(false);
        p.setContentDescription(words(mic, cam));
        for (Icons.Icon icon : new Icons.Icon[]{mic ? Icons.I.MIC : null, cam ? Icons.I.CAMERA : null}) {
            if (icon == null) continue;
            ImageView v = new ImageView(a);
            v.setImageDrawable(Icons.draw(icon, Look.GREEN, ui.px(22)));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ui.px(22), ui.px(22));
            lp.rightMargin = ui.px(words ? 8 : 0);
            if (p.getChildCount() > 0 && !words) lp.leftMargin = ui.px(8);
            p.addView(v, lp);
        }
        if (words) {
            TextView t = ui.text(words(mic, cam), 17, Look.GREEN, true);
            t.setSingleLine(true);
            p.addView(t);
        }
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, ui.px(H), Gravity.TOP | Gravity.END);
        lp.topMargin = ui.px(top);
        lp.rightMargin = ui.px(right);
        root.addView(p, lp);
    }

    /** Keeps the mark over a bar the screen just raised (a phone's Back bar, which the mark can sit in). */
    static void front(Activity a) {
        FrameLayout root = a == null ? null : (FrameLayout) a.findViewById(android.R.id.content);
        for (int i = root == null ? -1 : root.getChildCount() - 1; i >= 0; i--)
            if (root.getChildAt(i) instanceof Pill) { root.getChildAt(i).bringToFront(); return; }
    }

    /** Takes the mark off a's screen. */
    static void hide(Activity a) { show(a, false, false, 0, 0, false); }
}
