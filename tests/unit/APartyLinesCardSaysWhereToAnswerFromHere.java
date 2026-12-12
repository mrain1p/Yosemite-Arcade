package com.yosemite.arcade;

/**
 * StreamActivity.partyHint: a party line over the running game says where it is answered, by where the player is.
 * Two-TV pass 2026-12-11: the card said "Open the game menu to answer" while the game menu was open.
 */
public final class APartyLinesCardSaysWhereToAnswerFromHere {

    public static void testInTheGameItNamesTheMenu() {
        T.eq("Open the game menu to answer", StreamActivity.partyHint(false, false), "the menu is closed");
        T.eq("Open the game menu to answer", StreamActivity.partyHint(false, true), "closed, whatever tab it would open on");
    }

    public static void testWithTheMenuOpenItNamesTheTab() {
        T.eq("Answer under Party", StreamActivity.partyHint(true, false), "the menu is open on Game");
    }

    public static void testOnThePartyTabThereIsNothingToSay() {
        T.eq(null, StreamActivity.partyHint(true, true), "the line and its answer are right there");
    }
}
