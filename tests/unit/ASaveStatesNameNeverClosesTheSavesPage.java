package com.yosemite.arcade;

/**
 * A save state's slot is read from its file name (GameSaves.slotOf). Until 2026-12-15 a name with a long run of
 * digits after "slot", "state" or ".st" (a date or an id run together) was more than an int holds, and the saves page
 * closed the app. Such a name has no slot.
 */
public final class ASaveStatesNameNeverClosesTheSavesPage {

    public static void testTheSlotIsReadFromTheName() {
        T.eq(2, GameSaves.slotOf("Zelda slot 2.state"), "slot 2");
        T.eq(3, GameSaves.slotOf("zelda.st3"), "RetroArch's .st3");
        T.eq(0, GameSaves.slotOf("Zelda.state0"), "slot 0");
        T.eq(7, GameSaves.slotOf("Zelda SLOT_1 state-7.bin"), "the last number so marked");
        T.eq(-1, GameSaves.slotOf("Zelda.state"), "no number: no slot");
        T.eq(-1, GameSaves.slotOf(""), "no name");
        T.eq(-1, GameSaves.slotOf(null), "none at all");
    }

    public static void testANumberTooLongForASlotIsNoSlot() {
        T.eq(-1, GameSaves.slotOf("Zelda.state20261215093000"), "a date run together");
        T.eq(-1, GameSaves.slotOf("game slot 99999999999.state"), "eleven digits");
        T.eq(2147483647, GameSaves.slotOf("game.st2147483647"), "the largest an int holds still reads");
    }
}
