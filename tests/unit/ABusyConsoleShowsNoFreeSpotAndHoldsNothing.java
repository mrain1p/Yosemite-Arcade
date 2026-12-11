package com.yosemite.arcade;

/**
 * Someone else's game holds the console (StreamStart.claim, StartRig): RomM answers the claim 409, its status doesn't
 * call that game ours, and the start shows "No free spot right now". A 409 claims nothing, so nothing is given back
 * and the screen holds no claim; Back from that page ends nothing on the server.
 */
public class ABusyConsoleShowsNoFreeSpotAndHoldsNothing {

    static final String THEIRS = "2026-12-11T09:00:00.000000";

    public static void testSomeoneElsesGameIsNoFreeSpot() throws Exception {
        try (StartRig r = new StartRig()) {
            r.answer("POST /api/streaming/sessions", 409, StartRig.busy("All consoles are in use", THEIRS, false));
            r.answer("GET /api/streaming/sessions/n64/status", 404, "{\"detail\":\"No session\"}"); // (not a game of ours)
            r.a.start.claim(null, null, null);
            r.main();
            T.eq("No free spot right now", r.page.heading, "the busy page");
            T.eq(new String[]{"Wait for a free spot", "Pick another game", "Back"}, r.page.buttons, "its choices");
            T.eq(1, r.count("server: claim"), "claimed once");
            T.eq(0, r.count("server: release"), "nothing given back: nothing was claimed");
            T.eq(null, r.a.session.claimedAt, "the screen holds no claim");
            T.eq(0, r.count("screen: connect"), "never connected");
            T.eq(0, r.count("screen: note written"), "no note of a claim");
            T.yes(StartRig.logged("Native stream: console busy (409): All consoles are in use"), "said in the event log");
        }
    }

    public static void testBackFromTheBusyPageEndsNothing() throws Exception {
        try (StartRig r = new StartRig()) {
            r.answer("POST /api/streaming/sessions", 409, StartRig.busy("All consoles are in use", THEIRS, false));
            r.answer("GET /api/streaming/sessions/n64/status", 404, "{\"detail\":\"No session\"}");
            r.a.start.claim(null, null, null);
            r.main();
            r.press("Back");
            T.eq(1, r.count("screen: endSession(no save, Back before playing) nothing claimed"), "the screen ends with nothing claimed");
            T.eq(0, r.count("server: release") + r.count("server: save-and-exit"), "nothing goes to RomM");
        }
    }

    /** A console that is only "busy" with two of our own claims at once is ours, still starting: not "no free spot". */
    public static void testOurOwnSecondClaimIsStillStarting() throws Exception {
        try (StartRig r = new StartRig()) {
            r.answer("POST /api/streaming/sessions", 409, "{\"detail\":{\"message\":\"You already have a session on this console\",\"draining\":false}}");
            r.a.start.claim(null, null, null);
            r.main();
            T.eq(1, r.count("screen: problem: The Nintendo 64 console is in use: Your game is still starting on it. Try again in a moment."),
                    "your game is still starting");
            T.eq(0, r.count("server: release"), "nothing given back");
        }
    }
}
