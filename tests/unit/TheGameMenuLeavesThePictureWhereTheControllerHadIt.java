package com.yosemite.arcade;

/**
 * Phone mode, held upright: the game menu opens as a sheet in the controller's place, exactly as tall as the bar and
 * the face (StreamTouchPad.menuSheet), so opening or closing it never moves or resizes the picture above
 * (StreamTouchPad.place). The owner saw the picture jump about 120 px up when the menu was taller than the controller.
 */
public class TheGameMenuLeavesThePictureWhereTheControllerHadIt {
    private static final float WIDE = 16 / 9f, SQUARE = 4 / 3f;

    private static void same(float[] a, float[] b, String why) {
        for (int i = 0; i < 4; i++) T.yes(Math.abs(a[i] - b[i]) < .01f, why + ": " + str(a) + " against " + str(b));
    }

    private static String str(float[] r) {
        return "{" + r[0] + ", " + r[1] + ", " + r[2] + ", " + r[3] + "}";
    }

    public static void testTheMenuIsAsTallAsTheController() {
        // phones (w, h, density) and faces (design px tall): a short one, the Switch's, the tallest
        int[][] phones = {{1080, 2400}, {1080, 2520}, {720, 1600}, {1440, 3120}};
        float[] dens = {2.625f, 2.8f, 2f, 3.5f};
        int[] faces = {262, 390, 460};
        for (int p = 0; p < phones.length; p++) for (int f : faces) {
            int w = phones[p][0], h = phones[p][1];
            int room = TouchFace.stackedHeight(dens[p], w, h, f, false);
            T.eq(room, StreamTouchPad.menuSheet(room, h), "a " + w + "x" + h + " phone, a face " + f + " tall");
        }
    }

    public static void testOpeningTheMenuMovesNothing() {
        int w = 1080, h = 2520, room = TouchFace.stackedHeight(2.8f, w, h, 390, false);
        for (float shape : new float[]{WIDE, SQUARE, 10 / 9f, 256 / 192f}) {
            float[] pad = StreamTouchPad.place(w, h, room, shape), menu = StreamTouchPad.place(w, h, StreamTouchPad.menuSheet(room, h), shape);
            same(pad, menu, "shape " + shape + ": the picture with the menu open is where it was with the controller");
            T.yes(Math.abs(pad[1] + pad[3] - (h - room)) < .01f, "and it sits right on the bar");
        }
    }

    public static void testAWidePictureFillsTheWidth() {
        float[] r = StreamTouchPad.place(1080, 2400, 1000, WIDE);
        same(new float[]{0, 1400 - 1080 / WIDE, 1080, 1080 / WIDE}, r, "16:9 under plenty of room: full width, on the bar");
    }

    public static void testAPictureTooTallForItsRoomIsNarrowed() {
        float[] r = StreamTouchPad.place(1080, 1200, 600, SQUARE);
        same(new float[]{(1080 - 600 * SQUARE) / 2, 0, 600 * SQUARE, 600}, r, "4:3 in 600 px of room: as tall as the room, centred");
    }

    public static void testWithNothingUnderItThePictureIsInTheMiddle() {
        float[] r = StreamTouchPad.place(1080, 2400, 0, WIDE);
        same(new float[]{0, (2400 - 1080 / WIDE) / 2, 1080, 1080 / WIDE}, r, "controller hidden: the middle of the screen");
    }

    public static void testBeforeThereIsAControllerTheMenuTakesABitOverHalf() {
        T.eq(Math.round(2400 * .55f), StreamTouchPad.menuSheet(0, 2400), "no controller measured yet");
        T.eq(2400, StreamTouchPad.menuSheet(5000, 2400), "never taller than the screen");
    }
}
