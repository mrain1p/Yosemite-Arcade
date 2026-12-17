package com.yosemite.arcade;

/** 0.27.74: in split screen the controller took the whole short window and the game's picture had no room. */
public final class SplitScreenKeepsAThirdForThePicture {
    public static void testAShortWindowLeavesAThird() {
        T.eq(600, StreamTouchPad.keepAThird(1100, 900, 0), "900 high: the face gets 600, the picture 300");
        T.eq(560, StreamTouchPad.keepAThird(1100, 900, 40), "less the bar at the top");
        T.eq(800, StreamTouchPad.keepAThird(800, 2400, 60), "a full phone screen: the face as it wants");
        T.eq(0, StreamTouchPad.keepAThird(800, 30, 60), "never below nothing");
    }
}
