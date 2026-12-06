package com.yosemite.arcade;

/**
 * PadSeat (this phone as a controller): a seat is given up, or the player told it is over, only on the stream
 * server's real refusal. No answer at all is no network, and the seat waits (up to two minutes) instead of ending.
 * Review of the controller-only plan (2026-12-06): an answer-or-null check would have ended the controller within
 * seconds of a Wi-Fi drop, saying the server couldn't be reached.
 */
public final class AControllerSeatIsGoneOnlyWhenTheServerSaysSo {

    private static StationApi.Seat seat(int code, String token, String permission) {
        return new StationApi.Seat(code, token, "pub1", "Super Mario Bros. 3", "michael", permission, "nes");
    }

    public static void testOnlyARealRefusalMeansTheSeatIsGone() {
        for (int c : new int[]{401, 403, 404, 409}) T.yes(PadSeat.gone(c), c + " is a refusal");
        T.no(PadSeat.gone(0), "no answer: no network, keep waiting");
        T.no(PadSeat.gone(200), "the seat is still there");
        T.no(PadSeat.gone(500), "the server is busy: keep waiting");
        T.no(PadSeat.gone(502), "a proxy in the way: keep waiting");
    }

    public static void testAGivenSeatIsNoRefusal() {
        T.eq(null, PadSeat.refusal(seat(200, "tok", "participant"), "TV"), "a player seat");
    }

    public static void testEachRefusalSaysWhatToDo() {
        T.yes(PadSeat.refusal(seat(409, "", ""), "TV").contains("has ended"), "409: the game is over");
        T.yes(PadSeat.refusal(seat(401, "", ""), "TV").contains("Scan the TV's code again"), "401: a new code");
        T.yes(PadSeat.refusal(seat(429, "", ""), "TV").contains("taken"), "429: full");
        T.yes(PadSeat.refusal(seat(0, "", ""), "TV").contains("internet"), "0: no network");
        T.yes(PadSeat.refusal(seat(200, "tok", "readonly"), "TV").contains("for watching"), "a viewer's code");
        T.yes(PadSeat.refusal(seat(200, "", "participant"), "TV") != null, "an answer without a token is no seat");
    }

    public static void testTheHostIsNamedByItsOwnDeviceWord() {
        T.yes(PadSeat.refusal(seat(409, "", ""), "phone").contains("on the phone has ended"), "a game hosted on a phone");
    }

    public static void testAPressForTheTvsMenuIsThePhonePagesFrame() {
        byte[] b = PadSeat.padBytes(0, 12, 1f);
        T.eq(12, b.length, "12 bytes");
        T.eq((byte) 0x51, b[8], "FRAME_PAD");
        T.eq((byte) 0, b[9], "a button");
        T.eq((byte) 12, b[10], "D-pad up");
        T.eq((byte) 1, b[11], "pressed");
        T.eq((byte) 0, PadSeat.padBytes(0, 12, 0f)[11], "let go");
        T.eq((byte) -50, PadSeat.padBytes(1, 0, -0.5f)[11], "a stick half left: hundredths, signed");
        T.eq((byte) 100, PadSeat.padBytes(1, 1, 1f)[11], "a stick all the way");
    }

    public static void testHomeCarriesTheTvsNumber() {
        byte[] b = PadSeat.homeBytes(12345);
        T.eq((byte) 0x52, b[8], "FRAME_HOME");
        T.eq(12345, ((b[10] & 0xFF) << 8) | (b[11] & 0xFF), "the number back, as StreamParty.roomHome reads it");
    }
}
