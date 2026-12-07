package com.yosemite.arcade;

import java.nio.charset.StandardCharsets;

/**
 * RoomLink.isMe / fromMe: a device never shows or plays itself as one of the others in a game's room. The host is
 * the room's controller line; a guest (a guest TV, a phone with the picture, a phone as a controller) knows its own
 * line by its seat's publicId; and a frame stamped with our own media id is never played (the room doesn't send it
 * back today, but a "You" tile already shows it, so it would show twice).
 */
public final class YouAreNeverAmongTheOthersInTheRoom {

    public static void testTheHostIsTheControllerLine() {
        T.yes(RoomLink.isMe(true, "", "controller", "c1"), "the host's own line is the controller");
        T.no(RoomLink.isMe(true, "", "participant", "p1"), "a guest is someone else to the host");
    }

    public static void testAGuestKnowsItsOwnLineByItsPublicId() {
        T.yes(RoomLink.isMe(false, "p1", "participant", "p1"), "its own seat's line");
        T.no(RoomLink.isMe(false, "p1", "participant", "p2"), "another guest");
        T.no(RoomLink.isMe(false, "p1", "controller", "c1"), "a guest sees and hears the host");
    }

    public static void testAGuestThatDoesntKnowItselfCountsEveryone() {
        T.no(RoomLink.isMe(false, "", "participant", "p1"), "no publicId known: nobody is taken for ourselves");
        T.no(RoomLink.isMe(false, null, "controller", "c1"), "nor the host");
    }

    private static byte[] frame(String id) {
        byte[] f = new byte[12];
        System.arraycopy(id.getBytes(StandardCharsets.US_ASCII), 0, f, 0, 8);
        f[8] = 1;
        return f;
    }

    public static void testOurOwnFramesAreNeverPlayed() {
        T.yes(RoomLink.fromMe(frame("abcd1234"), 12, "abcd1234"), "a frame with our own media id");
        T.no(RoomLink.fromMe(frame("zzzz9999"), 12, "abcd1234"), "someone else's frame");
        T.no(RoomLink.fromMe(frame("abcd1234"), 12, ""), "our media id not known yet: every frame plays");
        T.no(RoomLink.fromMe(frame("abcd1234"), 6, "abcd1234"), "a frame too short to carry an id");
    }
}
