package com.yosemite.arcade;

/**
 * "Others can join" on a running game saves, quits and starts again "from the newest save", which the next start reads
 * from RomM's list. The restart waits until the state just made is on that list; started at once, it could read the
 * list a moment too early and quietly begin from the save before (review 2026-12-26, 4; RomM listed it 0.3 s after
 * its answer when measured, so this is a guard, not a seen loss).
 */
public class ARestartWaitsForItsSaveToBeListed {
    public static void testASavedGameWaitsForTheList() {
        T.yes(StreamSession.waitsForTheList(true, false, false, new int[]{550}), "saved, the list as it was is known");
    }

    public static void testNothingToWaitFor() {
        T.no(StreamSession.waitsForTheList(false, false, false, new int[]{550}), "not saved: it is not started again at all");
        T.no(StreamSession.waitsForTheList(true, true, false, new int[]{550}), "the list already showed it");
        T.no(StreamSession.waitsForTheList(true, false, true, null), "a console with no save states");
        T.no(StreamSession.waitsForTheList(true, false, false, null), "the list as it was isn't known: nothing to compare");
    }

    public static void testTheRestartAsksBeforeItStartsAgain() {
        String again = Src.part(Src.read("StreamHangout.java"), "void restartJoinable(final boolean open)", "\"arcade-stream-reopen\"");
        T.yes(Src.before(again, "s.listedSince(e.before)", "a.startActivity(again)"), "the wait stands before the start");
    }
}
