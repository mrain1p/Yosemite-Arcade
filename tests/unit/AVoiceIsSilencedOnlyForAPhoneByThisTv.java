package com.yosemite.arcade;

/**
 * Whose voice a device plays in a game. Only a phone by this device's own TV is not played (its mic would send the
 * TV's sound back as an echo): one that sent back this TV's own number. 2026-12-07: a guest TV, and a phone in the game
 * as a guest, took any TV's number, so the voices of the host TV's phones were never heard there.
 */
public final class AVoiceIsSilencedOnlyForAPhoneByThisTv {
    private static final int MINE = 4321, HOSTS = 7777;
    private static final int BOTH = RoomMedia.VOICES | RoomMedia.CAMERAS;

    private static RoomMedia.Person phone(boolean host, int height) {
        return new RoomMedia.Person("Sam", RoomLink.scannedHere(host, height, MINE, 0));
    }

    public static void testAPlayerOnTheirOwnPhoneIsHeard() {
        // the app's own game screen sends no number: nothing marks it, as height 1 does
        T.yes(RoomMedia.heard(BOTH, phone(true, 1)), "by the host");
        T.yes(RoomMedia.heard(BOTH, phone(false, 1)), "by a guest");
        T.yes(RoomMedia.heard(BOTH, new RoomMedia.Person("Sam", false)), "someone who said nothing at all");
    }

    public static void testAPhoneByThisTvIsNotHeard() {
        T.no(RoomMedia.heard(BOTH, phone(true, MINE)), "the host's own phone, on the host");
        T.no(RoomMedia.heard(BOTH, phone(false, MINE)), "a guest TV's own phone, on that guest TV");
    }

    public static void testAPhoneByAnotherTvIsHeard() {
        T.yes(RoomMedia.heard(BOTH, phone(false, HOSTS)), "a guest hears the phones by the host's TV");
        T.yes(RoomMedia.heard(BOTH, phone(true, HOSTS)), "the host hears the phones by a guest TV");
    }

    public static void testThePeopleSettingStillDecides() {
        RoomMedia.Person far = phone(true, 1);
        T.no(RoomMedia.heard(RoomMedia.CAMERAS, far), "People: Cameras only");
        T.no(RoomMedia.heard(0, far), "People: Off");
        T.yes(RoomMedia.heard(RoomMedia.VOICES, far), "People: Voices");
        T.no(RoomMedia.heard(BOTH, null), "someone not in the room list");
    }

    /** A phone that is only a controller sits by the TV whose code it scanned, and no other. */
    public static void testAControllerPhoneSitsByTheTvItScanned() {
        PadLink byTv = PadLink.parse("https://romm.example.com/arcade-tv/phone.html#i=abc&tv=" + HOSTS);
        T.yes(PadSeat.besideTv(byTv, HOSTS), "the TV whose code it scanned");
        T.no(PadSeat.besideTv(byTv, MINE), "not another TV in the game");
        PadLink far = PadLink.parse("https://romm.example.com/arcade-tv/phone.html#i=abc");
        T.no(PadSeat.besideTv(far, HOSTS), "a player link from far away: by no TV, everyone is heard");
    }
}
