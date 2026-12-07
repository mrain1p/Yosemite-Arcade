package com.yosemite.arcade;

/**
 * Phone mode, held upright: the picture sits at the top and the game menu opens as a sheet in the controller's place
 * (StreamTouchPad.menuSheet). On a phone it is exactly as tall as the bar and the face, so opening or closing it never
 * moves or resizes the picture (StreamTouchPad.place); the owner saw the picture jump about 120 px when the menu was
 * taller than the controller. On a tablet the face stops growing while the screen doesn't, so its room alone would
 * leave a list of two rows: there the sheet takes up to half the screen, but only out of the empty room between the
 * picture and the controller, never over the picture.
 */
public class TheGameMenuLeavesThePictureWhereTheControllerHadIt {
    private static final float WIDE = 16 / 9f, SQUARE = 4 / 3f;

    private static void same(float[] a, float[] b, String why) {
        for (int i = 0; i < 4; i++) T.yes(Math.abs(a[i] - b[i]) < .01f, why + ": " + str(a) + " against " + str(b));
    }

    private static String str(float[] r) {
        return "{" + r[0] + ", " + r[1] + ", " + r[2] + ", " + r[3] + "}";
    }

    /** The picture's foot with the controller's room under it. */
    private static float foot(int w, int h, int top, int room, float shape) {
        float[] p = StreamTouchPad.place(w, h, top, room, shape);
        return p[1] + p[3];
    }

    public static void testOnAPhoneTheMenuIsAsTallAsTheController() {
        // phones (w, h, density) and faces (design px tall): a short one, the Switch's, the tallest
        int[][] phones = {{1080, 2400}, {1080, 2520}, {720, 1600}, {1440, 3120}};
        float[] dens = {2.625f, 2.8f, 2f, 3.5f};
        int[] faces = {262, 390, 460};
        for (int p = 0; p < phones.length; p++) for (int f : faces) for (float shape : new float[]{WIDE, SQUARE}) {
            int w = phones[p][0], h = phones[p][1];
            int room = TouchFace.stackedHeight(dens[p], w, h, 0, f, shape);
            T.eq(room, StreamTouchPad.menuSheet(room, h, foot(w, h, 0, room, shape), false), "a " + w + "x" + h + " phone, a face " + f + " tall");
        }
    }

    public static void testOpeningTheMenuMovesNothing() {
        int w = 1080, h = 2520;
        for (float shape : new float[]{WIDE, SQUARE, 10 / 9f, 256 / 192f}) {
            int room = TouchFace.stackedHeight(2.8f, w, h, 80, 390, shape);
            int menu = StreamTouchPad.menuSheet(room, h, foot(w, h, 80, room, shape), false);
            T.eq(room, menu, "shape " + shape + ": the menu is the controller's room");
            // placePicture keeps the controller's room under the picture while the menu is open
            T.yes(foot(w, h, 80, room, shape) <= h - menu + .01f, "shape " + shape + ": the menu stays under the picture");
        }
    }

    public static void testWithTheControllerHiddenTheMenuMovesNothingEither() {
        // the open Fold on its side with the NES face and a 4:3 game: the controller is at its minimum and the picture
        // narrowed for it (1709 px wide). Hidden, the picture is 2184 wide; opening the menu used to give it the
        // controller's room again (1709 wide, then 2184 when the menu closed)
        int w = 2184, h = 1968;
        float d = 2.625f;
        int room = TouchFace.stackedHeight(d, w, h, 0, 272, SQUARE);
        for (boolean shown : new boolean[]{true, false}) {
            int now = shown ? room : 0, open = StreamTouchPad.under(true, shown, room, now);
            T.eq(now, StreamTouchPad.under(false, shown, room, now), "closed: what the controller takes now");
            same(StreamTouchPad.place(w, h, 0, now, SQUARE), StreamTouchPad.place(w, h, 0, open, SQUARE),
                    "controller " + (shown ? "shown" : "hidden") + ": the picture where it was with the menu open");
        }
        T.yes(StreamTouchPad.place(w, h, 0, 0, SQUARE)[2] > StreamTouchPad.place(w, h, 0, room, SQUARE)[2] + 1,
                "(here hiding does make the picture larger: the controller was at its minimum)");
    }

