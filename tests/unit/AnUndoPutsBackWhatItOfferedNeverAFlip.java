package com.yosemite.arcade;

/**
 * Favorites.change: a favorites press is decided when it is pressed (in, or out), and RomM is asked only for what its
 * Favorites collection doesn't hold yet. So "Removed from favorites · undo" puts the game back in, also after another
 * quick press already did: nothing is taken out. Review 2026-12-12 (library-signin 5): the undo ran the toggle again,
 * which read RomM's set at its turn, and on a slow server it removed the game a second press had put back.
 */
public final class AnUndoPutsBackWhatItOfferedNeverAFlip {

    public static void testPuttingBackSomethingNotThereAddsIt() {
        T.eq("POST", Favorites.change(false, true), "not in favorites: add");
    }

    public static void testPuttingBackSomethingAlreadyThereSendsNothing() {
        T.eq(null, Favorites.change(true, true), "a newer press put it back already: nothing, never a remove");
    }

    public static void testTakingOutIsOnlyEverATakeOut() {
        T.eq("DELETE", Favorites.change(true, false), "in favorites: remove");
        T.eq(null, Favorites.change(false, false), "already out: nothing, never an add");
    }
}
