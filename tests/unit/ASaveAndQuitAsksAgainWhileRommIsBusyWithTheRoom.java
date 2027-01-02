package com.yosemite.arcade;

import java.util.ArrayList;
import java.util.List;

/**
 * RomM 5.6 answers a save and quit, a release and a join with 409 "That session is changing games, try again shortly"
 * while something else holds the game's room for a moment (a guest taking a seat, a check of who may play, a change
 * of game). Read in its source (5.6.0-alpha.1, islands/streaming: game_swap.room_held), 2027-01-02: the app took any
 * 409 to the first save try as a refusal and released the console, which ends the game with nothing saved (rule 8).
 * The real StreamSession.end against a scripted RomM (StartRig), its waits on a clock that takes no time.
 */
public class ASaveAndQuitAsksAgainWhileRommIsBusyWithTheRoom {

    static final String BUSY = "{\"detail\":\"That session is changing games, try again shortly\"}";
    static final String SAVE = "POST /api/streaming/sessions/n64/save-and-exit", RELEASE = "DELETE /api/streaming/sessions/n64";
    static final String AT = "2027-01-02T10:00:00.000000";

    /** A claimed game on the rig's session; waits holds every wait between tries, none of them real. */
    private static StreamSession claimed(StartRig r, final List<Long> waits) {
        StreamSession s = r.a.session;
        s.container = "seat-1";
        s.claimedAt = AT;
        s.clock = new StreamStart.Clock() {
            @Override public long now() { return 0; }
            @Override public void sleep(long ms) { waits.add(ms); }
        };
        return s;
    }

    public static void testRommsBusyAnswerIsKnownByItsOwnWords() {
        T.yes(StreamSession.busy(409, BUSY), "RomM 5.6's own answer");
        T.no(StreamSession.busy(409, "{\"detail\":\"That container does not support joining\"}"), "another 409 of the join");
        T.no(StreamSession.busy(409, "{\"detail\":\"Session has no rom\"}"), "another 409 of a control call");
        T.no(StreamSession.busy(409, "{\"detail\":{\"message\":\"changing games\",\"rom_name\":\"Changing Games\",\"draining\":false}}"),
                "a console in use (its detail is an object), whatever the game is called");
        T.no(StreamSession.busy(409, "<html>changing games</html>"), "a page that isn't RomM's");
        T.no(StreamSession.busy(409, ""), "no body");
        T.no(StreamSession.busy(404, BUSY), "only a 409");
        T.no(StreamSession.busy(200, BUSY), "never a good answer");
        T.no(StreamSession.busy((RommApi.Reply) null), "nothing");
    }

    public static void testA409IsStillNoAnswerToWaitFor() {
        T.no(StreamSession.again(409), "a 409 is an answer: only RomM's busy words ask again");
        T.yes(StreamSession.releaseAfter(false, false, false), "any other refusal of the first try still frees the console");
    }

    public static void testBusyAtFirstIsAskedAgainAndThenSaved() throws Exception {
        try (StartRig r = new StartRig()) {
            List<Long> waits = new ArrayList<>();
            StreamSession s = claimed(r, waits);
            r.answer(SAVE, 409, BUSY, 409, BUSY, 200, "{\"status\":\"ok\",\"saved\":true,\"released\":true}");
            StreamSession.End e = s.end(true);
            T.eq(3, r.count("server: save-and-exit"), "asked until RomM took it");
            T.eq(0, r.count("server: release"), "no release: " + r.order());
            T.eq("[3000, 6000]", waits.toString(), "the waits between the tries");
            T.yes(e.saved && e.over, "saved and over");
            T.no(e.held || e.kept || e.busy || e.unconfirmed || e.late, "nothing held, and no try went unanswered");
            T.eq(null, StreamSession.notSaved(true, e), "nothing to tell the player");
            T.eq("saved", StreamSession.outcome(e), "the log");
        }
    }

    public static void testStillBusyAtTheLastTryIsNeverReleasedUnsaved() throws Exception {
        try (StartRig r = new StartRig()) {
            List<Long> waits = new ArrayList<>();
            StreamSession s = claimed(r, waits);
            r.answer(SAVE, 409, BUSY);
            r.answer(RELEASE, 200, "{\"status\":\"released\"}");
            StreamSession.End e = s.end(true);
            T.eq(4, r.count("server: save-and-exit"), "every try");
            T.eq("[3000, 6000, 10000]", waits.toString(), "19 s of waits");
            T.eq(0, r.count("server: release"), "never released: that ends the game with nothing saved (" + r.order() + ")");
            T.yes(e.held && e.kept && e.busy, "still running, not saved");
            T.no(e.saved || e.over || e.overBefore || e.unconfirmed, "not saved, not over");
            T.eq(StreamSession.BUSY_WORDS, StreamSession.notSaved(true, e), "the player hears why, and that the game is still there");
            T.yes(StreamSession.outcome(e).startsWith("RomM was busy with the room to the last try (409, changing games): not saved, not released"), StreamSession.outcome(e));
            T.yes(StreamSession.heldWhy(true, 409, e.kept, e.unconfirmed, e.notRomm, e.busy).startsWith("RomM was busy with the room at every try of the save and quit (no release was sent"), "the log names the call");
        }
    }

