package com.yosemite.arcade;

/**
 * Twenty seconds with nothing arriving reads as "the game stopped on the server". The end still asks for a save first:
 * an emulator that only hung can make one. It was released without a save at once (review 2026-12-26, 9). A dead one
 * answers "not saved", and the console is then freed even where a running game would be kept.
 */
public class AGameThatSeemsStoppedIsSavedIfItCanBe {
    public static void testTheEndAsksForASave() {
        String stopped = Src.part(Src.read("StreamActivity.java"), "void stoppedOnServer(String heading, String message)", "\n    }\n");
        T.yes(stopped.contains("endSession(!guest(), "), "a save for the host's own game; a guest has none");
        T.yes(Src.before(stopped, "session.emulatorGone = true;", "endSession("), "and the end knows the emulator looks gone");
    }

    public static void testADeadEmulatorsConsoleIsFreed() {
        T.yes(StreamSession.freesAfterStop(true, true, false, false), "not saved, not freed, nothing runs: freed");
        T.no(StreamSession.freesAfterStop(false, true, false, false), "a running game with that answer is kept (rule 8)");
        T.no(StreamSession.freesAfterStop(true, true, true, false), "saved: the usual release follows");
        T.no(StreamSession.freesAfterStop(true, true, false, true), "freed already");
        T.no(StreamSession.freesAfterStop(true, false, false, false), "a refusal has its own rule");
    }

    public static void testThePageDoesNotSayNothingWasSaved() {
        T.no(StreamGameOver.STOPPED_WORDS.contains("Nothing was saved"), "it may have been");
    }
}
