package com.yosemite.arcade;

/**
 * StreamSession.outcome, the event log's word for "Save and quit it" (StreamRunning): what is known, never "not saved"
 * when it may have been (review 2026-12-12 X2). Seen on the TV emulator: a save and quit held back 40 s, its first
 * try given up at 30 s; the next found the game over already (404, status ended), and the log said "not saved, 404"
 * while the save state was on RomM.
 */
public final class ASaveAnsweredTooLateIsNotLoggedAsLost {

    private static StreamSession.End end(int code, String body) {
        StreamSession.End e = new StreamSession.End();
        e.reply = new RommApi.Reply(code, body);
        return e;
    }

    public static void testAFirstTryWithNoAnswerThenOverSaysItMostLikelySaved() {
        StreamSession.End e = end(404, "{}");
        e.overBefore = true;
        e.over = true;
        e.late = true;
        e.unconfirmed = true; // (as StreamSession.end leaves it: a 404 after a try with no answer releases nothing)
        String s = StreamSession.outcome(e);
        T.no(s.contains("not saved"), "not \"not saved\": " + s);
        T.yes(s.contains("most likely saved"), s);
    }

    public static void testARefusalAfterNoAnswerIsNotKnown() {
        StreamSession.End e = end(409, "{}");
        e.unconfirmed = true;
        e.held = true;
        e.late = true;
        String s = StreamSession.outcome(e);
        T.no(s.contains("not saved"), s);
        T.yes(s.contains("isn't known"), s);
    }

    public static void testNoAnswerAtAllIsNotKnownEither() {
        StreamSession.End e = end(0, "");
        e.held = true;
        e.late = true;
        T.yes(StreamSession.outcome(e).contains("isn't known"), StreamSession.outcome(e));
    }

    public static void testWhatRommAnsweredIsSaidAsItWas() {
        StreamSession.End ok = end(200, "{\"saved\":true}");
        ok.saved = true;
        ok.over = true;
        T.eq("saved", StreamSession.outcome(ok), "saved");
        StreamSession.End refused = end(422, "{}");
        refused.over = true;
        T.eq("not saved, 422", StreamSession.outcome(refused), "a real refusal to the first try is not saved");
        StreamSession.End elsewhere = end(404, "{}");
        elsewhere.overBefore = true;
        elsewhere.over = true;
        T.no(StreamSession.outcome(elsewhere).contains("not saved"), "over before this end, answered at once: ended elsewhere");
    }
}
