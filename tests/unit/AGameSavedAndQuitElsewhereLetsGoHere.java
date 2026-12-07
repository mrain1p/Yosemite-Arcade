package com.yosemite.arcade;

/**
 * "Save and quit it, then start this one" on a tablet ended the game a TV was showing, and the TV was never told: it
 * kept sending heartbeats for it and could later save over a new game on that seat. The device that ends it now
 * tells my other devices ("game-ended"), as going back in does ("game-moved"); who may heed such a word.
 */
public class AGameSavedAndQuitElsewhereLetsGoHere {

    public static void testTheScreenHoldingThatClaimHeedsMe() {
        T.yes(Lockout.aboutMyGame(false, "2026-12-06T10:00:00", "2026-12-06T10:00:00", "michael", "Michael"),
                "my own name, my own claim: let go");
    }

    public static void testAnotherClaimIsNotThisGame() {
        T.no(Lockout.aboutMyGame(false, "2026-12-06T10:00:00", "2026-12-06T10:05:00", "michael", "michael"),
                "a game started after it: never ended by a word about the old one");
        T.no(Lockout.aboutMyGame(false, null, "2026-12-06T10:00:00", "michael", "michael"), "nothing claimed here");
        T.no(Lockout.aboutMyGame(false, "2026-12-06T10:00:00", "", "michael", "michael"), "no claim named");
    }

    public static void testOnlyMyOwnNameCounts() {
        T.no(Lockout.aboutMyGame(false, "2026-12-06T10:00:00", "2026-12-06T10:00:00", "sam", "michael"), "someone else can't end my game");
        T.no(Lockout.aboutMyGame(false, "2026-12-06T10:00:00", "2026-12-06T10:00:00", "", ""), "not in the hangout yet: nobody is me");
        T.no(Lockout.aboutMyGame(false, "2026-12-06T10:00:00", "2026-12-06T10:00:00", "michael", null), "no name yet");
    }

    public static void testAGuestNeverHeedsIt() {
        T.no(Lockout.aboutMyGame(true, "2026-12-06T10:00:00", "2026-12-06T10:00:00", "michael", "michael"),
                "a joined player's game is the host's: the host's game-over ends it");
    }

    /**
     * The phone's save and quit ended the TV's game; the TV's heartbeat found it over (404) a moment before the phone's
     * word came, put up "Session ended", and then ignored the word because it was "ending". It now hears it.
     */
    public static void testAScreenThatFoundItOverFirstStillHearsTheWord() {
        T.yes(Lockout.heedEnded(false, false), "playing on: let go");
        T.yes(Lockout.heedEnded(false, true), "found over, waiting a moment for the word: here it is");
        T.yes(Lockout.heedEnded(true, true), "\"Session ended\" up already: the word replaces it");
        T.no(Lockout.heedEnded(true, false), "this screen is ending the game itself: nothing more to say");
    }
}
