package com.yosemite.arcade;

/**
 * Save and quit goes to RomM once per try of the app's. Android sent a buffered request again by itself when the
 * connection dropped before the answer; RomM answered that second one "not saved, freed" while the first was still
 * saving, and the player read "The emulator didn't confirm the save" over a save that was made (review 2026-12-26, 3:
 * seen through the fault proxy, a second POST 0.0 s after the cut, state stored).
 */
public class ASaveAndQuitReachesRommOncePerTry {
    public static void testTheCallsThatMustNotBeRepeated() {
        T.yes(StreamSession.sentOnce("POST", "/api/streaming/sessions/nes/save-and-exit?claimed_at=x"), "save and quit");
        T.yes(StreamSession.sentOnce("POST", "/api/streaming/sessions/nes/save-state"), "a save state made");
        T.yes(StreamSession.sentOnce("POST", "/api/streaming/sessions/nes/load-state"), "a save state loaded");
    }

    public static void testEverythingElseGoesAsBefore() {
        T.no(StreamSession.sentOnce("GET", "/api/streaming/states/5"), "a read");
        T.no(StreamSession.sentOnce("POST", "/api/streaming/sessions"), "the claim");
        T.no(StreamSession.sentOnce("POST", "/api/streaming/sessions/nes/heartbeat"), "a heartbeat");
        T.no(StreamSession.sentOnce("DELETE", "/api/streaming/sessions/nes?save=false"), "a release");
    }

    public static void testTheBodyGoesWithItsLengthUpFront() {
        String once = Src.part(Src.read("RommApi.java"), "private static Reply callOnce(", "\n    }\n");
        T.yes(once.contains("if (unrepeated) c.setFixedLengthStreamingMode(body.length);"), "what stops Android's own second send");
        T.yes(Src.read("StreamSession.java").contains("return RommApi.call(method, api + path, json, ms, sentOnce(method, path));"), "the session asks for it");
    }
}
