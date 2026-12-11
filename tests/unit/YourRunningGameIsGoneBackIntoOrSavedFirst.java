package com.yosemite.arcade;

import android.content.Intent;

/**
 * A game of yours RomM still runs on this console (StreamRunning, StartRig): found before anything is claimed (this
 * device's note, and RomM's status calls it yours and running), or by the claim's "busy" answer, and offered back.
 * "Go back in" re-attaches to that claim (a heartbeat, then the room: no new claim). "Save and quit it" saves and ends
 * that game (StreamSession.end, rule 8) and only then opens the start again; the next start waits for that game to
 * close before it claims. An end the server holds back leaves the game running, keeps the note, and says so.
 */
public class YourRunningGameIsGoneBackIntoOrSavedFirst {

    static final String MINE = "2026-12-11T09:30:00.000000", AT = "2026-12-11T10:00:00.000000";

    private static StartRig running() throws Exception {
        StartRig r = new StartRig();
        r.note(MINE, "seat-1", 5);
        r.answer("GET /api/streaming/sessions/n64/status", 200, StartRig.active("tokR"));
        return r;
    }

    public static void testItIsOfferedBeforeAnythingIsClaimed() throws Exception {
        try (StartRig r = running()) {
            T.yes(r.a.ownGame.checkRunning(), "found");
            r.main();
            T.eq("Your game is still running", r.page.heading, "its page");
            T.eq(new String[]{"Go back in", "Save and quit it", "Back"}, r.page.buttons, "its choices");
            T.eq(0, r.count("server: claim"), "nothing claimed");
        }
    }

    public static void testGoBackInReattachesToThatClaim() throws Exception {
        try (StartRig r = running()) {
            r.answer("POST /api/streaming/sessions/n64/heartbeat", 200, "{\"status\":\"active\"}");
            r.a.ownGame.checkRunning();
            r.main();
            r.press("Go back in");
            r.work();
            r.main();
            T.eq(0, r.count("server: claim"), "no new claim");
            String o = r.order();
            T.yes(o.indexOf("server: heartbeat") < o.indexOf("screen: connect") && o.contains("screen: connect"), "a heartbeat, then the room: " + o);
            T.eq(1, r.count("server: heartbeat container=seat-1&claimed_at=2026-12-11T09%3A30%3A00.000000"), "the heartbeat is for that claim");
            T.eq(MINE, r.a.session.claimedAt, "the screen holds that claim");
            T.eq("seat-1", r.a.session.container, "in its container");
            T.eq(5, r.a.session.startSave, "with the save it started with");
            T.eq("tokR", r.a.token, "its room");
            T.yes(r.a.reattached, "gone back in (Back from now on saves and quits it)");
            T.eq(0, r.count("server: release") + r.count("server: save-and-exit"), "nothing ended");
        }
    }

    public static void testSaveAndQuitItEndsThatGameWithASaveThenStartsAgain() throws Exception {
        try (StartRig r = running()) {
            r.answer("POST /api/streaming/sessions/n64/save-and-exit", 200, "{\"saved\":true,\"released\":true}");
            r.a.ownGame.checkRunning();
            r.main();
            r.press("Save and quit it");
            r.endThreads();
            r.main();
            String o = r.order();
            T.yes(o.contains("server: save-and-exit") && o.indexOf("server: save-and-exit") < o.indexOf("screen: start a screen"),
                    "saved and ended first, then the start again: " + o);
            T.eq(1, r.count("server: save-and-exit container=seat-1&claimed_at=2026-12-11T09%3A30%3A00.000000"), "that game, by its claim");
            T.eq(0, r.count("server: release"), "RomM freed it with the save: no release after");
            T.eq(0, r.count("server: claim"), "nothing claimed on this screen");
            T.eq(null, r.note(), "its note is gone");
            T.eq(1, r.started.size(), "the start again");
            Intent again = r.started.get(0);
            T.yes(again.getBooleanExtra(StreamActivity.EXTRA_PICK, false), "on the start screen (pick where to start)");

            // the next screen's start waits until RomM calls the saved game over, then claims once
            try (StartRig next = r.next(again)) {
                r.answer("GET /api/streaming/sessions/n64/status", 404, "{\"detail\":\"No session\"}", 200, StartRig.active("tok2"));
                r.answer("POST /api/streaming/sessions", 202, StartRig.claimed(AT));
                next.a.start.claim(null, null, null);
                next.main();
                String n = next.order();
                T.yes(n.startsWith("screen: step 0, screen: step 0 waits (Closing Mario 64), server: status"), "the saved game is waited out: " + n);
                T.eq(1, next.count("server: claim"), "one claim");
                T.eq(1, next.count("screen: connect"), "the game starts");
            }
        }
    }

    public static void testAnEndTheServerHoldsBackLeavesItRunningAndSaysSo() throws Exception {
        try (StartRig r = running()) {
            r.answer("POST /api/streaming/sessions/n64/save-and-exit", 404, "{\"detail\":\"No session\"}");
            r.answer("DELETE /api/streaming/sessions/n64", 404, "{\"detail\":\"No session\"}");
            r.a.ownGame.checkRunning();
            r.main();
            r.press("Save and quit it");
            r.endThreads();
            r.main();
            T.eq(1, r.count("screen: problem: Your game is still running: The server couldn't find it to save it, so nothing was ended. Try again in a moment."),
                    "says it still runs");
            T.yes(r.note() != null && MINE.equals(r.note().optString("claimedAt")), "its note is kept: the next start finds it again");
            T.eq(0, r.started.size(), "no start again");
            T.no(Lockout.isEnding(MINE), "no end left under way");
            T.eq(null, Lockout.recent("n64", System.currentTimeMillis(), 60_000), "not taken for a game that ended");
        }
    }

    /** The claim's own "busy" answer can be your game too: offered back the same way, nothing claimed. */
    public static void testTheClaimsBusyAnswerOffersYourGameBack() throws Exception {
        try (StartRig r = running()) {
            r.a.noteWho = StartRig.ME; // (StreamRunning.checkRunning found nothing in the way before the claim)
            r.answer("POST /api/streaming/sessions", 409, StartRig.busy("You already have a session on this console", MINE, false));
            r.a.start.claim(null, null, null);
            r.main();
            T.eq("Your game is still running", r.page.heading, "its page");
            T.eq(1, r.count("server: claim"), "the one claim that was refused");
            T.eq(null, r.a.session.claimedAt, "nothing claimed");
        }
    }
}
