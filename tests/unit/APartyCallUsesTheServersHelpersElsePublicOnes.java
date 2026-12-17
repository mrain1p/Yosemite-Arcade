package com.yosemite.arcade;

import org.json.JSONArray;
import org.json.JSONObject;

/** 0.27.60: a RomM that sets no call helpers (its default, an empty list) gets public STUN; one that sets some, its own. */
public final class APartyCallUsesTheServersHelpersElsePublicOnes {
    public static void testNoneSetMeansPublicStun() throws Exception {
        for (JSONArray none : new JSONArray[]{null, new JSONArray()}) {
            JSONArray got = PartyCall.iceFrom(none);
            T.eq(1, got.length(), "one entry");
            String urls = got.getJSONObject(0).getJSONArray("urls").toString();
            T.yes(urls.contains("stun:stun.l.google.com:19302"), "public STUN");
            T.no(urls.contains("turn:"), "no relay of anyone's");
        }
    }

    public static void testTheServersOwnAreUsedAsTheyAre() throws Exception {
        JSONArray own = new JSONArray().put(new JSONObject().put("urls", "turn:relay.example.org:3478").put("username", "u").put("credential", "c"));
        T.eq(own, PartyCall.iceFrom(own), "the server's own list");
    }
}
