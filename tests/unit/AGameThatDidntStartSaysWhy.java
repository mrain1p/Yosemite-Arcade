package com.yosemite.arcade;

/** Review L2: a claimed game that never started said only "didn't start in time", whatever RomM last answered. */
public final class AGameThatDidntStartSaysWhy {
    public static void testTheLastAnswerGivesTheWords() {
        T.yes(StreamStart.notInTimeWords(0).contains("stopped answering"), "no answer");
        T.yes(StreamStart.notInTimeWords(502).contains("502"), "a server error");
        T.eq("The game didn't start in time.", StreamStart.notInTimeWords(200), "it answered, the game was just slow");
    }
}
