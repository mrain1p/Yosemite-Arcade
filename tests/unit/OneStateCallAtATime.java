package com.yosemite.arcade;

/**
 * Save state and Load state each wait up to 30 s for the emulator, on the game's one work thread, where the
 * keep-alive runs too. A few presses queued against a slow server kept it from RomM for minutes (review 2026-12-26,
 * 15). One at a time: a press while one is on its way says so.
 */
public class OneStateCallAtATime {
    public static void testAPressWhileOneIsOnItsWayAsksNothing() {
        T.yes(StreamMenu.takesStatePress(false), "nothing on its way");
        T.no(StreamMenu.takesStatePress(true), "the last one hasn't answered yet");
    }

    public static void testTheAnswerFreesTheNextPress() {
        String now = Src.part(Src.read("StreamMenu.java"), "private void stateSlotNow(boolean save, int slot)", "\n    }\n");
        T.yes(Src.before(now, "if (!takesStatePress(stateBusy))", "a.work.post("), "checked before anything is queued");
        T.yes(Src.before(now, "a.main.post(() -> {", "stateBusy = false;"), "and let go when the answer is in");
    }
}
