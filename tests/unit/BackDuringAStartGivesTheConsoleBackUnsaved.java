package com.yosemite.arcade;

/**
 * Back in the middle of a start (StreamStart.claim, StartRig; rule 8 of docs/architecture.md). Back while the claim is
 * on its way: when RomM's answer comes, the start gives the console back itself (a release, never a save). Back while
 * the game's room starts: the screen's end (StreamActivity.endSession, not run here) is handed the claim with no save,
 * and the start stops asking. Either way the screen never connects and nothing is saved.
 */
public class BackDuringAStartGivesTheConsoleBackUnsaved {

    static final String AT = "2026-12-11T10:00:00.000000";

    public static void testBackWhileTheClaimIsOnItsWayReleasesItWhenItComes() throws Exception {
        try (StartRig r = new StartRig()) {
            r.answer("POST /api/streaming/sessions", 202, StartRig.claimed(AT), (Runnable) r::back);
            r.answer("DELETE /api/streaming/sessions/n64", 200, "{}");
            r.a.start.claim(null, null, null);
            r.main();
            T.eq("screen: step 0, server: claim, screen: Back, screen: endSession(no save, Back before playing) nothing claimed, "
                    + "screen: finish, server: release container=seat-1&claimed_at=2026-12-11T10%3A00%3A00.000000&save=false", String.join(", ", r.timeline),
                    "the claim RomM granted after Back is released at once");
            T.eq(0, r.count("server: save-and-exit"), "nothing saved");
            T.eq(0, r.count("server: status"), "no wait for a room");
            T.eq(0, r.count("screen: connect"), "never connected");
            T.eq(0, r.count("screen: note written"), "no note of a game to come back to");
        }
    }

    public static void testBackWhileTheRoomStartsHandsTheClaimToTheEndUnsaved() throws Exception {
        try (StartRig r = new StartRig()) {
            r.answer("POST /api/streaming/sessions", 202, StartRig.claimed(AT));
            r.answer("GET /api/streaming/sessions/n64/status", 200, StartRig.STARTING, 200, StartRig.STARTING, (Runnable) r::back);
            r.a.start.claim(null, null, null);
            r.main();
            T.eq(1, r.count("screen: endSession(no save, Back before playing) claim " + AT), "the end gets the claim, no save asked");
            T.eq(2, r.count("server: status"), "no more asking after Back");
            T.eq(0, r.count("server: save-and-exit"), "nothing saved");
            T.eq(0, r.count("screen: connect"), "never connected");
            T.eq(0, r.count("screen: giveUp") + r.count("screen: fail"), "no problem page on the way out");
            T.eq(0, r.count("server: heartbeat"), "the 15 s heartbeat never came");
        }
    }

    /** Back after the room was ready but before the screen connected: the screen doesn't connect any more. */
    public static void testBackJustAfterTheRoomWasReadyNeverConnects() throws Exception {
        try (StartRig r = new StartRig()) {
            r.answer("POST /api/streaming/sessions", 202, StartRig.claimed(AT));
            r.answer("GET /api/streaming/sessions/n64/status", 200, StartRig.active("tok1"));
            r.a.start.claim(null, null, null);
            r.back(); // (before the main thread got to connect)
            r.main();
            T.eq(1, r.count("screen: endSession(no save, Back before playing) claim " + AT), "the end gets the claim, no save asked");
            // (connect is posted already; StreamActivity.connect itself returns once the game is ending: game.ending() is true here)
            T.yes(r.a.game.ending(), "the screen is ending: StreamActivity.connect does nothing then");
            T.eq(0, r.count("server: save-and-exit"), "nothing saved");
        }
    }
}
