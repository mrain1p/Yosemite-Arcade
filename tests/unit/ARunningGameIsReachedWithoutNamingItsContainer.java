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

    /**
     * A game another device started: its container comes from RomM's activity, which can name the wrong one. Every
     * heartbeat got 404 and RomM ended the game 3 minutes later; a save and quit failed with 404. Now a 404 that named
     * a container is asked once more without it.
     */
    public static void testA404ThatNamedAContainerIsAskedAgainWithoutIt() {
        T.yes(StreamSession.askWithoutContainer(404, "romm-streaming-2"), "named a container RomM found nothing in");
        T.no(StreamSession.askWithoutContainer(404, null), "named none: the 404 is RomM's answer about the claim");
        T.no(StreamSession.askWithoutContainer(404, ""), "an empty one is never sent");
        T.no(StreamSession.askWithoutContainer(200, "romm-streaming-2"), "went through");
        T.no(StreamSession.askWithoutContainer(0, "romm-streaming-2"), "no answer: asked again as before, not without the container");
    }

    public static void testClaimedAtIsAlwaysSent() {
        T.yes(StreamSession.query(null, null).startsWith("claimed_at="), "even empty: RomM must never pick a game by itself");
    }
}
