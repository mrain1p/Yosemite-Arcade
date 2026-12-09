package com.yosemite.arcade;

/**
 * A stream start (ClaimAnswer): RomM's answer to the claim, a busy console and the status while the room starts are
 * each read one way, in one order. A busy console is offered back only when RomM's status calls the game ours; a game
 * being saved and quit is never offered back; someone else's game is "no free spot" without asking whose it is.
 */
public class AStartIsToldApartByRommsAnswer {

    public static void testTheClaimsAnswerIsOneOfEight() {
        T.eq(ClaimAnswer.CLAIMED, ClaimAnswer.of(200, false), "200: claimed");
        T.eq(ClaimAnswer.CLAIMED, ClaimAnswer.of(201, false), "any 2xx: claimed");
        T.eq(ClaimAnswer.BUSY, ClaimAnswer.of(409, false), "409: the console is held");
        T.eq(ClaimAnswer.MEMORY_CARD, ClaimAnswer.of(428, false), "428: a memory card on the console");
        T.eq(ClaimAnswer.CSRF, ClaimAnswer.of(403, true), "a 403 at the CSRF check");
        T.eq(ClaimAnswer.FORBIDDEN, ClaimAnswer.of(403, false), "any other 403: not allowed to stream");
        T.eq(ClaimAnswer.SIGNED_OUT, ClaimAnswer.of(401, false), "401: signed out");
        T.eq(ClaimAnswer.NO_ANSWER, ClaimAnswer.of(0, false), "no answer at all");
        T.eq(ClaimAnswer.FAILED, ClaimAnswer.of(500, false), "a server error");
        T.eq(ClaimAnswer.FAILED, ClaimAnswer.of(400, false), "a refusal");
    }

    public static void testTheReplyIsReadAsItsCodeAndCsrf() {
        T.eq(ClaimAnswer.CSRF, ClaimAnswer.of(new RommApi.Reply(403, RommApi.CSRF_REFUSED)), "RomM's own CSRF refusal");
        T.eq(ClaimAnswer.FORBIDDEN, ClaimAnswer.of(new RommApi.Reply(403, "{\"detail\":\"Forbidden\"}")), "a plain 403");
    }

    public static void testARefusedDiscOrSaveIsClaimedWithoutIt() {
        T.yes(ClaimAnswer.withoutDisc(400, 1234, "File is not a disc of this ROM"), "a disc RomM doesn't know: without it");
        T.no(ClaimAnswer.withoutDisc(400, 0, "File is not a disc of this ROM"), "no disc was asked for");
        T.no(ClaimAnswer.withoutDisc(400, 1234, "Something else"), "another 400 keeps the disc");
        T.no(ClaimAnswer.withoutDisc(409, 1234, "disc"), "only a 400");
        T.yes(ClaimAnswer.withoutSave(400, true, true), "a state with its save refused: the state alone");
        T.no(ClaimAnswer.withoutSave(400, true, false), "a save alone is not dropped");
        T.no(ClaimAnswer.withoutSave(200, true, true), "only a refusal");
    }

    public static void testABusyConsoleNamingAGameAsksWhoseItIs() {
        T.eq(ClaimAnswer.ASK_WHOSE, ClaimAnswer.busy(false, "2026-12-09T10:00:00", "In use", false), "a game named: RomM's status decides");
        T.eq(ClaimAnswer.STILL_SAVING, ClaimAnswer.busy(false, "2026-12-09T10:00:00", "In use", true), "being saved and quit here: not offered back");
        T.eq(ClaimAnswer.OFFER_BACK, ClaimAnswer.busyHeldBy(Lockout.MINE), "ours and running: offered back");
        T.eq(ClaimAnswer.STILL_STARTING, ClaimAnswer.busyHeldBy(Lockout.STARTING), "ours, its room not ready");
        T.eq(ClaimAnswer.NO_SPOT, ClaimAnswer.busyHeldBy(Lockout.ENDED), "not ours (or over): no free spot");
        T.eq(ClaimAnswer.NO_SPOT, ClaimAnswer.busyHeldBy(Lockout.NO_ANSWER), "no answer about it: no free spot");
    }

    public static void testABusyConsoleWithoutAGameIsNoSpotUnlessItIsTwoOfOurClaims() {
        T.eq(ClaimAnswer.STILL_STARTING, ClaimAnswer.busy(false, "", "You already have a session", false), "two of our claims at once");
        T.eq(ClaimAnswer.NO_SPOT, ClaimAnswer.busy(false, "", "All consoles are in use", false), "someone else's game");
        T.eq(ClaimAnswer.NO_SPOT, ClaimAnswer.busy(true, "2026-12-09T10:00:00", "You already have a session", true),
                "a draining seat is never asked about: no spot (the claim waits for it first)");
    }

    public static void testTheStatusWhileTheRoomStarts() {
        T.eq(ClaimAnswer.GAVE_UP, ClaimAnswer.starting(404, false, false, "", false), "404: no game of ours any more");
        T.eq(ClaimAnswer.WAIT, ClaimAnswer.starting(0, false, false, "", false), "no answer: keep waiting");
        T.eq(ClaimAnswer.WAIT, ClaimAnswer.starting(502, false, false, "", false), "a server error: keep waiting");
        T.eq(ClaimAnswer.READY, ClaimAnswer.starting(200, true, true, "active", false), "active with a token: connect");
        T.eq(ClaimAnswer.WAIT, ClaimAnswer.starting(200, true, false, "active", false), "active, no token yet: wait");
        T.eq(ClaimAnswer.WAIT, ClaimAnswer.starting(200, true, true, "starting", false), "a token before active: wait");
        T.eq(ClaimAnswer.STOPPED, ClaimAnswer.starting(200, true, false, "starting", true), "stopped by the server");
        T.eq(ClaimAnswer.READY, ClaimAnswer.starting(200, true, true, "active", true), "ready comes first");
        T.eq(ClaimAnswer.GAVE_UP, ClaimAnswer.starting(200, true, false, "ended", false), "ended before it ran");
        T.eq(ClaimAnswer.STOPPED, ClaimAnswer.starting(200, true, false, "ended", true), "a termination says why it ended");
    }

    public static void testTheStepSaysWhatRommIsDoing() {
        T.eq("Usually about 20 seconds", ClaimAnswer.startingNote(""), "nothing said");
        T.eq("Installing the game files…", ClaimAnswer.startingNote("Installing PKG"), "a PS3 package");
        T.eq("Unpacking the game…", ClaimAnswer.startingNote("extracting"), "anything else");
    }
}
