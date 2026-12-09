package com.yosemite.arcade;

/**
 * Sideways on a phone the game's picture is drawn as large as it fits, in the middle (StreamTouchPad.middle), and the
 * face lies over the whole screen. The page hears the picture's shape (its "pic" option) so each hand keeps to the
 * black bar beside it (pad_touch.js offPicture; measured for every face by tests/pads/reach.mjs). The shape it hears is
 * the one middle() is given sideways: a DS shows both screens, so its picture is taller than wide; the shape is rounded
 * so a picture that is the same never loads the face again; an unknown one is 0 (the hands then stay as Spread says).
 */
public class TheSidewaysControllerKnowsThePicturesShape {
    public static void testEachConsoleGivesThePictureItIsDrawnAt() {
        T.yes(Math.abs(StreamTouchPad.sideways("snes") - 4 / 3f) < 1e-4, "a console not listed is 4:3");
        T.yes(Math.abs(StreamTouchPad.sideways("psp") - 16 / 9f) < 1e-4, "a wide one 16:9");
        T.yes(Math.abs(StreamTouchPad.sideways("nds") - 256 / 384f) < 1e-4, "a DS sideways: both screens, one above the other");
        T.yes(Math.abs(StreamTouchPad.sideways(null) - 16 / 9f) < 1e-4, "no console known: the whole 16:9 stream");
    }

    public static void testThePageHearsItRoundedAndNothingForNoShape() {
        T.yes(StreamTouchPad.picShape(4 / 3f) == 1.333, "to three places: " + StreamTouchPad.picShape(4 / 3f));
        T.yes(StreamTouchPad.picShape(4 / 3f + 1e-6f) == StreamTouchPad.picShape(4 / 3f), "a hair's difference is the same shape");
        T.yes(StreamTouchPad.picShape(0f) == 0 && StreamTouchPad.picShape(Float.NaN) == 0, "no shape: nothing to keep off");
    }
}
