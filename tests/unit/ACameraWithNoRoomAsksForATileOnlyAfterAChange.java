package com.yosemite.arcade;

/**
 * TileAsks: a friend's camera with no tile asks the main thread for one (RoomMedia.tileFor) once at a time, and one the
 * four tiles had no room for asks again only after something changed that could make room (a tile gone, the People
 * setting, who is in the room); its frames are dropped where they arrive until then. Review 2026-12-08, RM-C14: a fifth
 * camera posted to the main thread on every frame, about 20 a second, for the whole game.
 */
public final class ACameraWithNoRoomAsksForATileOnlyAfterAChange {

    public static void testOneAskAtATime() {
        TileAsks a = new TileAsks();
        T.yes(a.ask("cam5"), "its first frame asks");
        T.no(a.ask("cam5"), "the next frames don't while that ask waits");
        T.yes(a.ask("cam6"), "another camera asks for itself");
        a.answered("cam5", true, a.round());
        T.no(a.noRoomFor("cam5"), "it has its tile: its frames go on to it");
    }

    public static void testTurnedAwayItAsksNoMoreUntilSomethingChanges() {
        TileAsks a = new TileAsks();
        T.yes(a.ask("cam5"), "asks");
        a.answered("cam5", false, a.round()); // four tiles shown, nobody gives way
        T.yes(a.noRoomFor("cam5"), "turned away: its frames are dropped where they arrive");
        int posts = 0;
        for (int frame = 0; frame < 20 * 60; frame++) if (a.ask("cam5")) posts++;
        T.eq(0, posts, "a minute of its frames: not one post to the main thread");
        a.changed(); // a tile went
        T.no(a.noRoomFor("cam5"), "a tile went: it may fit now");
        T.yes(a.ask("cam5"), "and asks once more");
        T.no(a.ask("cam5"), "once");
    }

    public static void testAChangeWhileTheMainThreadDecidedIsNotLost() {
        TileAsks a = new TileAsks();
        T.yes(a.ask("cam5"), "asks");
        int decidedIn = a.round();
        a.changed(); // someone left the room while the main thread was deciding
        a.answered("cam5", false, decidedIn);
        T.no(a.noRoomFor("cam5"), "the answer is from before the change: not turned away");
        T.yes(a.ask("cam5"), "it asks again with its next frame");
    }
}
