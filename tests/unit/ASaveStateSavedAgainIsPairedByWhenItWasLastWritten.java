package com.yosemite.arcade;

import org.json.JSONArray;
import org.json.JSONObject;

/**
 * A save state's memory card is the save archive filed at the same quit. A numbered slot saved again keeps its row
 * and its first date on RomM, so pairing by that date picked the card of the FIRST time it was saved (0.27.81).
 * SaveArchives.pairedWith goes by when the state was written last.
 */
public final class ASaveStateSavedAgainIsPairedByWhenItWasLastWritten {

    private static JSONArray cards() throws Exception {
        return new JSONArray()
                .put(new JSONObject().put("id", 1).put("emulator", "mupen64plus").put("created_at", "2026-12-01T10:00:10+00:00"))
                .put(new JSONObject().put("id", 2).put("emulator", "mupen64plus").put("created_at", "2026-12-01T12:00:20+00:00"));
    }

    public static void testTheCardOfTheLastSaveIsTheOne() throws Exception {
        JSONObject st = new JSONObject().put("id", 5).put("emulator", "mupen64plus")
                .put("created_at", "2026-12-01T10:00:00+00:00").put("updated_at", "2026-12-01T12:00:00+00:00");
        JSONObject got = SaveArchives.pairedWith(st, cards());
        T.yes(got != null, "a card is found");
        T.eq(2, got.optInt("id"), "the card filed when the slot was saved again, not the first time");
    }

    public static void testAStateSavedOnceGoesByItsOnlyDate() throws Exception {
        JSONObject st = new JSONObject().put("id", 5).put("emulator", "mupen64plus").put("created_at", "2026-12-01T10:00:00+00:00");
        JSONObject got = SaveArchives.pairedWith(st, cards());
        T.yes(got != null, "a card is found");
        T.eq(1, got.optInt("id"), "its own quit's card");
    }

    public static void testAnotherEmulatorsCardIsNeverTaken() throws Exception {
        JSONObject st = new JSONObject().put("id", 5).put("emulator", "dolphin").put("created_at", "2026-12-01T10:00:00+00:00");
        T.yes(SaveArchives.pairedWith(st, cards()) == null, "no card of another emulator");
    }
}
