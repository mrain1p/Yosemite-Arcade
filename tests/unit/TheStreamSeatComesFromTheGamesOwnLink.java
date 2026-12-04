package com.yosemite.arcade;

/**
 * StreamSession.station / token: which stream seat a game runs on, and its room token, are read from the address
 * RomM gives for THAT game (status.host or an invite link), never assumed.
 * Incident (0.24.5, 2026-12-03): the server has two seats, /streaming and /streaming2. The app always used
 * /streaming, so a game RomM put on seat 2 got 401 and "Connection lost".
 * (station() reads the path with android.net.Uri: here the stand-in in tests/unit/fakes answers.)
 */
public final class TheStreamSeatComesFromTheGamesOwnLink {

    public static void testTheSeatIsTheLinksPath() {
        T.eq("/streaming", StreamSession.station("/streaming/?token=abc"), "seat 1, as RomM's status gives it");
        T.eq("/streaming2", StreamSession.station("/streaming2/?token=abc"), "seat 2");
        T.eq("/streaming2", StreamSession.station("/streaming2?token=abc"), "without the slash");
    }

    public static void testAnInviteLinkNamesItsSeatToo() {
        T.eq("/streaming2", StreamSession.station("https://romm.example.com/streaming2/?invite=Zm9v"), "a friend's link to seat 2");
        T.eq("/streaming", StreamSession.station("https://romm.example.com/streaming/?invite=Zm9v"), "and to seat 1");
    }

    public static void testWithNothingToReadItIsTheFirstSeat() {
        T.eq("/streaming", StreamSession.station(null), "no link");
        T.eq("/streaming", StreamSession.station(""), "an empty link");
        T.eq("/streaming", StreamSession.station("https://romm.example.com/"), "a link without a path");
    }

    public static void testTheRoomTokenIsReadFromTheLink() {
        T.eq("abc", StreamSession.token("/streaming/?token=abc"), "the only parameter");
        T.eq("abc", StreamSession.token("/streaming2/?token=abc&lang=en"), "followed by another");
        T.eq("abc", StreamSession.token("/streaming/?lang=en&token=abc"), "after another");
        T.eq(null, StreamSession.token("/streaming/"), "no token in it");
        T.eq(null, StreamSession.token(null), "no link");
    }
}
