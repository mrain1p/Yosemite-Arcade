package com.yosemite.arcade;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Plain logic of the game page's More from rows (GameMore draws them): which rows, in what order, and which to ask
 * RomM for now. The rows sit one under another: Recommended (RomM's similar games, read with the page), each
 * franchise (two at most), the series when it is not one of those, Made by (developer, else company), each of your
 * own collections holding the game, then the smart collections holding it (their list is read when the rows reach
 * them). Publisher and genre alone are left out: too broad to say much. No Android here.
 */
final class MoreRows {

    private MoreRows() { }

    static final String RECOMMENDED = "Recommended", FRANCHISE = "Franchise", SERIES = "Series", MADE_BY = "Made by",
            COLLECTION = "Your collection", SMART = "Smart collection";

    /** The step after your collections: the smart collections' list, read once, then their rows in its place. */
    static final String SMART_STEP = "smart";

    /** One row: its kind, the value it is about, and the list filter's parameter (null: Recommended, the step). */
    static final class Row {
        final String kind, name, param, value;

        Row(String kind, String name, String param, String value) {
            this.kind = kind;
            this.name = name;
            this.param = param;
            this.value = value;
        }

        /** "Franchise · Mario"; Recommended alone. */
        String title() { return name == null || name.isEmpty() ? kind : kind + " · " + name; }

        boolean step() { return SMART_STEP.equals(kind); }

        @Override public String toString() { return step() ? "(smart collections)" : title(); }
    }

    static final int MAX_FRANCHISES = 2;

    /** The rows for this game, in order, the smart collections' step last (asked for when the rows reach it). */
    static List<Row> plan(JSONObject rom, int romId, boolean similar, List<JSONObject> mine) {
        List<Row> out = new ArrayList<>();
        if (similar) out.add(new Row(RECOMMENDED, null, null, null));
        List<String> fr = GameFacts.meta(rom, "franchises");
        for (int i = 0; i < Math.min(MAX_FRANCHISES, fr.size()); i++) out.add(new Row(FRANCHISE, fr.get(i), "franchises", fr.get(i)));
        List<String> series = GameFacts.meta(rom, "collections"); // RomM's "collections" in a game's facts: its series
        if (!series.isEmpty() && !sameAsOne(series.get(0), fr)) out.add(new Row(SERIES, series.get(0), "collections", series.get(0)));
        List<String> devs = GameFacts.meta(rom, "developers");
        if (!devs.isEmpty()) out.add(new Row(MADE_BY, devs.get(0), "developers", devs.get(0)));
        else {
            List<String> cos = GameFacts.meta(rom, "companies");
            if (!cos.isEmpty()) out.add(new Row(MADE_BY, cos.get(0), "companies", cos.get(0)));
        }
        for (JSONObject c : mine) if (holds(c, romId))
            out.add(new Row(COLLECTION, RommApi.str(c, "name"), "collection_id", String.valueOf(c.optInt("id"))));
        out.add(new Row(SMART_STEP, null, null, null));
        return out;
    }

    /** The smart collections (RomM's list, each with its rom_ids) holding this game, as rows; none for no answer. */
    static List<Row> smart(JSONArray list, int romId) {
        List<Row> out = new ArrayList<>();
        for (int i = 0; list != null && i < list.length(); i++) {
            JSONObject c = list.optJSONObject(i);
            if (c != null && c.optInt("id") > 0 && holds(c, romId))
                out.add(new Row(SMART, RommApi.str(c, "name"), "smart_collection_id", String.valueOf(c.optInt("id"))));
        }
        return out;
    }

    private static boolean holds(JSONObject c, int romId) {
        JSONArray ids = c.optJSONArray("rom_ids");
        for (int i = 0; ids != null && i < ids.length(); i++) if (ids.optInt(i) == romId) return true;
        return false;
    }

    private static boolean sameAsOne(String s, List<String> in) {
        for (String x : in) if (x.trim().toLowerCase(Locale.ROOT).equals(s.trim().toLowerCase(Locale.ROOT))) return true;
        return false;
    }

    // ---- when each row is asked for ---------------------------------------------------------------------

    /** A row's state: not asked yet, asked, answered with games (shown), answered with none (left out), no answer. */
    static final int WAIT = 0, ASKING = 1, SHOWN = 2, EMPTY = 3, FAILED = 4;

    /**
     * Which rows to ask for now. seen: the lowest row that has come into view (-1: none yet); the page counts its
     * first row as seen, so Recommended and the row below it come with the page. Every row down to seen that waits is
     * asked, and one row ahead: the first row under seen that isn't left out, if it waits. Never more, so the rows
     * further down wait until the one above them comes into view. Re-run after every answer and every scroll.
     */
    static List<Integer> toAsk(int[] state, int seen) {
        List<Integer> out = new ArrayList<>();
        int s = Math.max(seen, 0);
        for (int i = 0; i <= s && i < state.length; i++) if (state[i] == WAIT) out.add(i);
        for (int i = s + 1; i < state.length; i++) {
            if (state[i] == EMPTY) continue; // left out: the next one is "the row below"
            if (state[i] == WAIT) out.add(i);
            break;
        }
        return out;
    }

    /** A row that got no answer says so; it is asked again when it comes into view again (was out, now in). */
    static boolean askAgain(int state, boolean wasInView, boolean inView) {
        return state == FAILED && inView && !wasInView;
    }
}
