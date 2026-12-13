package com.yosemite.arcade;

import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.Locale;

/**
 * The game page's last sections: its other versions (pick one, open one) and the More rows under them, one under
 * another (Recommended, each franchise, the series, Made by, your collections, smart collections: MoreRows), each
 * asked for when the row above it comes into view. Built from what the page read (GameData) and the rows' answers
 * (kept in GameActivity.shelves); a refresh draws them again in place. Main thread.
 */
final class GameMore {

    private final GameActivity a;

    GameMore(GameActivity a) { this.a = a; }

    // ---- other versions -------------------------------------------------------------------------------

    /** The ··· menu's "Other versions": every copy of this game by region and size; picking one opens its page. */
    void pickVersion() {
        final List<JSONObject> all = new ArrayList<>();
        all.add(a.rom);
        if (a.versionDetails != null) all.addAll(a.versionDetails);
        else {
            JSONArray sib = a.rom.optJSONArray("sibling_roms");
            for (int i = 0; sib != null && i < sib.length(); i++) if (sib.optJSONObject(i) != null) all.add(sib.optJSONObject(i));
        }
        String[] labels = new String[all.size()], notes = new String[all.size()];
        Icons.Icon[] icons = new Icons.Icon[all.size()];
        for (int i = 0; i < all.size(); i++) {
            JSONObject o = all.get(i);
            List<String> regions = GameFacts.strings(o.optJSONArray("regions"));
            String file = RommApi.str(o, "fs_name_no_ext");
            labels[i] = regions.isEmpty() ? file.isEmpty() ? RommApi.str(o, "name") : file : TextUtils.join(", ", regions);
            String size = GameFacts.size(o.optLong("fs_size_bytes"));
            notes[i] = i == 0 ? "this one" : !regions.isEmpty() && !file.isEmpty() ? file : size.isEmpty() ? null : size;
            icons[i] = Icons.I.DISC;
        }
        Ui.dialog(a, "Other versions").setSubtitle("The same game in other regions and files. Each keeps its own saves.")
                .setItems(labels, icons, (d, w) -> {
                    int id = all.get(w).optInt("id");
                    if (w > 0 && id > 0) Library.openPage(a, id);
                })
                .setItemNotes(notes).show();
    }

    LinearLayout versionsItems;

    void versions() {
        versionsItems = null;
        JSONArray sib = a.rom.optJSONArray("sibling_roms");
        if (sib == null || sib.length() == 0) return;
        LinearLayout sec = a.section(Icons.I.DISC, Look.AMBER, "Other versions", "the same game, other regions and files", true);
        versionsItems = a.strip(sec);
        a.page.addView(sec);
        fillVersions();
    }

    void fillVersions() {
        if (versionsItems == null) return;
        versionsItems.removeAllViews();
        List<JSONObject> all = new ArrayList<>();
        all.add(a.rom);
        if (a.versionDetails != null) all.addAll(a.versionDetails);
        else {
            JSONArray sib = a.rom.optJSONArray("sibling_roms");
            for (int i = 0; sib != null && i < sib.length(); i++) if (sib.optJSONObject(i) != null) all.add(sib.optJSONObject(i));
        }
        for (JSONObject o : all) {
            final int id = o.optInt("id");
            Library.Game g = Library.Game.from(o);
            g.versions = 1; // the "N versions" mark would say what this row already shows
            if (g.cover.isEmpty() && id == a.romId) g.cover = a.rom.isNull("path_cover_large") ? "" : a.rom.optString("path_cover_large", "");
            List<String> regions = GameFacts.strings(o.optJSONArray("regions"));
            String size = GameFacts.size(o.optLong("fs_size_bytes"));
            String first = regions.isEmpty() ? RommApi.str(o, "fs_name_no_ext") : TextUtils.join(", ", regions);
            if (!size.isEmpty()) first = first + (first.isEmpty() ? "" : " · ") + size;
            String second = Marks.page(Library.marks(o.optJSONArray("regions"), o.optJSONArray("languages")), UiPrefs.coverLanguage(a));
            boolean now = id == a.romId;
            Runnable open = now ? () -> { if (a.firstFocus != null) a.firstFocus.requestFocus(); }
                    : () -> Library.openPage(a, id);
            // hold OK: this page's ··· on "Now", the quick menu of that version on the others
            View c = a.gameCover(g, first, second, now ? "Now" : null, open, !now, "ver");
            a.add(versionsItems, c, 24);
        }
    }

