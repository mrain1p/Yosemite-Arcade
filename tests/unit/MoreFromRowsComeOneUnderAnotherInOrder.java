package com.yosemite.arcade;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * A game page's More rows (MoreRows.plan) come one under another: Recommended first, then each franchise (two at
 * most), the series unless it is one of those, Made by (developer, else company), each of your own collections
 * holding the game, and last the smart collections holding it (read when the rows reach them). Publisher and genre
 * alone are not rows. Until 2026-12-12 these were chips over one row, only the first of each kind.
 */
public class MoreFromRowsComeOneUnderAnotherInOrder {

    private static JSONObject rom(String meta) throws Exception {
        return new JSONObject("{\"id\":7,\"metadatum\":" + meta + "}");
    }

    private static JSONObject coll(int id, String name, int... ids) throws Exception {
        JSONObject c = new JSONObject().put("id", id).put("name", name);
        JSONArray a = new JSONArray();
        for (int i : ids) a.put(i);
        return c.put("rom_ids", a);
    }

    private static String titles(List<MoreRows.Row> rows) {
        List<String> out = new ArrayList<>();
        for (MoreRows.Row r : rows) out.add(r.toString());
        return String.join(" | ", out);
    }

    public static void testTheWholeOrder() throws Exception {
        JSONObject r = rom("{\"franchises\":[\"Mario\",\"Mario Kart\",\"Third\"],\"collections\":[\"Super Mario\"],"
                + "\"developers\":[\"Nintendo EAD\",\"Other\"],\"companies\":[\"Nintendo\"],\"publishers\":[\"Nintendo\"],"
                + "\"genres\":[\"Platform\"]}");
        List<JSONObject> mine = Arrays.asList(coll(1, "Couch", 3, 7), coll(2, "Not it", 3), coll(3, "Party", 7));
        T.eq("Recommended | Franchise · Mario | Franchise · Mario Kart | Series · Super Mario | Made by · Nintendo EAD"
                        + " | Your collection · Couch | Your collection · Party | (smart collections)",
                titles(MoreRows.plan(r, 7, true, mine)), "every kind, in order; no publisher or genre row");
    }

    public static void testNoSimilarGamesNoRecommended() throws Exception {
        List<MoreRows.Row> rows = MoreRows.plan(rom("{\"franchises\":[\"Zelda\"]}"), 7, false, new ArrayList<JSONObject>());
        T.eq("Franchise · Zelda | (smart collections)", titles(rows), "the franchise comes first");
    }

    public static void testASeriesNamedAsAFranchiseIsOneRow() throws Exception {
        List<MoreRows.Row> rows = MoreRows.plan(rom("{\"franchises\":[\"Zelda\"],\"collections\":[\"zelda \"]}"), 7, false,
                new ArrayList<JSONObject>());
        T.eq("Franchise · Zelda | (smart collections)", titles(rows), "the same name twice is one row");
    }

    public static void testTheCompanyWhenNoDeveloper() throws Exception {
        List<MoreRows.Row> rows = MoreRows.plan(rom("{\"companies\":[\"Capcom\",\"Other\"]}"), 7, false, new ArrayList<JSONObject>());
        T.eq("Made by · Capcom | (smart collections)", titles(rows), "the first company");
        T.eq("companies", rows.get(0).param, "and its filter");
    }

    public static void testFilters() throws Exception {
        List<MoreRows.Row> rows = MoreRows.plan(rom("{\"franchises\":[\"A\"],\"collections\":[\"B\"],\"developers\":[\"C\"]}"),
                7, true, Arrays.asList(coll(12, "Mine", 7)));
        T.eq(null, rows.get(0).param, "Recommended is the similar games read with the page");
        T.eq("franchises", rows.get(1).param, "franchise");
        T.eq("collections", rows.get(2).param, "series: RomM's collections in a game's facts");
        T.eq("developers", rows.get(3).param, "made by");
        T.eq("collection_id", rows.get(4).param, "your collection, by id");
        T.eq("12", rows.get(4).value, "its id");
        T.yes(rows.get(5).step(), "the smart collections last");
    }

    public static void testSmartCollectionsHoldingTheGame() throws Exception {
        JSONArray list = new JSONArray().put(coll(4, "Recent", 7, 9)).put(coll(5, "Other", 9)).put(coll(6, "Also", 7));
        T.eq("Smart collection · Recent | Smart collection · Also", titles(MoreRows.smart(list, 7)), "only those holding it");
        T.eq("smart_collection_id", MoreRows.smart(list, 7).get(0).param, "by id");
        T.eq(0, MoreRows.smart(null, 7).size(), "no answer: none, never a row of its own");
    }
}
