package com.yosemite.arcade;

/**
 * Phone mode, held upright: the game menu opens as a sheet in the controller's place, exactly as tall as the bar and
 * the face (StreamTouchPad.menuSheet), so opening or closing it never moves or resizes the picture above
 * (StreamTouchPad.place). The owner saw the picture jump about 120 px up when the menu was taller than the controller.
 * On a tablet the face stops growing while the screen doesn't, so its room alone would leave a list of two rows: there
 * the sheet takes up to half the screen from the free room above the picture, which moves up but never shrinks.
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
            T.eq(room, StreamTouchPad.menuSheet(room, w, h, WIDE, false), "a " + w + "x" + h + " phone, a face " + f + " tall");
        }
    }

    public static void testOpeningTheMenuMovesNothing() {
        int w = 1080, h = 2520, room = TouchFace.stackedHeight(2.8f, w, h, 390, false);
        for (float shape : new float[]{WIDE, SQUARE, 10 / 9f, 256 / 192f}) {
            float[] pad = StreamTouchPad.place(w, h, room, shape), menu = StreamTouchPad.place(w, h, StreamTouchPad.menuSheet(room, w, h, shape, false), shape);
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
        T.eq(Math.round(2400 * .55f), StreamTouchPad.menuSheet(0, 1080, 2400, WIDE, false), "no controller measured yet");
        T.eq(2400, StreamTouchPad.menuSheet(5000, 1080, 2400, WIDE, false), "never taller than the screen");
    }

    public static void testOnATabletTheMenuTakesHalfTheScreenFromTheRoomAboveThePicture() {
        // a 10-11 inch tablet held upright (density 2), a short face (NES, 272 design px): the face's room is about a
        // quarter of the height, with a 4:3 picture and empty room above it
        int w = 1600, h = 2560, room = TouchFace.stackedHeight(2f, w, h, 272, true);
        T.yes(room < h * .3f, "the controller's room alone is under a third of the screen: " + room);
        int menu = StreamTouchPad.menuSheet(room, w, h, SQUARE, true);
        T.eq(h / 2, menu, "the menu takes half the screen");
        float[] pad = StreamTouchPad.place(w, h, room, SQUARE), open = StreamTouchPad.place(w, h, menu, SQUARE);
        T.yes(Math.abs(pad[2] - open[2]) < .01f && Math.abs(pad[3] - open[3]) < .01f, "the picture keeps its size: " + str(pad) + " against " + str(open));
        T.yes(Math.abs(open[1] + open[3] - (h - menu)) < .01f && open[1] >= 0, "and sits right on the menu, on screen");
    }

    public static void testOnATabletThePictureNeverShrinksForTheMenu() {
        // a picture that already fills the room above the controller: nothing free above it, the menu stays its height
        int w = 1600, h = 2560, room = TouchFace.stackedHeight(2f, w, h, 272, true);
        float tall = w / (float) (h - room - 10);
        int menu = StreamTouchPad.menuSheet(room, w, h, tall, true);
        T.yes(menu <= room + 10, "only the 10 px free above the picture are taken: " + menu + " against " + room);
        T.yes(Math.abs(StreamTouchPad.place(w, h, room, tall)[3] - StreamTouchPad.place(w, h, menu, tall)[3]) < .01f, "the picture keeps its height");
        // an open Fold held upright: the picture is as tall as its room already, so the menu is the controller's room
        int fw = 1840, fh = 2208, froom = TouchFace.stackedHeight(2.625f, fw, fh, 272, true);
        T.eq(froom, StreamTouchPad.menuSheet(froom, fw, fh, SQUARE, true), "an open Fold: exactly the controller's room");
    }

    public static void testATallControllerOnATabletIsNotCutToHalf() {
        // room over half the screen (a half-folded Fold's lower half, h - h/2): the menu is that room, never less
        T.eq(1104, StreamTouchPad.menuSheet(1104, 1840, 2208, WIDE, true), "the half below the fold");
    }
}
