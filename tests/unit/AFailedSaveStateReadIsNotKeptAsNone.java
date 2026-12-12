package com.yosemite.arcade;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.List;

/**
 * GameData.streamStates: which of a streamed game's save states a stream can start from. When RomM doesn't say (no
 * answer, a server error) that is not known, never "none": the lists don't keep Play for it (LibraryFeed.resumes) and
 * a refreshed game page keeps the save states it showed. Review 2026-12-12 (library-signin 4): a failed read was
 * taken as no save state, so lists said Play and a refresh dropped "Your save states".
 */
public final class AFailedSaveStateReadIsNotKeptAsNone {

    private static JSONArray states() throws Exception {
        return new JSONArray().put(new JSONObject().put("id", 1).put("updated_at", "2026-12-01T10:00:00"))
                .put(new JSONObject().put("id", 2).put("updated_at", "2026-12-02T10:00:00"));
    }

    private static List<JSONObject> read(final int code, final String body, StringBuilder asked) throws Exception {
        try (Web web = new Web(x -> Web.send(x, code, "application/json", body.getBytes("UTF-8")))) {
            List<JSONObject> out = GameData.streamStates(web.base, 7, states());
            if (asked != null) asked.append(web.asked);
            return out;
        }
    }

    public static void testAServerErrorIsNotKnown() throws Exception {
        T.eq(null, read(500, "{}", null), "RomM failed: not known");
    }

    public static void testARefusalIsNotKnown() throws Exception {
        T.eq(null, read(401, "{}", null), "signed out: not known");
    }

    public static void testWhatRommOffersIsKnown() throws Exception {
        StringBuilder asked = new StringBuilder();
        List<JSONObject> got = read(200, "{\"pickable\":[1]}", asked);
        T.eq(1, got.size(), "one state offered");
        T.eq(1, got.get(0).optInt("id"), "that one");
        T.eq("[GET /api/streaming/states/7]", asked.toString(), "one ask");
    }

    public static void testNoneOfferedIsNone() throws Exception {
        T.yes(read(200, "{\"pickable\":[]}", null).isEmpty(), "RomM said none: none");
    }

    public static void testAGameWithNoStatesAsksNothing() throws Exception {
        T.yes(GameData.streamStates("http://127.0.0.1:9", 7, new JSONArray()).isEmpty(), "no state at all: none, without asking");
    }
}
