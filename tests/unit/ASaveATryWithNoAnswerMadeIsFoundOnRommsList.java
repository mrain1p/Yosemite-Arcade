package com.yosemite.arcade;

/**
 * A save-and-quit try that got no answer may still have saved. What RomM says to the next try ("not saved, freed"
 * while the first was saving, or a refusal) doesn't know; RomM's list of the game's save states does. The app reads
 * that list as the end begins and again before it warns (review 2026-12-26, 3).
 */
public class ASaveATryWithNoAnswerMadeIsFoundOnRommsList {
    public static void testTheListIsAskedOnlyWhenATryWentUnanswered() {
        T.yes(StreamSession.asksTheList(true, true, false, false), "then 'not saved, freed' to the next try");
        T.yes(StreamSession.asksTheList(true, false, false, false), "then a refusal");
        T.no(StreamSession.asksTheList(false, true, false, false), "RomM answered the only try: its word stands");
        T.no(StreamSession.asksTheList(true, true, true, false), "saved anyway");
        T.no(StreamSession.asksTheList(true, true, false, true), "a console that makes no save states");
    }

    public static void testANewerStateIsTheProof() {
        T.yes(StreamSession.newerState(new int[]{550, 548}, new int[]{553, 550, 548}), "one more, newer");
        T.yes(StreamSession.newerState(new int[0], new int[]{553}), "the first state of this game");
        T.no(StreamSession.newerState(new int[]{553, 550}, new int[]{553, 550}), "the same list");
        T.no(StreamSession.newerState(new int[]{553}, new int[0]), "none now");
    }

    public static void testNothingKnownIsNeverProof() {
        T.no(StreamSession.newerState(null, new int[]{553}), "the list as it was isn't known");
        T.no(StreamSession.newerState(new int[]{550}, null), "RomM doesn't answer now");
    }

    public static void testTheListIsReadBesideTheSaveNeverAheadOfIt() {
        String end = Src.part(Src.read("StreamSession.java"), "    End end(boolean save) {", "\n    }\n");
        T.yes(Src.before(end, "look.start();", "e.reply = insist(save, unanswered);"), "started first");
        T.yes(Src.before(end, "e.reply = insist(save, unanswered);", "look.join("), "and waited for only after the save was asked");
    }

    public static void testAProvenSaveIsNotWarnedAbout() {
        StreamSession.End e = new StreamSession.End();
        e.reply = new RommApi.Reply(200, "{\"status\":\"ok\",\"saved\":false,\"released\":true}");
        e.saved = true; // (what end() sets once the list shows the state)
        e.byList = true;
        T.eq(null, StreamSession.notSaved(true, e), "no 'not saved' over a save that is there");
        T.yes(StreamSession.outcome(e).startsWith("saved (a try with no answer made it"), "and the log says how it is known");
    }
}
