package com.yosemite.arcade;

import org.json.JSONArray;
import org.json.JSONObject;

/**
 * A device that knows its server by the home address only learns the away (https) address, and then sends its
 * sign-in there when home does not answer. Review 2026-12-24 (1, 37): it took the address from "one of my own
 * devices" in the hangout, where each connection writes its own name, so anyone on the server could plant one. Now
 * the address is read only from the person's RomM notifications, which RomM lets only their own account or an
 * admin write; the hangout carries no address at all.
 */
public final class TheAwayAddressComesOnlyThroughRommsNotifications {

    private static JSONObject note(String kind, JSONObject data) throws Exception {
        return new JSONObject().put("id", 7).put("kind", kind).put("title", Presence.AWAY_TITLE).put("data", data);
    }

    public static void testTheNoticeNamesIt() throws Exception {
        JSONArray a = new JSONArray().put(note("custom", Presence.awayData("https://arcade.example.org")));
        T.eq("https://arcade.example.org", Presence.awayNamed(a), "the address in the notice");
    }

    public static void testTheNewestOneCounts() throws Exception {
        JSONArray a = new JSONArray().put(note("custom", Presence.awayData("https://new.example.org")))
                .put(note("custom", Presence.awayData("https://old.example.org")));
        T.eq("https://new.example.org", Presence.awayNamed(a), "RomM lists newest first");
    }

    public static void testOnlyHttps() throws Exception {
        JSONArray a = new JSONArray().put(note("custom", Presence.awayData("http://192.168.1.9:8080")));
        T.eq(null, Presence.awayNamed(a), "a plain address is no away address");
    }

    public static void testAMessageIsNoAddress() throws Exception {
        JSONArray a = new JSONArray()
                .put(note("custom", null))
                .put(note("custom", new JSONObject().put("arcade_tv", new JSONObject().put("type", "invite").put("away", "https://x.example.org"))))
                .put(note("scan", Presence.awayData("https://x.example.org")));
        T.eq(null, Presence.awayNamed(a), "a message, an invite and RomM's own notice");
        T.eq(null, Presence.awayNamed(null), "no notifications on this server");
    }

    public static void testItIsNeverAMessageCard() throws Exception {
        T.yes(Presence.isAway(note("custom", Presence.awayData("https://arcade.example.org"))), "the notice");
        T.no(Presence.isAway(note("custom", null)), "a plain message");
        T.no(Presence.isAway(null), "nothing");
    }

    public static void testTheHangoutCarriesNoAddress() throws Exception {
        String src = new String(java.nio.file.Files.readAllBytes(java.nio.file.Paths.get("app/java/com/yosemite/arcade/Hangout.java")), "UTF-8");
        T.no(src.contains("learnAway("), "the hangout never saves an address");
        T.no(src.contains("put(\"away\""), "the hangout never says one");
    }
}
