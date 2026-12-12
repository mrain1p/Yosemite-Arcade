package com.yosemite.arcade;

/**
 * NoteWords: a short note (the pill in the bottom right corner) is shown as what happened and, under it, what to do
 * or what follows; and it stays long enough to be read. Before, every note was one run of words for 3 s:
 * "Sam asks to join  ·  this console can't open a running game. Start it with Others can join on." was gone before it
 * was read, and nothing in it stood out as the thing to do.
 */
public final class ANoteSaysWhatHappenedThenWhatToDo {

    public static void testADotBetweenTheTwoPartsCutsThem() {
        String[] p = NoteWords.split("Sam joined with a phone  ·  player 2");
        T.eq("Sam joined with a phone", p[0], "what happened");
        T.eq("Player 2", p[1], "what follows, as a line of its own (so with a capital)");
        p = NoteWords.split("Phones removed · scan the new code to come back");
        T.eq("Phones removed", p[0], "one space around the dot cuts too");
        T.eq("Scan the new code to come back", p[1], "what to do");
    }

    public static void testTwoSentencesAreCutAfterTheFirst() {
        String[] p = NoteWords.split("RomM didn't save that. Try again.");
        T.eq("RomM didn't save that", p[0], "the heading has no full stop");
        T.eq("Try again.", p[1], "what to do");
        p = NoteWords.split("Yosemite Arcade 0.27.83 is out. Get it in Settings, Updates & about.");
        T.eq("Yosemite Arcade 0.27.83 is out", p[0], "a version's dots are not a sentence's end");
        T.eq("Get it in Settings, Updates & about.", p[1], "what to do");
    }

    public static void testOneSentenceStaysWhole() {
        T.eq(null, NoteWords.split("Added to favorites")[1], "nothing under it");
        T.eq("Saved Home.", NoteWords.split("Saved Home.")[0], "a full stop at the very end cuts nothing");
        T.eq(null, NoteWords.split("Saved Home.")[1], "and nothing follows");
        T.eq("", NoteWords.split(null)[0], "no words, no crash");
    }

    public static void testAChatLineIsTheNameAndTheirOwnWords() {
        String[] p = NoteWords.split("Sam:  gg. one more?");
        T.eq("Sam", p[0], "who said it");
        T.eq("gg. one more?", p[1], "their words as they wrote them: no capital put in, not cut again");
    }

    public static void testALongNoteStaysLongEnoughToRead() {
        T.eq(3000L, NoteWords.readMs("Saved", 3000), "a short note keeps the time it asked for");
        String ask = "Sam asks to join  ·  this console can't open a game that is already running. To let people in, start it with Others can join on.";
        T.yes(NoteWords.readMs(ask, 3000) >= 8000, "a long one stays as long as its words take: " + NoteWords.readMs(ask, 3000));
        T.eq(12_000L, NoteWords.readMs(ask + ask + ask, 3000), "never longer than 12 s by itself");
        T.eq(180_000L, NoteWords.readMs("Saving, then opening your game to others", 180_000), "a caller's longer time stands");
    }
}
