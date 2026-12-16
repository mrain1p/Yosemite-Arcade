package com.yosemite.arcade;

import android.app.Activity;
import android.graphics.drawable.Drawable;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.TextView;

/**
 * Which marks a game's cover gets: how many versions it stands for, its console, its region and languages, and
 * "Can't play here yet". It reads the game and the library; how a mark looks and how big it is stays in the shared
 * kit (LibraryUi: infoTag, veil, veilMarks, the badge sizes), which knows nothing of games.
 */
final class CoverMarks {
    private CoverMarks() { }

    /** Nothing here can run it (no stream, no in-browser emulator), once the server's streamed consoles are known. */
    static boolean unplayable(Library.Game g) {
        return g != null && Library.how(g.platform) == How.NOWHERE;
    }

    /**
     * A cover's console badge, top right: RomM's own picture of the console (its platform icon) small on a dark plate,
     * as RomM shows it; its short name ("NES", "G.COM") in words until the picture is there, and when there is none.
     * A screen reader says the console's name. Marked CoverStandIn.CONSOLE_TAG. The caller places it (badgeH high).
     */
    static FrameLayout consoleBadge(final LibraryUi ui, Library.Game g) {
        final Activity a = ui.a;
        final FrameLayout plate = new FrameLayout(a);
        plate.setBackground(ui.round(Look.CONSOLE_TAG, 8));
        plate.setTag(CoverStandIn.CONSOLE_TAG); // the stand-in under it leaves its own console line out
        plate.setContentDescription(TextUtils.isEmpty(g.platformName) ? g.platform : g.platformName);
        plate.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES);
        final TextView words = ui.text(BrowseUi.shortName(g.platform, g.platformName), ui.badgeText(14), LibraryUi.TEXT, 700);
        words.setLetterSpacing(.06f);
        words.setSingleLine(true);
        words.setGravity(Gravity.CENTER);
        words.setPadding(ui.px(ui.badgePad(9)), 0, ui.px(ui.badgePad(9)), 0);
        words.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        plate.addView(words, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT));
        final int side = ui.px(ui.badgeH()), icon = side - 2 * ui.px(3);
        ImageView pic = new ImageView(a) {
            @Override public void setImageDrawable(Drawable d) {
                super.setImageDrawable(d);
                boolean shown = d != null; // the picture came: it stands for the words
                setVisibility(shown ? View.VISIBLE : View.GONE);
                words.setVisibility(shown ? View.GONE : View.VISIBLE);
            }
        };
        pic.setScaleType(ImageView.ScaleType.FIT_CENTER);
        pic.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        pic.setVisibility(View.GONE);
        FrameLayout.LayoutParams pl = new FrameLayout.LayoutParams(icon, icon, Gravity.CENTER);
        pl.setMargins(ui.px(3), 0, ui.px(3), 0); // a square plate round it
        plate.addView(pic, pl);
        Library.picture(a, pic, Library.consoleArt(g.platform), icon, icon);
        return plate;
    }

    /**
     * RomM-style marks on a cover: how many versions the tile stands for (top left), its console (top right,
     * in mixed lists), and region flags / languages (bottom left). `over` sits on top of the cover and is
     * refilled when a grid reuses the cell. A game nothing here can run has its art dimmed and a label.
     */
    static void badges(LibraryUi ui, FrameLayout over, Library.Game g) {
        over.removeAllViews();
        ImageView art = artOf(over);
        boolean veil = unplayable(g);
        if (art != null) LibraryUi.veil(art, veil);
        over.setBackground(null);
        if (g == null) return;
        if (g.versions > 1) over.addView(badge(ui, g.versions + (g.disks ? " disks" : " versions"), true), badgeAt(ui, Gravity.TOP | Gravity.START));
        if (veil) ui.veilMarks(over);
        if (!g.marks.isEmpty()) {
            FrameLayout.LayoutParams ml = badgeAt(ui, Gravity.BOTTOM | Gravity.START);
            if (veil) ml.bottomMargin = ui.px(ui.veilRoom());
            over.addView(badge(ui, g.marks, false), ml);
        }
        if (ui.showConsole && !g.platform.isEmpty()) {
            // the console's badge, the same as the library rows and grids (BrowseUi.Cover)
            FrameLayout.LayoutParams cl = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ui.px(ui.badgeH()), Gravity.TOP | Gravity.END);
            cl.setMargins(ui.px(10), ui.px(10), ui.px(10), ui.px(10));
            over.addView(consoleBadge(ui, g), cl);
        }
    }

    /** The cover picture under a marks layer (its first ImageView sibling). */
    private static ImageView artOf(FrameLayout over) {
        if (!(over.getParent() instanceof ViewGroup)) return null;
        ViewGroup box = (ViewGroup) over.getParent();
        for (int i = 0; i < box.getChildCount(); i++) if (box.getChildAt(i) instanceof ImageView) return (ImageView) box.getChildAt(i);
        return null;
    }

    /** top: beside the console's badge (the versions); else along the bottom (region and languages). */
    private static TextView badge(LibraryUi ui, String s, boolean top) {
        TextView t = ui.text(s, ui.badgeText(15), LibraryUi.TEXT, true);
        t.setSingleLine(true);
        if (!ui.handBadges()) t.setEllipsize(TextUtils.TruncateAt.END);
        // never across the console's badge or off the cover; along the bottom on a TV the cover's own width is the limit
        if (top || ui.handBadges()) t.setMaxWidth(ui.px(LibraryUi.COVER_W - 70));
        t.setBackground(ui.round(Look.BADGE_BG, 8));
        if (ui.handBadges()) t.setPadding(ui.px(8), ui.px(3), ui.px(8), ui.px(4));
        else {
            t.setGravity(Gravity.CENTER_VERTICAL);
            t.setPadding(ui.px(LibraryUi.BADGE_PAD), 0, ui.px(LibraryUi.BADGE_PAD), 0);
        }
        return t;
    }

    private static FrameLayout.LayoutParams badgeAt(LibraryUi ui, int gravity) {
        FrameLayout.LayoutParams l = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ui.handBadges() ? ViewGroup.LayoutParams.WRAP_CONTENT : ui.px(LibraryUi.BADGE_H), gravity);
        l.setMargins(ui.px(8), ui.px(8), ui.px(8), ui.px(8));
        return l;
    }
}