    // ---- more from --------------------------------------------------------------------------------------

    // The rows one under another (MoreRows.plan), each its own section on the page, hidden until RomM answered it with
    // games (an empty answer leaves it out). Asked for one row ahead of what has come into view (MoreRows.toAsk).
    // rows, slots and wasIn go together, by index; they belong to the page drawn last.
    private final List<MoreRows.Row> rows = new ArrayList<>();
    private final List<LinearLayout> slots = new ArrayList<>();
    private final List<Boolean> wasIn = new ArrayList<>();
    private int seen = -1;              // the lowest row that has come into view, this drawing
    private LinearLayout drawnOn;       // the page they were drawn on
    private boolean checkPosted;
    // kept for this game through a redraw (a refresh, a turn), forgotten for another game (reset)
    private final Set<String> asking = new HashSet<>(); // filters asked for and not answered yet
    private List<MoreRows.Row> smartRows; // the smart collections holding the game; null: not read yet
    private boolean smartAsking;

    /** Another game's page in this one (GameActivity.onNewIntent): nothing of the last game's rows is kept. */
    void reset() {
        asking.clear();
        smartRows = null;
        smartAsking = false;
    }

    void moreFrom() {
        rows.clear();
        slots.clear();
        wasIn.clear();
        seen = -1;
        drawnOn = a.page;
        for (MoreRows.Row r : MoreRows.plan(a.rom, a.romId, !a.similar.isEmpty(), a.myCollections)) {
            if (r.step() && smartRows != null) { for (MoreRows.Row s : smartRows) addRow(s); }
            else addRow(r);
        }
        for (int i = 0; i < rows.size(); i++) draw(i);
        final LinearLayout mine = a.page;
        // a row filled, the saves above it in, the phone turned: what is in view may have changed
        mine.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> { if (mine == a.page) postCheck(); });
        postCheck();
    }

    private void addRow(MoreRows.Row r) {
        LinearLayout slot = new LinearLayout(a);
        slot.setOrientation(LinearLayout.VERTICAL);
        slot.setClipChildren(false);
        slot.setClipToPadding(false);
        slot.setTag("row"); // the page's section: Up and Down step between rows, each remembers its item
        slot.setVisibility(View.GONE);
        LinearLayout.LayoutParams l = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        l.topMargin = a.ui.px(30);
        a.page.addView(slot, l);
        rows.add(r);
        slots.add(slot);
        wasIn.add(false);
    }

    private static String filter(MoreRows.Row r) { return r.param == null ? null : r.param + "=" + Library.enc(r.value); }

    private int state(MoreRows.Row r) {
        if (MoreRows.RECOMMENDED.equals(r.kind)) return a.similar.isEmpty() ? MoreRows.EMPTY : MoreRows.SHOWN;
        if (r.step()) return smartRows != null ? MoreRows.EMPTY : smartAsking ? MoreRows.ASKING : MoreRows.WAIT;
        String f = filter(r);
        if (asking.contains(f)) return MoreRows.ASKING;
        GameData.Shelf s = a.shelves.get(f);
        return s == null ? MoreRows.WAIT : s.failed ? MoreRows.FAILED : s.games.isEmpty() ? MoreRows.EMPTY : MoreRows.SHOWN;
    }

    /** What is in view now: rows that come into view count as seen, a failed one coming back is asked again, and
     *  the rows MoreRows.toAsk names are asked for. */
    private void postCheck() {
        if (checkPosted || a.page == null) return;
        checkPosted = true;
        a.page.post(() -> { checkPosted = false; check(); });
    }

    void check() {
        ScrollView sv = a.scroll();
        if (drawnOn == null || drawnOn != a.page || sv == null || !Ui.alive(a) || a.rom == null) return;
        int top = sv.getScrollY(), bottom = top + sv.getHeight();
        int[] st = new int[rows.size()];
        for (int i = 0; i < rows.size(); i++) {
            st[i] = state(rows.get(i));
            LinearLayout slot = slots.get(i);
            boolean in = slot.getVisibility() == View.VISIBLE && slot.getHeight() > 0
                    && slot.getTop() < bottom && slot.getBottom() > top;
            if (MoreRows.askAgain(st[i], wasIn.get(i), in)) { ask(i); st[i] = MoreRows.ASKING; }
            wasIn.set(i, in);
            if (in) seen = Math.max(seen, i);
        }
        for (int i : MoreRows.toAsk(st, seen)) ask(i);
    }

    private void ask(final int i) {
        final MoreRows.Row r = rows.get(i);
        final int rid = a.romId;
        final String b = a.base;
        if (r.step()) {
            smartAsking = true;
            Work.NET.execute(() -> {
                final JSONArray list = Library.array(b + "/api/collections/smart");
                a.runOnUiThread(() -> {
                    if (!Ui.alive(a) || rid != a.romId) return; // another game's page by now
                    smartAsking = false;
                    if (list == null) DebugLog.add(a, DebugLog.EVENT, "Game page: smart collections not read: left out");
                    smartRows = MoreRows.smart(list, rid); // (none on no answer: never asked again in a loop)
                    int at = indexOfStep();
                    if (at < 0) return; // drawn again meanwhile: that drawing read them
                    a.page.removeView(slots.get(at));
                    rows.remove(at);
                    slots.remove(at);
                    wasIn.remove(at);
                    for (MoreRows.Row s : smartRows) addRow(s); // at the page's end, under everything in view
                    postCheck();
                });
            });
            return;
        }
        final String f = filter(r);
        if (!asking.add(f)) return;
        if (slots.get(i).getVisibility() == View.VISIBLE) a.keepFocus(() -> draw(i)); // a failed row asked again says so in its place
        Work.NET.execute(() -> {
            final GameData.Shelf got = GameData.shelf(b, f, rid);
            a.runOnUiThread(() -> {
                if (!Ui.alive(a) || rid != a.romId) return; // another game's page by now
                asking.remove(f);
                a.shelves.put(f, got);
                // (by finger once no hand is on the page; the row comes in under what is in view, so nothing moves)
                a.afterHandsOff("more:" + f, () -> {
                    if (!Ui.alive(a) || rid != a.romId) return;
                    int at = indexOf(f);
                    if (at >= 0) a.keepFocus(() -> draw(at));
                    postCheck();
                });
            });
        });
    }

    private int indexOf(String f) {
        for (int i = 0; i < rows.size(); i++) if (f.equals(filter(rows.get(i)))) return i;
        return -1;
    }

    private int indexOfStep() {
        for (int i = 0; i < rows.size(); i++) if (rows.get(i).step()) return i;
        return -1;
    }

    /** Row i as it stands: its covers, "didn't answer", or nothing (not answered yet, or no other games). */
    private void draw(int i) {
        final MoreRows.Row r = rows.get(i);
        LinearLayout slot = slots.get(i);
        int st = state(r);
        String f = filter(r);
        GameData.Shelf s = f == null ? null : a.shelves.get(f);
        boolean again = st == MoreRows.ASKING && s != null && s.failed; // asked again: it keeps its place meanwhile
        boolean had = slot.hasFocus(); // (on Try again: the row's first cover takes it, or the row above when it goes)
        if (st != MoreRows.SHOWN && st != MoreRows.FAILED && !again) {
            slot.removeAllViews();
            slot.setVisibility(View.GONE);
            if (had) for (int k = i - 1; k >= 0; k--) if (slots.get(k).getVisibility() == View.VISIBLE && first(slots.get(k)) != null) {
                take(first(slots.get(k)));
                break;
            }
            return;
        }
        // the row keeps its height while it is drawn again: the page (at its end) would otherwise shrink and jump up
        slot.setMinimumHeight(Math.max(slot.getMinimumHeight(), slot.getHeight()));
        slot.removeAllViews();
        boolean rec = MoreRows.RECOMMENDED.equals(r.kind);
        int total = rec ? a.similar.size() : s.total > 0 ? Math.max(0, s.total - 1) : s.games.size(); // not counting this game
        String hint = rec ? "games like this one on your server" : st == MoreRows.SHOWN ? LibraryUi.games(total) : null;
        LinearLayout sec = a.section(iconOf(r.kind), colourOf(r.kind), r.title(), hint, true);
        ((LinearLayout.LayoutParams) sec.getLayoutParams()).topMargin = 0; // (the slot keeps the gap)
        oneLineTitle(sec);
        LinearLayout items = a.strip(sec);
        slot.addView(sec);
        slot.setVisibility(View.VISIBLE);
        if (rec) {
            for (Library.Game g : a.similar) a.add(items, moreCover(g, "rec"), 24);
            return;
        }
        if (st != MoreRows.SHOWN) {
            // said once: it counts as in view now, so only coming back into view asks again (never at once, in a loop)
            if (st == MoreRows.FAILED) wasIn.set(i, true);
            LinearLayout line = new LinearLayout(a);
            line.setGravity(Gravity.CENTER_VERTICAL);
            line.setClipChildren(false);
            line.setClipToPadding(false);
            TextView t = a.ui.text(again ? "Asking your server again…" : "Your server didn't answer.", 19, LibraryUi.MUTED, 400);
            t.setPadding(a.in, 0, 0, 0);
            line.addView(t);
            // something to stand on: with the remote a row of words alone can't be reached, so it would never come into
            // view, and the rows under it would never be asked for; OK asks again now
            TextView retry = a.ui.chipI(Icons.I.UPDATE, "Try again", LibraryUi.C_46, () -> { int at = indexOf(f); if (at >= 0) ask(at); });
            a.name(retry, "more:retry:" + f);
            LinearLayout.LayoutParams rl = (LinearLayout.LayoutParams) retry.getLayoutParams(); // (its own height)
            rl.leftMargin = a.ui.px(18) - a.in;
            line.addView(retry, rl);
            LinearLayout.LayoutParams ll = LibraryUi.wrap();
            ll.topMargin = a.ui.px(6);
            ll.bottomMargin = a.ui.px(6);
            items.addView(line, ll);
            return;
        }
        String key = "more:" + f; // (the row in the key: the same game can sit in two rows)
        for (int k = 0; k < Math.min(7, s.games.size()); k++) a.add(items, moreCover(s.games.get(k), key), 24);
        if (s.total < 0 || total > Math.min(7, s.games.size())) {
            View all = a.ui.viewAll("All", s.total > 0 ? String.format(Locale.US, "%,d", total) : null, 202, 272, 14,
                    () -> a.startActivity(GamesActivity.all(a, r.name, r.kind, f, "name")));
            a.name(all, "more:all:" + f);
            LinearLayout.LayoutParams l = new LinearLayout.LayoutParams(a.ui.px(202), a.ui.px(272));
            l.topMargin = a.in;
            l.leftMargin = a.ui.px(24) - a.in;
            items.addView(all, l);
        }
        if (had && !slot.hasFocus() && first(slot) != null) take(first(slot));
    }

    /** The focus moves to v as a row changed shape under it: the page follows it once laid out (keepFocus doesn't). */
    private void take(final View v) {
        v.requestFocus();
        v.post(() -> { if (v.isFocused()) a.reveal(v); });
    }

    private static View first(View row) {
        for (View v : row.getFocusables(View.FOCUS_RIGHT)) if (v != row && v.isFocusable() && !(v instanceof android.widget.HorizontalScrollView)) return v;
        return null;
    }

    /** A long name ("Made by · Nintendo Entertainment Analysis & Development") ends in an ellipsis on one line. */
    private static void oneLineTitle(LinearLayout sec) {
        View head = sec.getChildAt(0);
        if (!(head instanceof LinearLayout) || ((LinearLayout) head).getChildCount() < 2) return;
        View t = ((LinearLayout) head).getChildAt(1);
        if (!(t instanceof TextView)) return;
        ((TextView) t).setSingleLine(true);
        ((TextView) t).setEllipsize(TextUtils.TruncateAt.END);
    }

    private static Icons.Icon iconOf(String kind) {
        switch (kind) {
            case MoreRows.RECOMMENDED: return Icons.I.SPARKLE;
            case MoreRows.FRANCHISE: return Icons.I.STAR;
            case MoreRows.SERIES: return Icons.I.BOOK;
            case MoreRows.MADE_BY: return Icons.I.PAD;
            case MoreRows.SMART: return Icons.I.FILTER;
            default: return Icons.I.BOOKMARKS;
        }
    }

    private static int colourOf(String kind) {
        switch (kind) {
            case MoreRows.RECOMMENDED: return Look.LAVENDER;
            case MoreRows.FRANCHISE: return Look.AMBER;
            case MoreRows.SERIES: return Look.BLUE;
            case MoreRows.MADE_BY: return Look.BLUE;
            default: return Look.PINK;
        }
    }

    private View moreCover(final Library.Game g, String row) {
        String how = Library.how(g.platform).cover(Device.here(a));
        String marks = Marks.page(g.marks, UiPrefs.coverLanguage(a));
        String second = marks.isEmpty() ? how : how.isEmpty() ? marks : marks + " · " + how;
        return a.gameCover(g, UiPrefs.coverTitles(a) ? g.name : null, second, null, () -> Library.openPage(a, g.id),
                true, row);
    }
}