    public static void testAPictureTooTallForItsRoomIsNarrowedAtTheTop() {
        float[] r = StreamTouchPad.place(1080, 1200, 0, 600, SQUARE);
        same(new float[]{(1080 - 600 * SQUARE) / 2, 0, 600 * SQUARE, 600}, r, "4:3 in 600 px of room: as tall as the room, centred across");
        float[] t = StreamTouchPad.place(1080, 2400, 100, 1000, WIDE);
        same(new float[]{0, 100, 1080, 1080 / WIDE}, t, "16:9 under plenty of room: full width, right below the cut-out");
    }

    public static void testBeforeThereIsAControllerTheMenuTakesABitOverHalf() {
        T.eq(Math.round(2400 * .55f), StreamTouchPad.menuSheet(0, 2400, 600, false), "no controller measured yet");
        T.eq(2400, StreamTouchPad.menuSheet(5000, 2400, 600, false), "never taller than the screen");
    }

    public static void testOnATabletTheMenuTakesHalfTheScreenFromTheEmptyRoom() {
        // a 10-11 inch tablet held upright (density 2), a short face (NES, 272 design px), a 4:3 game: the face's room
        // is about a quarter of the height, with empty room between the picture and the controller
        int w = 1600, h = 2560, room = TouchFace.stackedHeight(2f, w, h, 0, 272, SQUARE);
        T.yes(room < h * .3f, "the controller's room alone is under a third of the screen: " + room);
        float below = foot(w, h, 0, room, SQUARE);
        int menu = StreamTouchPad.menuSheet(room, h, below, true);
        T.eq(h / 2, menu, "the menu takes half the screen");
        T.yes(h - menu >= below, "and stays under the picture");
    }

    public static void testOnATabletTheMenuNeverCoversThePicture() {
        // the Fold upright, a 4:3 game: the full-width picture leaves exactly the controller's room, nothing more
        int w = 1968, h = 2184;
        for (int f : new int[]{272, 398, 460}) for (float shape : new float[]{WIDE, SQUARE, 10 / 9f}) for (int top : new int[]{0, 90}) {
            int room = TouchFace.stackedHeight(2.625f, w, h, top, f, shape);
            float below = foot(w, h, top, room, shape);
            int menu = StreamTouchPad.menuSheet(room, h, below, true);
            T.yes(menu >= room, "at least the controller's room");
            T.yes(h - menu >= below - .01f, "face " + f + ", shape " + shape + ", cut-out " + top + ": the menu's top " + (h - menu) + " is under the picture's foot " + below);
        }
        // a 1600 x 2560 tablet with every face
        for (int f : new int[]{240, 272, 326, 398, 460}) {
            int room = TouchFace.stackedHeight(2f, 1600, 2560, 0, f, WIDE);
            float below = foot(1600, 2560, 0, room, WIDE);
            T.yes(2560 - StreamTouchPad.menuSheet(room, 2560, below, true) >= below - .01f, "tablet, face " + f + ": never over the picture");
        }
    }

    public static void testHalfFoldedTheMenuIsTheHalfBelowTheFold() {
        // a Pixel Fold's inner screen upright, turned on its side and half folded: the controller has the half below
        int w = 1840, h = 2208, room = h - h / 2;
        float below = foot(w, h, 0, room, WIDE);
        T.yes(below <= h / 2f + .01f, "the picture is above the fold: " + below);
        T.eq(room, StreamTouchPad.menuSheet(room, h, below, true), "the menu is the half below the fold, never less");
        float[] sq = StreamTouchPad.place(w, h, 0, room, SQUARE);
        T.yes(Math.abs(sq[1]) < .01f && sq[1] + sq[3] <= h / 2f + .01f, "a 4:3 game: at the top of the upper half, above the fold");
    }
}
