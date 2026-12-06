package com.yosemite.arcade;

/**
 * KeeperOwner (PartyService's game keeper on a phone): the screen that held last owns it. A controller screen left
 * behind, whose 2-minute wait runs out while a game started since holds the keeper, must not let go of that game.
 */
public final class OnlyTheScreenHoldingTheGameKeeperLetsGo {

    public static void testTheScreenThatHoldsItMayLetGo() {
        KeeperOwner k = new KeeperOwner();
        Object pad = new Object();
        k.take(pad);
        T.yes(k.is(pad), "the controller screen holds it");
        T.yes(k.mayChange(pad), "and may let go");
    }

    public static void testANewerScreenTakesItOver() {
        KeeperOwner k = new KeeperOwner();
        Object pad = new Object(), game = new Object();
        k.take(pad);
        k.take(game);
        T.no(k.is(pad), "the controller screen left behind no longer holds it");
        T.no(k.mayChange(pad), "its wait running out lets go of nothing");
        T.yes(k.is(game), "the game started since holds it");
        T.yes(k.mayChange(game), "and lets go of it when it ends");
    }

    public static void testNobodyHoldingItAnyoneMayLetGo() {
        KeeperOwner k = new KeeperOwner();
        Object a = new Object();
        T.no(k.is(a), "never held: nobody holds it");
        T.yes(k.mayChange(a), "never held: letting go is harmless");
        k.take(a);
        k.clear();
        T.no(k.is(a), "let go: nobody holds it");
        T.yes(k.mayChange(new Object()), "let go: anyone may");
        T.no(k.is(null), "no screen is never the owner");
    }
}
