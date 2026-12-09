package com.yosemite.arcade;

import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.TextUtils;
import android.text.style.ForegroundColorSpan;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.json.JSONObject;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;

/**
 * The game page's About this game: the description and facts, your own settings for it in RomM (status, rating,
 * difficulty, completion, now playing, backlog, hidden), its collections and the favorite heart, and values that open
 * the games sharing them. A change is sent to RomM in order (queueWrite) and the page read again. Main thread.
 */
final class GameAbout {

    private final GameActivity a;

    GameAbout(GameActivity a) { this.a = a; }

    // ---- about this game ----------------------------------------------------------------------------

    private static final String[] STATUS_LABELS = {"Not set", "Now playing", "Backlog", "Incomplete", "Finished", "100% done", "Retired", "Never playing"};
    private static final String[] STATUS_KEYS = {null, null, null, "incomplete", "finished", "completed_100", "retired", "never_playing"};

    private int statusIndex() {
        if (a.nowPlaying) return 1;
        if (a.backlogged) return 2;
        for (int i = 3; i < STATUS_KEYS.length; i++) if (STATUS_KEYS[i].equals(a.status)) return i;
        return 0;
    }

    void add() {
        final boolean narrow = Look.narrow(a); // upright: one fact per line, controls wrapping
        LinearLayout sec = a.section(Icons.I.INFO, Look.LAVENDER, "About this game",
                Device.say(a, "OK on any value shows the games that share it", "Tap a value for the games that share it"), false);
        LinearLayout card = new LinearLayout(a);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setClipChildren(false);
        card.setClipToPadding(false);
        card.setBackground(a.ui.round(LibraryUi.CARD, 24));
        int cp = a.ui.px(narrow ? 28 : 36);
        card.setPadding(cp, a.ui.px(30), cp, a.ui.px(30));
        LinearLayout.LayoutParams cl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        cl.leftMargin = a.ui.px(a.ui.edge());
        cl.rightMargin = a.ui.px(a.ui.edge());
        cl.topMargin = a.ui.px(16);
        sec.addView(card, cl);

        // description
        String summary = a.rom.isNull("summary") ? "" : a.rom.optString("summary", "").trim();
        if (!summary.isEmpty()) {
            card.addView(label("Description"));
            TextView t = a.ui.text(summary, 21, Look.SOFT, 400);
            t.setLineSpacing(0, 1.5f);
            LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(narrow ? ViewGroup.LayoutParams.MATCH_PARENT : a.ui.px(1500),
                    ViewGroup.LayoutParams.WRAP_CONTENT);
            tl.topMargin = a.ui.px(10);
            card.addView(t, tl);
            divider(card, 28, 20);
        }

        // you and this game: saved in RomM, the same on every device
        playedHead = new LinearLayout(a);
        playedHead.setGravity(Gravity.CENTER_VERTICAL);
        playedHead.addView(label("You and this game"));
        fillPlayed();
        card.addView(playedHead);
        LinearLayout mine = new LinearLayout(a); // upright: one row each, its value and a chevron at the right
        if (narrow) mine.setOrientation(LinearLayout.VERTICAL);
        mine.setClipChildren(false);
        mine.setClipToPadding(false);
        mine.addView(setting("Status", STATUS_LABELS[statusIndex()], "status", () -> pick("Status", STATUS_LABELS, statusIndex(), i -> {
            a.nowPlaying = i == 1;
            a.backlogged = i == 2;
            a.status = STATUS_KEYS[i];
            saveProps("Status: " + STATUS_LABELS[i]);
        })));
        String[] pct = new String[11];
        pct[0] = "Not set";
        for (int i = 1; i <= 10; i++) pct[i] = (i * 10) + "%";
        addChip(mine, setting("Completion", a.completion == 0 ? "Not set" : a.completion + "%", "completion", () -> pick("Completion", pct, Math.round(a.completion / 10f), i -> {
            a.completion = i * 10;
            saveProps(i == 0 ? "Completion cleared" : "Completion " + a.completion + "%");
        })));
        addChip(mine, setting("Rating", a.rating == 0 ? "Not rated" : a.rating + " / 10", "rating", () -> pick("Your rating", scale("Not rated"), a.rating, i -> {
            a.rating = i;
            saveProps(i == 0 ? "Rating cleared" : "Rated " + i + " / 10");
        })));
        addChip(mine, setting("Difficulty", a.difficulty == 0 ? "Not set" : a.difficulty + " / 10", "difficulty", () -> pick("Difficulty", scale("Not set"), a.difficulty, i -> {
            a.difficulty = i;
            saveProps(i == 0 ? "Difficulty cleared" : "Difficulty " + i + " / 10");
        })));
        int n = inCollections();
        addChip(mine, setting("Collections", n == 0 ? "Add" : n == 1 ? "1 collection" : n + " collections", "collections", this::pickCollections));
        LinearLayout.LayoutParams ml = narrow ? new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                : LibraryUi.wrap();
        ml.topMargin = a.ui.px(12) - a.in;
        ml.leftMargin = -a.in;
        if (narrow) ml.rightMargin = -a.in;
        card.addView(mine, ml);
        divider(card, 22, 28);

        // the facts: each value opens the games that share it
        List<View> cells = new ArrayList<>();
        facet(cells, "Genres", GameFacts.meta(a.rom, "genres"), "genres", "Genre");
        facet(cells, "Franchise", GameFacts.meta(a.rom, "franchises"), "franchises", "Franchise");
        facet(cells, "Series", GameFacts.meta(a.rom, "collections"), "collections", "Series");
        List<String> devs = GameFacts.meta(a.rom, "developers");
        if (!devs.isEmpty()) facet(cells, "Made by", devs, "developers", "Made by");
        else facet(cells, "Made by", GameFacts.meta(a.rom, "companies"), "companies", "Made by");
        facet(cells, "Published by", GameFacts.meta(a.rom, "publishers"), "publishers", "Published by");
        String players = GameFacts.players(a.rom);
        List<String> modes = GameFacts.meta(a.rom, "game_modes");
        if (!players.isEmpty() || !modes.isEmpty()) {
            String pc = GameFacts.playerCount(a.rom);
            String rest = TextUtils.join(", ", modes);
            View v = players.isEmpty() ? plain(rest)
                    : pc.isEmpty() ? plain(players + (rest.isEmpty() ? "" : " · " + rest))
                    : chipsPlus(chips(GameActivity.one(players), x -> "player_counts=" + Library.enc(pc), "Players"), rest);
            cells.add(cell("Players", v));
        }
        long released = GameFacts.released(a.rom);
        // RomM has no filter for one release year (only released_before_year), so the year is plain text here
        if (released > 0) cells.add(cell("Released", plain(GameFacts.utc("MMMM d, yyyy").format(new java.util.Date(released)))));
        List<String> regions = GameFacts.strings(a.rom.optJSONArray("regions"));
        List<String> langs = GameFacts.strings(a.rom.optJSONArray("languages"));
        if (!regions.isEmpty() || !langs.isEmpty()) {
            // the first region (with the first language) opens its games; the others are listed after it
            List<String> more = new ArrayList<>();
            if (regions.size() > 1) more.add(TextUtils.join(", ", regions.subList(1, regions.size())));
            if (langs.size() > (regions.isEmpty() ? 0 : 1)) more.add(TextUtils.join(", ", langs.subList(regions.isEmpty() ? 0 : 1, langs.size())));
            String rest = TextUtils.join(" · ", more);
            View v;
            if (regions.isEmpty()) v = chipsPlus(chips(GameActivity.one(langs.get(0)), x -> "languages=" + Library.enc(langs.get(0)), "Language"),
                    langs.size() > 1 ? TextUtils.join(", ", langs.subList(1, langs.size())) : "");
            else {
                final String region = regions.get(0);
                String shown = region + (langs.isEmpty() ? "" : " · " + langs.get(0));
                v = chipsPlus(chips(GameActivity.one(shown), x -> "regions=" + Library.enc(region), "Region"), rest.isEmpty() ? "" : "+ " + rest);
            }
            cells.add(cell("Region · language", v));
        }
        List<String> ages = GameFacts.ages(a.rom);
        if (!ages.isEmpty()) cells.add(cell("Age rating", plain(TextUtils.join(" · ", ages))));
        for (int i = 0; narrow && i < cells.size(); i++) { // upright: one fact to a line
            LinearLayout.LayoutParams ll = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            ll.topMargin = a.ui.px(i == 0 ? 0 : 24);
            card.addView(cells.get(i), ll);
        }
        LinearLayout line = null;
        for (int i = 0; !narrow && i < cells.size(); i++) {
            if (i % 3 == 0) {
                line = new LinearLayout(a);
                line.setClipChildren(false);
                line.setClipToPadding(false);
                LinearLayout.LayoutParams ll = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                ll.topMargin = a.ui.px(i == 0 ? 0 : 28);
                card.addView(line, ll);
            }
            LinearLayout.LayoutParams cl3 = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
            if (i % 3 != 0) cl3.leftMargin = a.ui.px(40);
            line.addView(cells.get(i), cl3);
        }
        while (line != null && line.getChildCount() < 3) {
            LinearLayout.LayoutParams fl = new LinearLayout.LayoutParams(0, 1, 1);
            fl.leftMargin = a.ui.px(40);
            line.addView(new View(a), fl);
        }

        // also known as · files · added (one line, 40 apart), then how it plays
        List<String> foot = new ArrayList<>();
        LinkedHashSet<String> aka = new LinkedHashSet<>(GameFacts.strings(a.rom.optJSONArray("alternative_names")));
        JSONObject igdb = a.rom.optJSONObject("igdb_metadata");
        if (igdb != null) aka.addAll(GameFacts.strings(igdb.optJSONArray("alternative_names")));
        aka.remove(RommApi.str(a.rom, "name"));
        String akaLine = aka.isEmpty() ? "" : "Also known as " + TextUtils.join(", ", new ArrayList<>(aka).subList(0, Math.min(4, aka.size())));
        String files = GameFacts.files(a.rom);
        if (!files.isEmpty()) foot.add(files);
        long added = StreamScreens.isoTime(RommApi.str(a.rom, "created_at"));
        if (added > 0) foot.add("Added to your library " + new java.text.SimpleDateFormat("MMM d, yyyy", Locale.US).format(new java.util.Date(added)));
        if (cells.size() > 0) divider(card, 28, 18);
        LinearLayout footRow = new LinearLayout(a);
        footRow.setGravity(Gravity.CENTER_VERTICAL);
        if (narrow) footRow.setOrientation(LinearLayout.VERTICAL); // upright: one under the other, wrapping
        if (!akaLine.isEmpty()) {
            TextView akaText = a.ui.text(akaLine, 18, LibraryUi.DIM, 400);
            if (narrow) akaText.setMaxLines(2);
            else {
                akaText.setSingleLine(true);
                akaText.setMaxWidth(a.ui.px(900)); // the board's line: left to right, 40 apart; a long list of names is cut, not the rest
            }
            akaText.setEllipsize(TextUtils.TruncateAt.END);
            footRow.addView(akaText, LibraryUi.wrap());
        }
        for (String s : foot) {
            TextView t = a.ui.text(s, 18, LibraryUi.DIM, 400);
            t.setSingleLine(!narrow);
            LinearLayout.LayoutParams l = LibraryUi.wrap();
            if (footRow.getChildCount() > 0) {
                if (narrow) l.topMargin = a.ui.px(8);
                else l.leftMargin = a.ui.px(40);
            }
            footRow.addView(t, l);
        }
        if (footRow.getChildCount() > 0) card.addView(footRow, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        TextView how = a.ui.text(a.howLine(), 18, LibraryUi.DIM, 400);
        LinearLayout.LayoutParams hl = LibraryUi.wrap();
        if (footRow.getChildCount() > 0) hl.topMargin = a.ui.px(12);
        card.addView(how, hl);
        a.page.addView(sec);
    }

    private LinearLayout playedHead; // "YOU AND THIS GAME  ⏱ 12 h played · last tonight"

    /** The play-time part of the "You and this game" line (play time arrives after the page is up). */
    void fillPlayed() {
        if (playedHead == null || a.rom == null) return;
        while (playedHead.getChildCount() > 1) playedHead.removeViewAt(1);
        String played = playedLine();
        if (played.isEmpty()) return;
        ImageView clock = a.ui.iconView(Icons.I.CLOCK, Look.LAVENDER, 16);
        LinearLayout.LayoutParams kl = new LinearLayout.LayoutParams(a.ui.px(16), a.ui.px(16));
        kl.leftMargin = a.ui.px(14);
        playedHead.addView(clock, kl);
        TextView pl = a.ui.text("", 17, LibraryUi.MUTED, 400);
        pl.setText(boldFirst(played));
        LinearLayout.LayoutParams pll = LibraryUi.wrap();
        pll.leftMargin = a.ui.px(6);
        playedHead.addView(pl, pll);
    }

    /** Caps labels in the About card: 17/700, spaced, dim. */
    private TextView label(String s) {
        TextView t = a.ui.text(s, 17, LibraryUi.DIM, 700);
        Look.caps(t, .14f);
        return t;
    }

    /** A line across the card: `above` and `below` it (design px). */
    private void divider(LinearLayout card, float above, float below) {
        View d = new View(a);
        d.setBackgroundColor(Look.HBAR_LINE);
        LinearLayout.LayoutParams l = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, a.ui.px(1)));
        l.topMargin = a.ui.px(above);
        l.bottomMargin = a.ui.px(below);
        card.addView(d, l);
    }

    /** Chips, then plain text with the rest (other regions, game modes) beside them, up to two lines. */
    private View chipsPlus(View chips, String rest) {
        if (rest == null || rest.isEmpty()) return chips;
        boolean narrow = Look.narrow(a); // upright: the rest goes under the chips
        LinearLayout row = new LinearLayout(a);
        row.setGravity(Gravity.CENTER_VERTICAL);
        if (narrow) {
            row.setOrientation(LinearLayout.VERTICAL);
            row.setGravity(Gravity.START);
        }
        row.setClipChildren(false);
        row.setClipToPadding(false);
        row.addView(chips, LibraryUi.wrap());
        TextView t = a.ui.text(rest, 18, LibraryUi.MUTED, 400);
        t.setMaxLines(2);
        t.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams l = narrow ? new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                : new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
        if (narrow) {
            l.leftMargin = a.in;
            l.topMargin = a.ui.px(4) - a.in;
        } else l.leftMargin = a.ui.px(10) - a.in;
        row.addView(t, l);
        return row;
    }

    void addChip(ViewGroup row, View v) {
        ViewGroup.LayoutParams p = v.getLayoutParams();
        LinearLayout.LayoutParams l = p instanceof LinearLayout.LayoutParams ? (LinearLayout.LayoutParams) p : LibraryUi.wrap();
        l.leftMargin = row instanceof FlowRow ? 0 : a.ui.px(10) - 2 * a.in; // a wrapping row keeps its own gaps
        row.addView(v, l);
    }

    /** "12 h played · last tonight" with "12 h" 18 bold. */
    private CharSequence boldFirst(String s) {
        SpannableStringBuilder sb = new SpannableStringBuilder(s);
        int sp = s.indexOf(" played");
        if (sp > 0) {
            sb.setSpan(new Look.FontSpan(Look.font(700), a.ui.px(18)), 0, sp, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            sb.setSpan(new ForegroundColorSpan(Look.TEXT), 0, sp, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        return sb;
    }

    /** "12 h played · last tonight" (what RomM knows of it). */
    private String playedLine() {
        List<String> parts = new ArrayList<>();
        long ms = a.playedMs;
        if (ms > 0) {
            long min = ms / 60_000L;
            parts.add((min < 60 ? Math.max(1, min) + " min" : Math.round(min / 60.0) + " h") + " played");
        }
        JSONObject u = a.rom.optJSONObject("rom_user");
        long last = u == null || u.isNull("last_played") ? 0 : StreamScreens.isoTime(u.optString("last_played"));
        if (last > 0) parts.add("last " + GameFacts.friendly(last, false).replaceFirst(", .*$", ""));
        return TextUtils.join(" · ", parts);
    }

    /** "Status  Now playing": a chip that opens the choice. */
    private View setting(String label, String value, String key, Runnable click) {
        if (Look.narrow(a)) {
            View r = a.ui.valueRow(label, null, value, click);
            r.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            a.holdForMore(r);
            a.name(r, key);
            return r;
        }
        TextView t = a.ui.chipI(null, "", LibraryUi.C_46, click);
        a.ui.chipLabel(t, label, value);
        a.holdForMore(t);
        a.name(t, key);
        return t;
    }

    private interface Filter { String of(String value); }

    private void facet(List<View> cells, String title, List<String> values, final String param, String what) {
        if (values.isEmpty()) return;
        cells.add(cell(title, chips(values.subList(0, Math.min(3, values.size())), v -> param + "=" + Library.enc(v), what)));
    }

    private View cell(String title, View content) {
        LinearLayout c = new LinearLayout(a);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setClipChildren(false);
        c.setClipToPadding(false);
        c.addView(label(title));
        LinearLayout.LayoutParams l = LibraryUi.wrap();
        l.topMargin = a.ui.px(10) - (content instanceof TextView ? 0 : a.in);
        if (!(content instanceof TextView)) l.leftMargin = -a.in;
        c.addView(content, l);
        return c;
    }

    /** A plain value: 20, one 46 high line like the chips beside it. */
    private View plain(String s) {
        TextView t = a.ui.text(s, 20, Look.SOFT, 400);
        t.setGravity(Gravity.CENTER_VERTICAL);
        t.setMinHeight(a.ui.px(46));
        return t;
    }

    /** Values you can press: 46 high, 19 text, a dim chevron (the board's facet chips). */
    private View chips(List<String> values, Filter f, final String what) {
        // upright: the values wrap onto more lines
        ViewGroup row = Look.narrow(a) ? new FlowRow(a, a.ui.px(10) - 2 * a.in, a.ui.px(10) - 2 * a.in) : new LinearLayout(a);
        row.setClipChildren(false);
        row.setClipToPadding(false);
        for (final String v : values) {
            final String filter = f.of(v);
            TextView c = a.ui.chipI(null, v, LibraryUi.C_46, () -> a.startActivity(GamesActivity.all(a, v, what, filter, "name")));
            c.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, a.ui.px(19));
            c.setPadding(a.ui.px(18) + a.in, 0, a.ui.px(14) + a.in, 0);
            c.setCompoundDrawables(null, null, Icons.draw(Icons.I.CHEV, LibraryUi.DIM, a.ui.px(18)), null);
            c.setCompoundDrawablePadding(a.ui.px(6));
            c.setMaxWidth(a.ui.px(460));
            a.holdForMore(c);
            a.name(c, "facet:" + filter);
            if (row.getChildCount() == 0) row.addView(c); else addChip(row, c);
        }
        return row;
    }

    private static String[] scale(String zero) {
        String[] s = new String[11];
        s[0] = zero;
        for (int i = 1; i <= 10; i++) s[i] = i + " / 10";
        return s;
    }

    interface Picked { void at(int i); }

    private void pick(String title, String[] items, int current, Picked p) {
        Ui.dialog(a, title)
                .setSingleChoiceItems(items, Math.max(0, Math.min(current, items.length - 1)), (dlg, which) -> { dlg.dismiss(); p.at(which); })
                .setFooter("Pick", "Keep as it is")
                .show();
    }

    int inCollections() {
        int n = 0;
        for (JSONObject c : a.myCollections) if (GameData.has(c.optJSONArray("rom_ids"), a.romId)) n++;
        return n;
    }

    void pickCollections() {
        final Store.Server sv = a.store.active();
        if (a.myCollections.isEmpty()) { // none yet: make the first one, with this game in it
            if (sv != null) QuickActions.newCollection(a, sv, a.romId, () -> a.load(false));
            return;
        }
        // the list as it is now: a refresh while the dialog is open may swap or empty myCollections
        final List<JSONObject> list = new ArrayList<>(a.myCollections);
        final String[] names = new String[list.size()];
        final boolean[] inIt = new boolean[names.length];
        for (int i = 0; i < names.length; i++) {
            names[i] = RommApi.str(list.get(i), "name");
            inIt[i] = GameData.has(list.get(i).optJSONArray("rom_ids"), a.romId);
        }
        final boolean[] was = inIt.clone();
        final boolean[] saved = {false};
        // the board's tick list: OK ticks, Done or Back saves and closes; "New collection…" kept (answer 11)
        final Runnable save = () -> {
            if (saved[0]) return;
            saved[0] = true;
            for (int i = 0; i < names.length; i++) {
                if (inIt[i] == was[i]) continue;
                int id = list.get(i).optInt("id");
                sendThenReload(inIt[i] ? "POST" : "DELETE", "/api/collections/" + id + "/roms",
                        "{\"rom_ids\":[" + a.romId + "]}", (inIt[i] ? "Added to " : "Removed from ") + names[i]);
            }
        };
        Ui.dialog(a, "Collections")
                .setMultiChoiceItems(names, inIt, (d, w, on) -> inIt[w] = on)
                .setPositiveButton("Done", (d, w) -> save.run())
                .setNeutralButton("New collection…", (d, w) -> {
                    save.run();
                    if (sv != null) QuickActions.newCollection(a, sv, a.romId, () -> a.load(false));
                })
                .setOnCancelListener(d -> save.run())
                .show();
    }

    void toggleFavorite() {
        a.favorite = !a.favorite;
        Favorites.forget(); // read again for the hearts on covers
        QuickActions.stale();
        a.render(false);
        final boolean add = a.favorite;
        final int known = a.favoritesId;
        final Store.Server s = a.store.active();
        final String method = add ? "POST" : "DELETE", body = "{\"rom_ids\":[" + a.romId + "]}";
        // no Favorites collection yet (a new account): the first heart makes it, then the game goes in
        queueWrite(() -> {
            int id = known > 0 ? known : Favorites.ensure(s);
            RommApi.Reply r = id <= 0 ? new RommApi.Reply(id, "no Favorites collection") : Library.send(s, method, "/api/collections/" + id + "/roms", body);
            Favorites.forget(); // ensure() learnt the collection from before this change: read it again for the hearts on covers
            return r;
        }, method + " /api/collections/" + (known > 0 ? String.valueOf(known) : "(Favorites)") + "/roms",
                add ? "Added to favorites" : "Removed from favorites");
    }

    /** Your settings for this game, as RomM's own game page saves them (PUT /api/roms/{id}/props). */
    void saveProps(String done) {
        a.render(false);
        try {
            JSONObject o = new JSONObject();
            o.put("now_playing", a.nowPlaying);
            o.put("backlogged", a.backlogged);
            o.put("hidden", a.hidden);
            o.put("rating", a.rating);
            o.put("difficulty", a.difficulty);
            o.put("completion", a.completion);
            o.put("status", a.status == null ? JSONObject.NULL : a.status);
            sendThenReload("PUT", "/api/roms/" + a.romId + "/props", o.toString(), done);
        } catch (Exception ignored) { }
    }

    private void sendThenReload(String method, String path, String json, String done) {
        final Store.Server s = a.store.active();
        queueWrite(() -> Library.send(s, method, path, json), method + " " + path, done);
    }

    private int pendingWrites; // main thread: changes sent and not answered yet

    /**
     * A change to RomM, on the one writer thread, so quick presses reach RomM in the order they were made. The page
     * is read again once the last one is answered (not in between, when RomM holds only some of them), and the last
     * one's success is the toast; every failure says so.
     */
    private void queueWrite(final java.util.concurrent.Callable<RommApi.Reply> send, final String what, final String done) {
        pendingWrites++;
        Library.WRITES.execute(() -> {
            RommApi.Reply r;
            try { r = send.call(); } catch (Exception e) { r = null; }
            final boolean ok = r != null && r.ok();
            DebugLog.add(a, ok ? DebugLog.EVENT : DebugLog.ERROR, "Game page: " + what + " -> " + (r == null ? "no server" : r.code));
            a.runOnUiThread(() -> {
                pendingWrites--;
                if (a.isFinishing() || a.isDestroyed()) { // the page is gone: only a failure is worth saying (on the screen in front)
                    if (!ok) Toasts.show(a, "Couldn't save that to your server", Toasts.WARN);
                    return;
                }
                if (!ok) Toasts.show(a, "Couldn't save that to your server", Toasts.WARN);
                else if (pendingWrites == 0) Toasts.show(a, done, Toasts.OK);
                if (pendingWrites == 0) a.load(false);
            });
        });
    }
}
