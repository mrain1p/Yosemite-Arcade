package com.yosemite.arcade;

import android.content.Intent;

/**
 * A start that fails after the claim, and Try again (StreamStart, StreamActivity.retry; rule 8: a save is never thrown
 * away by a retry). A room that never comes up: the start gives up (StreamActivity.giveUp frees the console unsaved).
 * Try again ends this screen's claim unsaved and opens the same start again, with the save the player picked; the next
 * screen claims with it. RomM giving up on a launch just after a game ended here: claimed once more by itself, with
 * the same save.
 */
public class AFailedStartIsTriedAgainWithTheSameSave {

    static final String AT = "2026-12-11T10:00:00.000000", AT2 = "2026-12-11T10:03:00.000000";

    public static void testARoomThatNeverComesIsGivenUpThenTryAgainKeepsTheSave() throws Exception {
        try (StartRig r = new StartRig()) {
            r.intent.putExtra(StreamActivity.EXTRA_SAVE, 7); // (picked on the game page)
            r.answer("POST /api/streaming/sessions", 202, StartRig.claimed(AT));
            r.answer("GET /api/streaming/sessions/n64/status", 200, StartRig.STARTING);
            r.answer("POST /api/streaming/sessions/n64/heartbeat", 200, "{\"status\":\"starting\"}");
            r.a.start.startWithSave(7);
            r.main();
            T.eq(1, r.count("screen: giveUp: The game didn't start: The game didn't start in time."), "given up after 2 minutes");
            T.eq(120_000L, r.now - r.t0, "two minutes on the start's clock");
            T.eq(7, r.count("server: heartbeat"), "the claim kept alive while it waited, every 15 s (15 to 105 s)");
            T.eq(0, r.count("screen: connect"), "never connected");
            T.eq(0, r.count("server: save-and-exit"), "nothing saved: no game ran");

            r.tryAgain();
            T.eq(1, r.count("screen: endSession(no save, Try again) claim " + AT), "Try again ends this claim unsaved");
            T.eq(1, r.started.size(), "and opens the start again");
            Intent again = r.started.get(0);
            T.eq(7, again.getIntExtra(StreamActivity.EXTRA_SAVE, 0), "with the save the player picked");

            try (StartRig next = r.next(again)) {
                r.answer("POST /api/streaming/sessions", 202, StartRig.claimed(AT2));
                r.answer("GET /api/streaming/sessions/n64/status", 200, StartRig.active("tok2"));
                int save = next.intent.getIntExtra(StreamActivity.EXTRA_SAVE, 0); // (as StreamActivity.prepare picks the start)
                next.a.start.startWithSave(save);
                next.main();
                T.eq(1, next.claims.size(), "one claim on the new screen");
                T.eq(7, next.claims.get(0).optInt("save_id"), "it names the same save");
                T.eq(1, next.count("screen: connect"), "and the game starts");
            }
        }
    }

    public static void testRommGivingUpRightAfterAnEndHereIsClaimedOnceMoreWithTheSameSave() throws Exception {
        try (StartRig r = new StartRig()) {
            Lockout.over("2026-12-11T09:59:00.000000", "n64", "Zelda", r.now - 40_000); // (ended here 40 s ago: past the 30 s settle)
            r.answer("POST /api/streaming/sessions", 202, StartRig.claimed(AT), 202, StartRig.claimed(AT2));
            r.answer("GET /api/streaming/sessions/n64/status", 404, "{\"detail\":\"No session\"}", 200, StartRig.active("tok2"));
            r.answer("GET /api/roms/42", 200, "{\"id\":42,\"missing_from_fs\":false}");
            r.a.start.startWithSave(7);
            r.main();
            T.eq(2, r.claims.size(), "claimed once more");
            T.eq(7, r.claims.get(0).optInt("save_id"), "first with the save");
            T.eq(7, r.claims.get(1).optInt("save_id"), "and again with it");
            T.eq(AT2, r.a.session.claimedAt, "the new claim is the screen's");
            T.eq(1, r.count("screen: connect"), "the game starts");
            T.eq(0, r.count("server: release"), "RomM had let the first go: nothing to give back");
            T.yes(StartRig.logged("(session 404) 40 s after Zelda ended on n64: claiming once more in 5 s"), "said in the event log");
        }
    }

    /** Once more is once: a second give-up says the game didn't start. */
    public static void testRommGivingUpTwiceSaysItDidntStart() throws Exception {
        try (StartRig r = new StartRig()) {
            Lockout.over("2026-12-11T09:59:00.000000", "n64", "Zelda", r.now - 40_000);
            r.answer("POST /api/streaming/sessions", 202, StartRig.claimed(AT), 202, StartRig.claimed(AT2));
            r.answer("GET /api/streaming/sessions/n64/status", 404, "{\"detail\":\"No session\"}");
            r.answer("GET /api/roms/42", 200, "{\"id\":42,\"missing_from_fs\":false}");
            r.a.start.claim(null, null, null);
            r.main();
            T.eq(2, r.claims.size(), "claimed once more, not twice");
            T.eq(1, r.count("screen: fail: The game didn't start: The server couldn't start Mario 64 on the Nintendo 64. "
                    + "Its file may be missing from the library, or the console is still busy. Try again in a moment."), "then it says so");
        }
    }
}
