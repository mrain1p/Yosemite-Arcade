package com.yosemite.arcade;

/**
 * By finger, a game page's sections under "Your in-game saves" (Screenshots, About, other versions, More like this)
 * wait while the saves are still being read and may show (GameData.belowSavesWait), at most BELOW_SAVES_MS, after
 * which the saves' place is kept; a refresh waits for its own new read (GameData.savesSettled). A TV draws them at
 * once.
 * Incident (phone mode, 2026-12-06): on a cold open of a game page Screenshots showed right under the save states,
 * then the in-game saves came in above it and pushed it off the screen; a tap meant for it could land on a save.
 */
public final class AGamePageDrawsNothingTheSavesWouldPushDown {

    public static void testByFingerTheSectionsUnderTheSavesWaitForThem() {
        T.yes(GameData.belowSavesWait(true, false, true), "saves still being read: Screenshots and the rest wait");
    }

    public static void testOnceTheSavesAreReadNothingWaits() {
        T.no(GameData.belowSavesWait(true, true, true), "saves read (a turn or a refresh draws the page again)");
    }

    public static void testAGameWithNoStreamSavesWaitsForNothing() {
        T.no(GameData.belowSavesWait(true, false, false), "no saves to read: the whole page at once");
    }

    public static void testATvDrawsEverythingAtOnce() {
        T.no(GameData.belowSavesWait(false, false, true), "a TV: as it always did");
    }

    /**
     * Back from playing the page is drawn again while the saves are read again: the last read's answer, when it
     * showed nothing, is not final (the first in-game save just made comes in with the new read).
     */
    public static void testARefreshsNewReadIsNotFinalWhileNothingShows() {
        T.no(GameData.savesSettled(true, true, false), "last read showed nothing, a new one under way");
        T.yes(GameData.savesSettled(true, true, true), "their section shows: a new read only changes its tiles");
        T.yes(GameData.savesSettled(true, false, false), "the newest read is in and has nothing: nothing will come");
        T.no(GameData.savesSettled(false, true, false), "never read yet");
        T.yes(GameData.belowSavesWait(true, GameData.savesSettled(true, true, false), true),
                "so by finger Screenshots and the rest wait (or the saves' place is kept)");
    }

    public static void testTheWaitIsShort() {
        T.yes(GameData.BELOW_SAVES_MS > Hands.QUIET_MS && GameData.BELOW_SAVES_MS <= 5000,
                "long enough for a normal read, short enough that a slow server still shows the page");
    }
}
