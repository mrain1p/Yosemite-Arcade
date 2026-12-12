package com.yosemite.arcade;

/**
 * Back while the claim is on its way (StreamStart.claim, StartRig): the console RomM grants after it is ended the way
 * every claimed game ends (StreamActivity.endLateClaim -> endOnServer, StreamSession.end; review 2026-12-12 S2). It
 * was one DELETE with no retry and no Lockout note: a lost answer left the console held, and the next start never
 * heard an end was under way.
 */
public class BackWhileTheClaimIsOnItsWayEndsItLikeAnyClaimedGame {

    static final String AT = "2026-12-12T10:00:00.000000";

    public static void testTheEndIsNotedSoTheNextStartWaitsItOut() throws Exception {
        try (StartRig r = new StartRig()) {
            r.answer("POST /api/streaming/sessions", 202, StartRig.claimed(AT), (Runnable) r::back);
            r.answer("DELETE /api/streaming/sessions/n64", 200, "{}");
            r.a.start.claim(null, null, null);
            r.main();
            T.eq(1, r.count("server: release"), "released once: it answered");
            T.eq(0, r.count("server: save-and-exit"), "nothing saved: nothing played");
            T.yes(Lockout.endedRecently(AT, System.currentTimeMillis(), 60_000), "the end is noted (Lockout.over), as every claimed end");
            T.no(Lockout.isEnding(AT), "and no longer under way");
        }
    }

    public static void testANotFoundIsSettledByRommsStatus() throws Exception {
        try (StartRig r = new StartRig()) {
            r.answer("POST /api/streaming/sessions", 202, StartRig.claimed(AT), (Runnable) r::back);
            r.answer("DELETE /api/streaming/sessions/n64", 404, "{\"detail\":\"Not Found\"}");
            r.answer("GET /api/streaming/sessions/n64/status", 200, "{\"status\":\"ended\",\"host\":null}");
            r.a.start.claim(null, null, null);
            r.main();
            T.eq(1, r.count("server: status"), "a 404 to the release is asked about, as StreamSession.end does");
            T.eq(0, r.count("server: save-and-exit"), "nothing saved");
            T.eq(0, r.count("screen: connect"), "never connected");
        }
    }
}
