package com.yosemite.arcade;

/**
 * The start of your own game in order (StreamStart.claim, run whole against a scripted RomM, StartRig): the console
 * is claimed once, RomM's status is asked until the game's room is ready, and only then does the screen connect,
 * with the room's token and a heartbeat on its way. Nothing is ended or saved on the way.
 */
public class AStartClaimsThenWaitsForTheRoomThenConnects {

    static final String AT = "2026-12-11T10:00:00.000000";

    public static void testClaimThenStatusThenConnect() throws Exception {
        try (StartRig r = new StartRig()) {
            r.answer("POST /api/streaming/sessions", 202, StartRig.claimed(AT));
            r.answer("GET /api/streaming/sessions/n64/status", 200, StartRig.STARTING, 200, StartRig.STARTING, 200, StartRig.active("tok1"));
            r.a.start.claim(null, null, null);
            r.main();
            T.eq("screen: step 0, server: claim, screen: note written, screen: step 1 (Usually about 20 seconds), server: status, "
                    + "screen: step 1 (Unpacking the game…), server: status, screen: step 1 (Unpacking the game…), server: status, "
                    + "screen: step 2, screen: connect", r.order(), "claimed, waited for the room, connected");
            T.eq(1, r.count("server: claim"), "one claim");
            T.eq(AT, r.a.session.claimedAt, "the screen's session holds the claim");
            T.eq("tok1", r.a.token, "the room's token");
            T.eq("/streaming", r.a.station, "the room's seat");
            T.no(r.timeline.toString().contains("release") || r.timeline.toString().contains("save-and-exit") || r.timeline.toString().contains("endSession"),
                    "nothing ended");
            r.work();
            T.eq(1, r.count("screen: heartbeat"), "the heartbeat is on its way");
            T.yes(StartRig.logged("Native stream: claimed n64 (N64 seat) for Mario 64 in container seat-1 at " + AT), "the claim is in the event log");
        }
    }

    public static void testTheClaimNamesWhatThePlayerPicked() throws Exception {
        try (StartRig r = new StartRig()) {
            r.answer("POST /api/streaming/sessions", 202, StartRig.claimed(AT));
            r.answer("GET /api/streaming/sessions/n64/status", 200, StartRig.active("tok1"));
            r.a.start.startWithSave(7); // (this seat can boot a chosen save: claimed with it)
            r.main();
            T.eq(1, r.claims.size(), "one claim");
            T.eq(42, r.claims.get(0).optInt("rom_id"), "the game");
            T.eq(7, r.claims.get(0).optInt("save_id"), "the save picked");
            T.no(r.claims.get(0).has("state_id"), "no save state");
            T.eq(7, r.a.session.startSave, "the session knows the save it started with");
            T.eq(1, r.count("screen: connect"), "connected");
        }
    }

    /** RomM's status sometimes doesn't answer while a room starts: that is waiting, not a failed start. */
    public static void testAStatusWithNoAnswerIsWaitedThrough() throws Exception {
        try (StartRig r = new StartRig()) {
            r.answer("POST /api/streaming/sessions", 202, StartRig.claimed(AT));
            r.answer("GET /api/streaming/sessions/n64/status", 502, "Bad gateway", 500, "", 200, StartRig.active("tok2"));
            r.a.start.claim(null, null, null);
            r.main();
            T.eq(3, r.count("server: status"), "asked until it answered");
            T.eq(1, r.count("screen: connect"), "connected");
            T.eq(0, r.count("screen: giveUp"), "not given up");
        }
    }
}
