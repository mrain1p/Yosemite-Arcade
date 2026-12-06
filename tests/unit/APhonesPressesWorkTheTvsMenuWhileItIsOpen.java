package com.yosemite.arcade;

/**
 * PadRoute (this phone as a controller): while the TV says its game menu is open, buttons and the left stick work
 * the menu; a press that went to the TV is let go there too, so neither the game nor the menu is left with a held
 * button. As the phone page does it.
 */
public final class APhonesPressesWorkTheTvsMenuWhileItIsOpen {

    public static void testWithoutTheMenuEverythingGoesToTheGame() {
        PadRoute r = new PadRoute();
        T.no(r.button(0, 1, 1000), "A goes to the game");
        T.no(r.button(0, 0, 1050), "and is let go in the game");
        T.no(r.axis(0, -1, 1000), "the stick goes to the game");
    }

    public static void testAnOpenMenuTakesThePresses() {
        PadRoute r = new PadRoute();
        T.yes(r.menu(true, 1000), "the menu just opened: let go of what is held");
        T.no(r.menu(true, 2000), "the next word is not a new opening");
        T.yes(r.button(12, 1, 2100), "D-pad up to the menu");
        T.yes(r.button(12, 0, 2200), "and its release to the menu");
        T.yes(r.axis(1, 0.8f, 2300), "the left stick to the menu");
        T.yes(r.axis(1, 0, 2400), "and back to the middle there");
        T.no(r.axis(2, 0.8f, 2300), "the right stick never moves the menu");
    }

    public static void testAPressThatWentToTheTvIsLetGoThereAfterTheMenuCloses() {
        PadRoute r = new PadRoute();
        r.menu(true, 1000);
        T.yes(r.button(0, 1, 1100), "A pressed in the menu");
        r.menu(false, 1200);
        T.yes(r.button(0, 0, 1300), "its release still goes to the TV");
        T.no(r.button(0, 1, 1400), "the next press is the game's");
    }

    public static void testAStickStillPushedWhenTheMenuClosesIsLetGoInTheGame() {
        PadRoute r = new PadRoute();
        r.menu(true, 1000);
        T.yes(r.axis(1, 0.8f, 1100), "the stick moves the menu");
        r.menu(false, 1200);
        T.no(r.axis(1, 0.9f, 1300), "the menu closed, the stick still pushed: its next move is the game's");
        T.no(r.axis(1, 0, 1400), "and back to the middle in the game too, where it was pushed last");
        T.no(r.axis(1, 0, 1500), "nothing more goes to the TV");
    }

    public static void testAStickLetGoInTheMenuEndsThere() {
        PadRoute r = new PadRoute();
        r.menu(true, 1000);
        T.yes(r.axis(0, -1, 1100), "the stick moves the menu");
        r.menu(false, 1200);
        T.yes(r.axis(0, 0, 1300), "let go without moving again: the middle goes to the TV, where it was pushed");
        T.no(r.axis(0, 0.5f, 1400), "the next push is the game's");
    }

    public static void testAPressHeldInTheGameIsLetGoInTheGame() {
        PadRoute r = new PadRoute();
        T.no(r.button(1, 1, 1000), "B held in the game");
        r.menu(true, 1100);
        T.no(r.button(1, 0, 1200), "its release goes to the game, where it was pressed");
    }

    public static void testTheMenuCountsAsClosedWhenTheTvGoesQuiet() {
        PadRoute r = new PadRoute();
        r.menu(true, 1000);
        T.yes(r.menuOpen(1000 + PadRoute.MENU_MS - 1), "still open just before the word runs out");
        T.no(r.menuOpen(1000 + PadRoute.MENU_MS), "closed without a new word");
        T.no(r.button(0, 1, 1000 + PadRoute.MENU_MS + 10), "the press goes to the game again");
    }

    public static void testTheHeaderNamesTheHost() {
        T.eq("on Sam's TV", PadRoute.on("Sam", "TV"), "a known host");
        T.eq("on the phone", PadRoute.on("  ", "phone"), "no name");
        T.eq("on the TV", PadRoute.on(null, "TV"), "no name at all");
    }
}
