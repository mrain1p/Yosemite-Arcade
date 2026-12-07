package com.yosemite.arcade;

/**
 * KeyAsks and RoomLink.keyAsk / keyAskFor: a tile waiting for a friend's first full picture asks that camera for one
 * (FRAME_KEY over the room), never more than once a second per person, and only the camera asked answers.
 */
public final class AFriendsCameraIsAskedForItsFirstPictureOnceASecond {

    public static void testOnceASecondPerPerson() {
        KeyAsks k = new KeyAsks();
        T.yes(k.ask("aaaa1111", 10_000), "the first ask goes");
        T.no(k.ask("aaaa1111", 10_050), "a frame later: not again");
        T.no(k.ask("aaaa1111", 10_999), "still within the second");
        T.yes(k.ask("bbbb2222", 10_100), "someone else is asked on their own");
        T.yes(k.ask("aaaa1111", 11_000), "a second later it may go again");
    }

    public static void testManyPeopleComingAndGoingAreForgotten() {
        KeyAsks k = new KeyAsks();
        for (int i = 0; i < 100; i++) T.yes(k.ask(String.format("p%07d", i), i * 2_000L), "person " + i);
        T.no(k.ask("p0000099", 198_500), "the last one asked is still remembered");
    }

    public static void testOnlyTheCameraAskedAnswers() {
        byte[] f = RoomLink.keyAsk("abcd1234");
        T.eq(18, f.length, "id, type, flag, the camera's media id");
        T.eq(StreamParty.FRAME_KEY, f[8] & 0xFF, "the frame type");
        T.yes(RoomLink.keyAskFor(f, f.length, "abcd1234"), "the camera asked answers");
        T.no(RoomLink.keyAskFor(f, f.length, "wxyz9876"), "another camera doesn't");
        T.no(RoomLink.keyAskFor(f, f.length, ""), "a device that doesn't know its own id yet doesn't");
        T.no(RoomLink.keyAskFor(f, 12, "abcd1234"), "a cut-off frame is nobody's");
        byte[] video = new byte[18];
        video[8] = 1;
        T.no(RoomLink.keyAskFor(video, 18, "abcd1234"), "a camera frame is not an ask");
    }
}
