package com.yosemite.arcade;

/**
 * StreamPicture.keepWhileAway: a phone's player steps away and the game waits 5 minutes. A host whose game others
 * may be watching keeps the picture coming and acked (a controller's STOP_VIDEO or stopped acks might stop or slow
 * the picture they share); a guest, or a host alone, stops its picture to save data.
 */
public final class AWaitingHostKeepsThePictureForOthers {

    public static void testAHostAloneStopsThePicture() {
        T.no(StreamPicture.keepWhileAway(false, false, false, false, false), "closed, no party, nobody in the room");
    }

    public static void testAHostOthersMayWatchKeepsIt() {
        T.yes(StreamPicture.keepWhileAway(false, true, false, false, false), "open to others: someone may join meanwhile");
        T.yes(StreamPicture.keepWhileAway(false, false, true, false, false), "a party game: the party watches it");
        T.yes(StreamPicture.keepWhileAway(false, false, false, true, false), "gone back into a game started elsewhere");
        T.yes(StreamPicture.keepWhileAway(false, false, false, false, true), "someone is in the room");
    }

    public static void testAGuestAlwaysStopsItsOwn() {
        T.no(StreamPicture.keepWhileAway(true, true, true, true, true), "a guest's socket isn't the shared picture's controller");
    }
}