    public static void testAnyOther409IsARefusalAsBefore() throws Exception {
        try (StartRig r = new StartRig()) {
            List<Long> waits = new ArrayList<>();
            StreamSession s = claimed(r, waits);
            r.answer(SAVE, 409, "{\"detail\":\"Session has no rom\"}");
            r.answer(RELEASE, 200, "{\"status\":\"released\"}");
            StreamSession.End e = s.end(true);
            T.eq(1, r.count("server: save-and-exit"), "a real no is not asked again");
            T.eq(1, r.count("server: release"), "and the console is freed, as before");
            T.eq("[]", waits.toString(), "no waiting");
            T.yes(e.over, "over");
            T.no(e.held || e.kept || e.busy || e.saved, "freed, not saved");
            T.eq("RomM couldn't save the game (409).", StreamSession.notSaved(true, e), "its words are unchanged");
        }
    }

    public static void testNoAnswerThenBusyMayHaveSaved() throws Exception {
        try (StartRig r = new StartRig()) {
            List<Long> waits = new ArrayList<>();
            StreamSession s = claimed(r, waits);
            // (the try that got no answer may be the one holding the room: it is still saving)
            r.answer(SAVE, 0, "", 409, BUSY);
            r.answer(RELEASE, 200, "{\"status\":\"released\"}");
            StreamSession.End e = s.end(true);
            T.eq(0, r.count("server: release"), "no release: " + r.order());
            T.yes(e.held && e.unconfirmed && e.late, "held, and whether it saved isn't known");
            T.no(e.busy || e.kept || e.saved, "not called 'not saved'");
            T.eq("The server didn't confirm the save.", StreamSession.notSaved(true, e), "the player's words for that");
        }
    }

    public static void testABusyReleaseIsAskedAgain() throws Exception {
        try (StartRig r = new StartRig()) {
            List<Long> waits = new ArrayList<>();
            StreamSession s = claimed(r, waits);
            r.answer(RELEASE, 409, BUSY, 200, "{\"status\":\"released\"}");
            StreamSession.End e = s.end(false);
            T.eq(2, r.count("server: release"), "asked again");
            T.eq(0, r.count("server: save-and-exit"), "quit without saving saves nothing");
            T.eq("[3000]", waits.toString(), "after the first wait");
            T.yes(e.over, "released");
            T.no(e.held || e.busy, "nothing held");
        }
    }

    public static void testAReleaseStillBusyAtTheLastTryKeepsTheNote() throws Exception {
        try (StartRig r = new StartRig()) {
            List<Long> waits = new ArrayList<>();
            StreamSession s = claimed(r, waits);
            r.answer(RELEASE, 409, BUSY);
            StreamSession.End e = s.end(false);
            T.eq(4, r.count("server: release"), "every try");
            T.yes(e.held && e.busy, "the console is still claimed: the note about the game stays");
            T.no(e.over || e.kept, "not over; nothing was to be saved");
            T.eq(null, StreamSession.notSaved(false, e), "no save was asked for, so no warning about one");
            T.eq("RomM was busy with the room at every try of the release", StreamSession.heldWhy(false, 409, e.kept, e.unconfirmed, e.notRomm, e.busy), "the log names the call");
        }
    }

    public static void testSavedButTheReleaseIsBusyIsAskedAgainToo() throws Exception {
        try (StartRig r = new StartRig()) {
            List<Long> waits = new ArrayList<>();
            StreamSession s = claimed(r, waits);
            r.answer(SAVE, 200, "{\"status\":\"ok\",\"saved\":true,\"released\":false}");
            r.answer(RELEASE, 409, BUSY, 200, "{\"status\":\"released\"}");
            StreamSession.End e = s.end(true);
            T.eq(1, r.count("server: save-and-exit"), "saved once");
            T.eq(2, r.count("server: release"), "the release is asked again");
            T.yes(e.saved && e.over, "saved and freed");
            T.no(e.held || e.busy, "nothing held");
        }
    }

    public static void testTheScreensSayItWithTheirOwnWords() {
        String running = Src.read("StreamRunning.java");
        T.yes(running.contains("done.busy\n") || running.contains("done.busy\r\n"), "Save and quit it (the busy page) has a line for it");
        T.yes(running.contains("\"RomM was busy with your game, so nothing was ended. Try again in a moment, or go back in.\""), "on the 'Your game is still running' page");
        String join = Src.part(Src.read("StreamActivity.java"), "    private void joinGame(", "\n    }\n");
        T.yes(join.contains("(partyGame || i < 1 || StreamSession.busy(r))"), "a join RomM was too busy for gets every try");
        T.yes(Src.before(join, "StreamSession.busy(rr) ? \"RomM is busy with that game. Try again in a moment.\"", "\"That game is no longer open to other players (\""),
                "and is never called closed to other players");
    }
}
