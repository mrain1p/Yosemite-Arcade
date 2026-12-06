package com.yosemite.arcade;

/**
 * Going back into your own game after the app closed: the container may not be known (another device started it).
 * RomM answers 404 to an empty "container=", so heartbeats failed without a word and RomM ended the game
 * 3 minutes later. Without a container RomM takes your own game on that console, told apart by claimed_at.
 */
public class ARunningGameIsReachedWithoutNamingItsContainer {
    public static void testAKnownContainerIsNamed() {
        T.eq("container=romm-streaming-1&claimed_at=2026-12-06T10%3A00%3A00", StreamSession.query("romm-streaming-1", "2026-12-06T10:00:00"),
                "container first, then claimed_at");
    }

    public static void testAnEmptyContainerIsLeftOut() {
        T.eq("claimed_at=2026-12-06T10%3A00%3A00", StreamSession.query("", "2026-12-06T10:00:00"), "no empty container=");
        T.eq("claimed_at=2026-12-06T10%3A00%3A00", StreamSession.query(null, "2026-12-06T10:00:00"), "no container at all");
    }

    public static void testClaimedAtIsAlwaysSent() {
        T.yes(StreamSession.query(null, null).startsWith("claimed_at="), "even empty: RomM must never pick a game by itself");
    }
}
