package com.yosemite.arcade;

/**
 * A console still letting its last game go (StreamStart.settle and waitFreeing, StartRig). A game this app ended on
 * it moments ago is waited out before anything is claimed; a 409 that says the seat is draining is claimed again every
 * 3 s for up to 45 s. Either way the game starts with one claim that RomM granted, and Back meanwhile leaves at once
 * with nothing claimed.
 */
public class AConsoleStillFreeingIsWaitedOutWithOneClaim {

    static final String OLD = "2026-12-11T09:50:00.000000", AT = "2026-12-11T10:00:00.000000";
    static final String DRAINING = StartRig.busy("The console is shutting down its last game", "", true);

    public static void testADrainingSeatIsClaimedAgainUntilItIsFree() throws Exception {
        try (StartRig r = new StartRig()) {
            r.answer("POST /api/streaming/sessions", 409, DRAINING, 409, DRAINING, 202, StartRig.claimed(AT));
            r.answer("GET /api/streaming/sessions/n64/status", 200, StartRig.active("tok1"));
            r.a.start.claim(null, null, null);
            r.main();
            T.eq("screen: step 0, server: claim, screen: step 0 waits (Waiting for the console to free up), server: claim, "
                    + "screen: step 0 waits (Waiting for the console to free up), server: claim, screen: note written",
                    r.order().substring(0, r.order().indexOf(", screen: step 1")), "claimed again while it drained, then claimed");
            T.eq(3, r.count("server: claim"), "two refused, one granted");
            T.eq(1, r.count("screen: connect"), "connected");
            T.eq(0, r.count("server: release"), "nothing given back");
            T.eq(0, r.count("page: No free spot right now"), "never called busy");
            T.yes(StartRig.logged("after 6 s waiting for the console to free up"), "the wait is in the claim's log line");
        }
    }

    public static void testASeatDrainingPast45sIsNoFreeSpot() throws Exception {
        try (StartRig r = new StartRig()) {
            r.answer("POST /api/streaming/sessions", 409, DRAINING);
            r.a.start.claim(null, null, null);
            r.main();
            T.eq(16, r.count("server: claim"), "at 0 s, then every 3 s up to 45 s; then the answer stands");
            T.eq("No free spot right now", r.page.heading, "then the busy page");
            T.yes(StartRig.logged("Native stream: the console still wasn't free after 45 s"), "said in the event log");
            T.eq(0, r.count("server: release"), "nothing given back");
        }
    }

    public static void testAGameEndedHereMomentsAgoIsWaitedOutBeforeTheClaim() throws Exception {
        try (StartRig r = new StartRig()) {
            Lockout.over(OLD, "n64", "Zelda", r.now - 5_000); // (this app saved and quit Zelda here 5 s ago)
            r.answer("GET /api/streaming/sessions/n64/status",
                    200, StartRig.active("old"),            // Zelda still runs on the seat
                    404, "{\"detail\":\"No session\"}",     // now it's over
                    200, StartRig.active("tok1"));          // the new game's room
            r.answer("POST /api/streaming/sessions", 202, StartRig.claimed(AT));
            r.a.start.claim(null, null, null);
            r.main();
            String o = r.order();
            T.yes(o.startsWith("screen: step 0, screen: step 0 waits (Closing Zelda), server: status, screen: step 0, server: claim"), "Zelda waited out: " + o);
            T.eq(2L, r.timeline.subList(0, r.timeline.indexOf("server: claim")).stream().filter(s -> s.startsWith("server: status")).count(),
                    "claimed only after its status said over (the second look)");
            T.eq(1, r.count("server: claim"), "one claim");
            T.eq(1, r.count("screen: connect"), "connected");
            T.yes(StartRig.logged("Native stream: Zelda (claimed " + OLD + ") was over on the server after 1 s; claiming in 2 s"), "said in the event log");
        }
    }

    public static void testBackWhileWaitingForTheSeatLeavesWithNothingClaimed() throws Exception {
        try (StartRig r = new StartRig()) {
            r.answer("POST /api/streaming/sessions", 409, DRAINING);
            r.onSleep = n -> { if (n == 2) r.back(); };
            r.a.start.claim(null, null, null);
            r.main();
            T.eq(2, r.count("server: claim"), "no claim after Back");
            T.eq(0, r.count("server: release"), "nothing to give back");
            T.eq(null, r.page.heading, "no page: the screen is leaving");
            T.eq(1, r.count("screen: endSession(no save, Back before playing) nothing claimed"), "left with nothing claimed");
        }
    }

    public static void testBackWhileALastGameClosesClaimsNothing() throws Exception {
        try (StartRig r = new StartRig()) {
            Lockout.over(OLD, "n64", "Zelda", r.now - 5_000);
            r.answer("GET /api/streaming/sessions/n64/status", 200, StartRig.active("old"));
            r.onSleep = n -> { if (n == 3) r.back(); };
            r.a.start.claim(null, null, null);
            r.main();
            T.eq(0, r.count("server: claim"), "never claimed");
            T.eq(0, r.count("server: release"), "nothing to give back");
        }
    }
}
