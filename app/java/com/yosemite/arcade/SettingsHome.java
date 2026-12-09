package com.yosemite.arcade;

import android.graphics.drawable.Drawable;
import android.graphics.drawable.LayerDrawable;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.List;

/**
 * Settings › Home & library (board SettingsHome): Home's rows (show, hide, order), what the covers show, the
 * backdrop, the idle screen and the accent colour.
 */
final class SettingsHome extends SettingsPage {

    private View[] swatches;

    SettingsHome(SettingsActivity a) { super(a); }

    @Override
    String build(SettingsKit.Col col) {
        String start = null;
        LinearLayout two = kit.hrow();
        two.setGravity(Gravity.TOP);
        boolean n = Look.narrow(a); // upright: the rows card, then the cards beside it, one under the other
        if (n) two.setOrientation(LinearLayout.VERTICAL);

        // rows on Home: show / hide / move
        LinearLayout rows = kit.card(28, 30, null);
        rows.addView(kit.title("Rows on Home", 24));
        TextView rs = kit.sub(Device.say(a, "OK on a row: show or hide it, move it up or down. Home follows this order.",
                "Tap a row: show or hide it, move it up or down. Home follows this order."), 18);
        LinearLayout.LayoutParams rsl = LibraryUi.wrap();
        rsl.topMargin = px(10);
        rows.addView(rs, rsl);
        SettingsKit.Col list = kit.column(10);
        kit.add(list, kit.fixedRow(Icons.I.HISTORY, "Continue playing + Jump back in", "always first", 62), false);
        List<String> order = UiPrefs.homeRows(a);
        for (int i = 0; i < order.size(); i++) {
            final String id = order.get(i);
            final int at = i;
            final int count = order.size();
            kit.add(list, key("hr_" + id, kit.switchLink(Icons.I.MENU, UiPrefs.homeRowName(id), null, UiPrefs.homeRowShown(a, id), 62,
                    () -> homeRow(id, at, count))), true);
            if (i == 0) start = "hr_" + id;
        }
        LinearLayout.LayoutParams ll = LibraryUi.wrap();
        ll.topMargin = px(18);
        ll.width = ViewGroup.LayoutParams.MATCH_PARENT;
        rows.addView(list.v, ll);
        two.addView(rows, new LinearLayout.LayoutParams(n ? ViewGroup.LayoutParams.MATCH_PARENT : px(560), ViewGroup.LayoutParams.WRAP_CONTENT));

        // what the covers show, the look of Home
        SettingsKit.Col right = kit.column(14);
        SpannableStringBuilder sample = new SpannableStringBuilder("Under each cover, from RomM's file names. Looks like: ");
        int st = sample.length();
        sample.append("🇺🇸 EN · Streamed");
        sample.setSpan(new ForegroundColorSpan(Look.SOFT), st, sample.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        LinearLayout langCard = kit.choiceUnder("lang", "Region and language on covers", null, UiPrefs.LANG_NAMES,
                UiPrefs.coverLanguage(a), i -> UiPrefs.setCoverLanguage(a, i));
        TextView ls = kit.sub("", 17);
        ls.setText(sample);
        LinearLayout.LayoutParams lsl = LibraryUi.wrap();
        lsl.topMargin = px(4);
        ((LinearLayout) langCard.getChildAt(0)).addView(ls, lsl);
        kit.add(right, langCard, false);
        kit.add(right, kit.choiceUnder("reg", "Preferred version", "When a game comes in several regions, its tile opens this one. One you "
                + "already played stays. Off: RomM's own pick", UiPrefs.REGION_NAMES, UiPrefs.preferredRegion(a), i -> UiPrefs.setPreferredRegion(a, i)), false);
        // upright, Home's top shows the newest game's art for both "Follows the game" and "Still" (ST-D11)
        kit.add(right, kit.choiceUnder("bd", "Backdrop on Home", Look.narrow(a) ? "Artwork behind the top of Home. Upright it is "
                + "always the newest game's" : "Artwork behind the top of Home", UiPrefs.BACKDROP_NAMES, UiPrefs.homeBackdrop(a),
                i -> UiPrefs.setHomeBackdrop(a, i)), false);
        kit.add(right, kit.choiceUnder("shape", "Cover shape", "Box's own shape: same height, as wide as each console's box art. Same size: "
                + "equal tiles, the whole cover inside", UiPrefs.SHAPE_NAMES, UiPrefs.coverShape(a),
                i -> { UiPrefs.setCoverShape(a, i); Library.trimMemory(); }), false);
        kit.add(right, key("ttitles", kit.tog("Titles under covers", "Name, language and how it plays", UiPrefs.coverTitles(a), 80,
                on -> UiPrefs.setCoverTitles(a, on))), true);
        kit.add(right, key("tbadge", kit.tog("Console on covers", "The small badge on the art", UiPrefs.coverConsole(a), 80,
                on -> UiPrefs.setCoverConsole(a, on))), true, 10);
        kit.add(right, key("tbar", kit.tog("Completion bars", "On your recent games", UiPrefs.completionBars(a), 80,
                on -> UiPrefs.setCompletionBars(a, on))), true, 10);
        kit.add(right, kit.choiceUnder("idle", "Idle screen", Device.tv(a) ? "Slowly shows artwork from your library when nobody touches the TV"
                : "Slowly shows artwork from your library when nobody has used the app for a while", UiPrefs.IDLE_NAMES,
                Store.indexOf(UiPrefs.IDLE_MINUTES, UiPrefs.idleMinutes(a), 0), i -> UiPrefs.setIdleMinutes(a, UiPrefs.IDLE_MINUTES[i])), false);
        LinearLayout acc = kit.hrow();
        swatches = new View[UiPrefs.ACCENT_COLORS.length];
        for (int i = 0; i < swatches.length; i++) {
            final int idx = i;
            View sw = new View(a);
            sw.setContentDescription(UiPrefs.ACCENT_NAMES[i]);
            Look.noShadow(sw);
            ui.clickable(sw, () -> {
                UiPrefs.setAccent(a, idx);
                // Ui.applyDisplayMode also applies the accent setting (Look.applyAccent on main); then the whole frame is
                // built again so the rail, eyebrow and buttons show the new colour at once
                Ui.applyDisplayMode(a);
                a.rebuild("acc_" + idx);
                Toasts.show(a, "Accent colour: " + UiPrefs.ACCENT_NAMES[idx].toLowerCase(java.util.Locale.ROOT) + " (buttons, selected tabs)");
            });
            ui.lift(sw);
            LinearLayout.LayoutParams sl = new LinearLayout.LayoutParams(px(68) + 2 * kit.in, px(68) + 2 * kit.in);
            if (i > 0) sl.leftMargin = px(2) - 2 * kit.in;
            acc.addView(key("acc_" + i, sw), sl);
            swatches[i] = sw;
        }
        styleSwatches();
        LinearLayout accCard = kit.stackCard("Accent colour", "Buttons and the selected tab", acc);
        ((LinearLayout.LayoutParams) acc.getLayoutParams()).leftMargin = -kit.in - px(6); // the 56 px circles line up with the text
        kit.add(right, accCard, false);
        LinearLayout.LayoutParams rl = n ? new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                : SettingsKit.weight();
        if (n) rl.topMargin = px(14);
        else rl.leftMargin = px(28);
        two.addView(right.v, rl);
        kit.add(col, two, false);
        return start;
    }

    private void styleSwatches() {
        if (swatches == null) return;
        int on = UiPrefs.accent(a);
        for (int i = 0; i < swatches.length; i++) {
            Drawable colour = Look.oval(UiPrefs.ACCENT_COLORS[i]);
            Drawable face;
            if (i == on) {
                LayerDrawable l = new LayerDrawable(new Drawable[]{Look.oval(Look.TEXT), Look.oval(Look.CARD), colour});
                l.setLayerInset(1, px(3), px(3), px(3), px(3));
                l.setLayerInset(2, px(6), px(6), px(6), px(6));
                face = l;
            } else {
                LayerDrawable l = new LayerDrawable(new Drawable[]{colour});
                l.setLayerInset(0, px(6), px(6), px(6), px(6));
                face = l;
            }
            swatches[i].setBackground(Look.control(a, face, 34, Look.CARD, px(3), px(4)));
        }
    }

    private void homeRow(final String id, final int at, final int count) {
        final boolean shown = UiPrefs.homeRowShown(a, id);
        final String name = UiPrefs.homeRowName(id);
        Ui.dialog(a, name).setMessage("Rows show on Home in the order of this list.")
                .setItems(new CharSequence[]{shown ? "Hide from Home" : "Show on Home", "Move up", "Move down"}, (d, w) -> {
                            if (w == 0) {
                                UiPrefs.setHomeRowShown(a, id, !shown);
                                Toasts.show(a, name + (shown ? " is hidden from Home" : " is back on Home"), Toasts.OK);
                            } else if (UiPrefs.moveHomeRow(a, id, w == 1 ? -1 : 1)) {
                                Toasts.show(a, name + " moved " + (w == 1 ? "up" : "down"), Toasts.OK);
                            } else {
                                Toasts.show(a, name + " is already " + (w == 1 ? "first" : "last"));
                            }
                            a.renderBody("hr_" + id, false);
                        }).show();
    }
}
