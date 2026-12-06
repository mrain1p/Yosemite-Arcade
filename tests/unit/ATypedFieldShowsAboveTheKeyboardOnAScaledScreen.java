package com.yosemite.arcade;

/**
 * A phone screen built at one width and shown scaled at another (a Fold opened or closed) moves itself so the field
 * being typed in sits above the keyboard: Android's own pan works from the unscaled place and misses. Phone mode
 * review: after closing the Fold, the keyboard covered the foot of a field. Device.keyboardPan works out the move.
 * The window here: 1000 px tall, the keyboard from 600 down, an 8 px margin.
 */
public class ATypedFieldShowsAboveTheKeyboardOnAScaledScreen {
    private static int pan(float top, float height, float contentTop) {
        return Device.keyboardPan(top, height, contentTop, 0, 600, 8);
    }

    public static void testAFieldInSightIsLeftWhereItIs() {
        T.eq(0, pan(200, 60, 0), "well above the keyboard, nothing panned");
    }

    public static void testACoveredFootMovesUpJustAboveTheKeyboard() {
        // Android panned 300, which was short: the field's foot is at 620, under the keyboard
        T.eq(-28, pan(560, 60, -300), "foot to 592");
    }

    public static void testAFieldBelowTheKeyboardComesUp() {
        T.eq(-268, pan(800, 60, 0), "no pan by Android at all");
    }

    public static void testTooFarIsEasedBackButNeverPastTheTop() {
        // Android panned 400 and the field ended up at 300: back down, the foot to 592
        T.eq(232, pan(300, 60, -400), "foot just above the keyboard");
        // the same pan, the field at 50: its foot to 592 would leave a gap above the screen
        T.eq(400, pan(50, 60, -400), "down only as far as Android moved it up");
    }

    public static void testATallFieldKeepsItsTopInSight() {
        T.eq(-100, pan(100, 700, 0), "taller than the room: the top at the top");
    }

    public static void testNoPanWhenThereIsNoRoomToEaseBack() {
        T.eq(0, pan(100, 60, 0), "high field, Android did not move the screen: stays");
    }
}
