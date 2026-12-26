package com.yosemite.arcade;

import java.util.Arrays;

/**
 * Watch or play, between devices. A guest's TV or phone that chose says so to the host's room as a kind (RoomLink
 * WATCHES / PLAYS): a watcher holds no player seat and is named "watching" on every list, still takes the game's
 * picture, and is seated again only when it asks. The choice itself (WatchChoice) sticks within a party.
 */
public final class AWatcherHoldsNoSeatUntilTheyAsk {

    public static void testAWatcherIsGivenNoSeatAndOneThatAsksIs() {
        T.no(RoomLink.holdsNoSeat(null), "a device that said nothing is seated as ever");
        T.yes(RoomLink.holdsNoSeat(1), "a phone that only talks holds none");
        T.no(RoomLink.holdsNoSeat(2), "a phone as a controller plays");
        T.yes(RoomLink.holdsNoSeat(RoomLink.WATCHES), "a device that watches holds none, and gives back what it held");
        T.no(RoomLink.holdsNoSeat(RoomLink.PLAYS), "one that asked to play is seated again");
    }

    public static void testAWatcherStillTakesTheGamesPicture() {
        T.yes(RoomLink.takesPicture(null), "a guest's TV that said nothing shows the game");
        T.yes(RoomLink.takesPicture(RoomLink.WATCHES), "watching is the picture without a seat: the host keeps sending it");
        T.yes(RoomLink.takesPicture(RoomLink.PLAYS), "and so does playing in the app");
        T.no(RoomLink.takesPicture(1), "a phone that only talks shows none");
        T.no(RoomLink.takesPicture(2), "nor a phone as a controller");
    }

    public static void testEveryListSaysWhoIsWatching() {
        T.eq("watching", RoomLink.roleWord("participant", RoomLink.WATCHES, Arrays.asList(2)),
                "watching from the moment it says so, also while its seat is still on its way back");
        T.eq("player 2", RoomLink.roleWord("participant", RoomLink.PLAYS, Arrays.asList(2)), "a player again by its seat");
        T.eq("joined", RoomLink.roleWord("participant", RoomLink.PLAYS, Arrays.<Integer>asList()), "asked to play, no seat yet");
        T.eq("watching", RoomLink.roleWord("readonly", null, Arrays.<Integer>asList()), "a watcher's link, as before");
        T.eq("talking", RoomLink.roleWord("participant", 1, Arrays.<Integer>asList()), "a phone that only talks, as before");
        T.eq("players 2 and 3", RoomLink.roleWord("participant", null, Arrays.asList(2, 3)), "a guest with two players, as before");
    }

    public static void testTheChoiceIsSaidOnlyOnceItWasMade() {
        WatchChoice.forget();
        WatchChoice w = new WatchChoice(false, null);
        T.no(w.watching(), "a game starts as a player");
        T.no(w.chosen(), "and says no kind: the host seats it as ever");
        T.yes(w.set(true, null), "Just watch");
        T.yes(w.watching(), "watching");
        T.eq(RoomLink.WATCHES, w.kind(), "the host hears that it watches");
        T.no(w.set(true, null), "twice is nothing new");
        T.yes(w.set(false, null), "Take a seat");
        T.yes(w.chosen(), "a choice was made: the host is told on every connect, or it would keep the old word");
        T.eq(RoomLink.PLAYS, w.kind(), "and hears that it plays");
    }

    public static void testJoiningWithWatchStartsWithoutASeat() {
        WatchChoice.forget();
        WatchChoice w = new WatchChoice(true, null);
        T.yes(w.watching(), "joined with Watch");
        T.yes(w.chosen(), "said to the host at once");
        T.no(new WatchChoice(false, null).watching(), "the next game, outside a party, starts as a player again");
    }

    public static void testTheChoiceSticksWithinAParty() {
        WatchChoice.forget();
        WatchChoice first = new WatchChoice(false, "party-1");
        first.set(true, "party-1");
        T.yes(new WatchChoice(false, "party-1").watching(), "the party's next game: still watching, the host's pick seats no watcher");
        T.no(new WatchChoice(false, "party-2").watching(), "another party starts as a player");
        T.no(new WatchChoice(false, null).watching(), "and so does a game outside any party");
        WatchChoice next = new WatchChoice(false, "party-1");
        next.set(false, "party-1");
        T.no(new WatchChoice(false, "party-1").watching(), "took a seat: a player in the party's games from then on");
    }
}
