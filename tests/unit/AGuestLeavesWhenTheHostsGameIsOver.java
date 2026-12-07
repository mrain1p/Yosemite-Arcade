package com.yosemite.arcade;

/**
 * Item 12 (2026-12-07): the host ended the game and a guest saw "Connection lost", tried again three times and was
 * offered Reconnect / Save and quit. After a drop a guest now asks RomM's list of games open to others and the seat
 * itself (HostCheck): ended there and running nowhere means the host ended it ("Sam ended the game", Back only);
 * running, or no answer, keeps today's reconnect path. A network blip must never end a game that still runs.
 */
public class AGuestLeavesWhenTheHostsGameIsOver {

    public static void testRommListingTheGameMeansItRuns() {
        T.eq(HostCheck.RUNS, HostCheck.romm(200, true), "listed");
        T.eq(HostCheck.ENDED, HostCheck.romm(200, false), "answered without it");
        T.eq(HostCheck.UNKNOWN, HostCheck.romm(0, false), "no answer says nothing");
        T.eq(HostCheck.UNKNOWN, HostCheck.romm(502, false), "a server error says nothing");
        T.eq(HostCheck.UNKNOWN, HostCheck.romm(401, false), "signed out says nothing about the host's game");
    }

    public static void testTheSeatSaysWhetherWeStillHaveOurPlace() {
        T.eq(HostCheck.RUNS, HostCheck.seat(200), "our place is still there");
        for (int c : new int[]{401, 403, 404, 409}) T.eq(HostCheck.ENDED, HostCheck.seat(c), c + ": the session is gone");
        T.eq(HostCheck.UNKNOWN, HostCheck.seat(0), "no network");
        T.eq(HostCheck.UNKNOWN, HostCheck.seat(502), "a proxy in the way");
    }

    public static void testOverOnlyWhenNothingSaysItRuns() {
        T.yes(HostCheck.over(HostCheck.ENDED, HostCheck.ENDED), "both say it ended");
        T.yes(HostCheck.over(HostCheck.ENDED, HostCheck.UNKNOWN), "RomM says it ended, the seat didn't answer");
        T.yes(HostCheck.over(HostCheck.UNKNOWN, HostCheck.ENDED), "a friend's invite link: only the seat to ask");
        T.no(HostCheck.over(HostCheck.ENDED, HostCheck.RUNS), "the seat still has us (the host still saving): reconnect");
        T.no(HostCheck.over(HostCheck.RUNS, HostCheck.ENDED), "RomM still lists it: reconnect");
        T.no(HostCheck.over(HostCheck.UNKNOWN, HostCheck.UNKNOWN), "no answer anywhere is our network: reconnect");
    }

    public static void testTheListEntryMustBeTheGameWeJoined() {
        T.yes(HostCheck.sameGame("Sam", "snes", "romm-webstation-2", 22267, "sam", "snes", "romm-webstation-2", 22267), "the same");
        T.yes(HostCheck.sameGame("Sam", "snes", "", 22267, "Sam", "snes", "romm-webstation-2", 22267), "our join didn't name the seat");
        T.no(HostCheck.sameGame("Sam", "snes", "romm-webstation-2", 22267, "Sam", "snes", "romm-webstation", 22267), "another seat");
        T.no(HostCheck.sameGame("Sam", "snes", "", 22267, "Alex", "snes", "", 22267), "someone else's game of it");
        T.no(HostCheck.sameGame("Sam", "snes", "", 22267, "Sam", "nes", "", 22267), "another console");
        T.no(HostCheck.sameGame("", "snes", "", 22267, "", "snes", "", 22267), "no host known: never a match");
    }
}
