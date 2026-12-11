package com.yosemite.arcade;

/**
 * GameEnd.worthAsking: which connection drops make the app ask RomM whether the game is over. Your own game ended
 * on the server two seconds after its first picture said "Connection lost ... check the TV's network" (Fire TV,
 * 2026-12-11): only a game that already ran was asked about.
 */
public final class ADropWhileYourGameStartsIsAskedAboutToo {

    public static void testARunningGameIsAlwaysAskedAbout() {
        T.yes(GameEnd.worthAsking(true, false, true), "your own game, running");
        T.yes(GameEnd.worthAsking(true, true, true), "a guest in a running game");
    }

    public static void testYourOwnGameIsAskedAboutFromItsFirstPicture() {
        T.yes(GameEnd.worthAsking(false, false, true), "still starting, the picture came: ask");
    }

    public static void testBeforeTheFirstPictureTheStartReadsRommItself() {
        T.no(GameEnd.worthAsking(false, false, false), "no picture yet: the start's own status read decides");
    }

    public static void testAGuestStillStartingIsNotAskedAbout() {
        // (a host letting someone into a closed game ends it and starts it again: RomM lists nothing in between)
        T.no(GameEnd.worthAsking(false, true, true), "a guest, picture came, not running yet");
        T.no(GameEnd.worthAsking(false, true, false), "a guest, no picture yet");
    }

    public static void testTheAskItselfStillComesOnceEveryFiveSeconds() {
        GameEnd e = new GameEnd();
        T.eq(GameEnd.Act.START, e.ask(1000, false), "the first drop: ask");
        T.eq(GameEnd.Act.NOW, e.ask(1500, false), "a second drop while it is under way: its answer decides");
        e.answered();
        T.eq(GameEnd.Act.NOTHING, e.ask(3000, false), "answered, and under five seconds since: nothing");
        T.eq(GameEnd.Act.START, e.ask(1000 + GameEnd.ASK_EVERY_MS, false), "five seconds on: ask again");
    }
}
