package com.yosemite.arcade;

/**
 * StreamTouchPad.typingHeight: upright, typing in the controller's chat. The keyboard covers the controller and the
 * chat takes the room between the picture's foot and the keyboard's top, never more: the picture keeps its place and
 * size and is not covered. (It once kept at least 220 dp, so an 872 px keyboard lifted the chat over most of the
 * picture.) Only a screen too short for the bar and the field has it reach over the picture's foot.
 */
public final class TypingInTheChatNeverCoversThePicture {

    // a 1080 x 2400 phone: the picture's foot at 758, the controller's room 870 px, a keyboard 872 px tall
    static final int H = 2400, FOOT = 758, ROOM = 870, KEYS = 872, LEAST = 440; // least: 160 dp at 2.75 (the bar, one line said whole, the field)

    public static void testTheChatFillsTheRoomBetweenThePictureAndTheKeyboard() {
        int ph = StreamTouchPad.typingHeight(ROOM, KEYS, H, FOOT, LEAST);
        T.eq(H - KEYS - FOOT, ph, "from the picture's foot to the keyboard's top");
        T.yes(H - KEYS - ph >= FOOT, "its top is not above the picture's foot");
    }

    public static void testAShortKeyboardStillStopsAtThePicture() {
        int keys = 500;
        int ph = StreamTouchPad.typingHeight(ROOM, keys, H, FOOT, LEAST);
        T.eq(H - keys - FOOT, ph, "the whole room above a short keyboard, down from the picture");
    }

    public static void testAShortScreenGivesTheFieldItsRoomAndNoMore() {
        // a 16:9 phone: 1080 x 1920, the picture's foot at 810, a keyboard of 900
        int ph = StreamTouchPad.typingHeight(700, 900, 1920, 810, LEAST);
        T.eq(LEAST, ph, "the bar and the field, no more");
        T.yes(1920 - 900 - ph > 810 - LEAST, "over the picture's foot only as far as they need");
    }

    public static void testBeforeThePictureIsPlacedTheControllersPlace() {
        T.eq(ROOM - 300, StreamTouchPad.typingHeight(ROOM, 300, H, 0, 200), "what the keyboard leaves of the controller's place");
        T.eq(200, StreamTouchPad.typingHeight(ROOM, KEYS, H, 0, 200), "at least the bar and the field");
    }

    public static void testNeverTallerThanTheScreenAboveTheKeyboard() {
        T.eq(100, StreamTouchPad.typingHeight(ROOM, 300, 400, 0, 358), "a tiny window");
    }
}
