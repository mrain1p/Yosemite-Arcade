package com.yosemite.arcade;

/**
 * Phone mode, stacked (upright, or an open Fold either way up): the game's picture sits at the top, below the camera
 * cut-out (StreamTouchPad.place), as wide as the screen; the controller sits at the bottom and is sized for the room a
 * full-width picture leaves (TouchFace.stackedScale): as on a phone of that width at most, smaller on an open Fold or
 * a tablet (TouchFace.PHONE_DP wide or more) so the picture keeps the full width, never below TouchFace.MIN (then the
 * picture gives way, narrower); a phone keeps its size and the picture gives way on a short one. The
 * room between is the cameras'. Only the window counts: the owner saw one Fold give two controller sizes, one of them
 * leaving the picture narrower than the screen, and preferred the smaller one with the full-width picture.
 * Density 2.625 for the phone and the Fold (as on the emulator and a Galaxy Fold), 2 for a 10-11 inch tablet.
 */
public class ThePictureSitsAtTheTopFullWidthAndTheControllerFitsUnderIt {
    private static final float WIDE = 16 / 9f, SQUARE = 4 / 3f, D = 2.625f;
    private static final int[] FACES = {240, 272, 314, 326, 386, 398, 420, 460};

    /** {picture left, top, width, height, controller's room, cameras' room} for a stacked screen, as placePicture lays it. */
    private static float[] lay(float d, int w, int h, int top, int face, float shape) {
        int pad = TouchFace.stackedHeight(d, w, h, top, face, shape);
        float[] p = StreamTouchPad.place(w, h, top, pad, shape);
        return new float[]{p[0], p[1], p[2], p[3], pad, h - pad - (p[1] + p[3])};
    }

    private static void sane(float[] r, int w, int h, int top, String what) {
        T.yes(Math.abs(r[1] - top) < .01f, what + ": the picture's top is right below the cut-out: " + r[1]);
        T.yes(r[0] >= -.01f && r[0] + r[2] <= w + .01f, what + ": the picture is on the screen across");
        T.yes(Math.abs(r[0] - (w - r[0] - r[2])) < .01f, what + ": and in the middle across");
        T.yes(r[5] >= -.01f, what + ": the picture never reaches into the controller: " + r[5]);
    }

    public static void testAPhoneKeepsItsControllerAndThePictureIsAtTheTopFullWidth() {
        // a 1080 x 2400 phone with a punch-hole camera (about 100 px deep), and one without
        float s = Math.min(1080 / D / 390f, TouchFace.MAX);
        // every face with 16:9 and 4:3 games, and the narrow pictures with their own faces: Vectrex 5:6 (240), Game Boy
        // 10:9 (272), Neo Geo Pocket 160:152 (272), the 3DS's top screen upright (420)
        java.util.List<float[]> pairs = new java.util.ArrayList<>(); // {face, shape}
        for (int f : FACES) { pairs.add(new float[]{f, WIDE}); pairs.add(new float[]{f, SQUARE}); }
        pairs.add(new float[]{240, 5 / 6f});
        pairs.add(new float[]{272, 10 / 9f});
        pairs.add(new float[]{272, 160 / 152f});
        pairs.add(new float[]{420, 400 / 240f});
        for (int top : new int[]{0, 100}) for (float[] p : pairs) {
            int f = (int) p[0];
            float shape = p[1];
            String what = "phone, face " + f + ", shape " + shape + ", cut-out " + top;
            T.eq(s, TouchFace.stackedScale(D, 1080, 2400, top, f, shape), what + ": the controller as drawn for its width, as before");
            float[] r = lay(D, 1080, 2400, top, f, shape);
            sane(r, 1080, 2400, top, what);
            T.yes(Math.abs(r[2] - 1080) < .01f, what + ": the picture takes the full width: " + r[2]);
            T.yes(r[5] > 0, what + ": room for cameras between it and the controller: " + r[5]);
        }
    }

    public static void testAShortPhoneShrinksItsControllerALittleBeforeThePictureGivesWay() {
        // 16:9 phones (the older Android 7 ones) and split screens: short for their width. The controller gives up to
        // TouchFace.PHONE_GIVE of its size so the picture keeps the full width (the owner, 2026-12-08: a picture
        // narrower than the screen is to be avoided); only past that does the picture narrow.
        int[][] wins = {{720, 1280}, {1080, 1920}, {1080, 1170}};
        float[] dens = {2f, 2.625f, 2.625f};
        for (int i = 0; i < wins.length; i++) for (int f : FACES) for (float shape : new float[]{WIDE, SQUARE}) {
            int w = wins[i][0], h = wins[i][1];
            float d = dens[i], hi = Math.min(w / d / 390f, TouchFace.MAX), s = TouchFace.stackedScale(d, w, h, 0, f, shape);
            String what = w + "x" + h + " at " + d + ", face " + f + ", shape " + shape;
            T.yes(s <= hi + 1e-4f && s >= hi * TouchFace.PHONE_GIVE - 1e-4f, what + ": between the drawn size and PHONE_GIVE of it: " + s);
            if (h < 1280) continue; // (a split screen's half is shorter than the tallest faces: nothing fits whole there)
            float[] r = lay(d, w, h, 0, f, shape);
            sane(r, w, h, 0, what);
            if (s > hi * TouchFace.PHONE_GIVE + 1e-3f) T.yes(Math.abs(r[2] - w) < .01f, what + ": the face gave way, so the picture is full width: " + r[2]);
        }
        // a 16:9 game on a 1080 x 1920 phone with a NES face: full width, the face as drawn
        float[] r = lay(2.625f, 1080, 1920, 0, 272, WIDE);
        T.yes(Math.abs(r[2] - 1080) < .01f, "a 16:9 game takes the full width: " + r[2]);
        // the 720 x 1280 phone, Amiga's face and a 4:3 game: even at PHONE_GIVE the picture is narrower, right on the controller
        r = lay(2f, 720, 1280, 0, 460, SQUARE);
        T.yes(r[2] < 720 && Math.abs(r[5]) < .01f, "the picture gives way last: " + r[2]);
    }

    public static void testAnOpenFoldUprightGivesThePictureTheFullWidth() {
        // a Galaxy Fold's inner screen upright (Fold 7 / 8: 1968 x 2184)
        int w = 1968, h = 2184;
        float[] wide = lay(D, w, h, 0, 272, WIDE);
        sane(wide, w, h, 0, "Fold, 16:9");
        T.yes(Math.abs(wide[2] - w) < .01f, "a 16:9 game takes the full width");
        T.eq(TouchFace.MAX, TouchFace.stackedScale(D, w, h, 0, 272, WIDE), "and the controller needs no shrinking (never larger than MAX)");
        T.yes(wide[5] > 0, "cameras between: " + wide[5]);
        // a 4:3 game: the controller gives way so the picture keeps the full width (it took 915 px and left the
        // picture 1692 px wide before)
        float s = TouchFace.stackedScale(D, w, h, 0, 272, SQUARE);
        T.yes(s < 1f && s >= TouchFace.MIN, "a 4:3 game: smaller than a phone's face, never below the minimum: " + s);
        float[] sq = lay(D, w, h, 0, 272, SQUARE);
        sane(sq, w, h, 0, "Fold, 4:3");
        T.yes(Math.abs(sq[2] - w) < .01f, "a 4:3 game takes the full width: " + sq[2]);
        T.yes(sq[4] < 915, "and the controller is smaller than it was: " + sq[4]);
    }

    public static void testAtTheMinimumThePictureGivesWayNotTheController() {
        // a tall face (Amiga, 460) and a 4:3 game on the Fold, with a cut-out: the controller stops at MIN
        int w = 1968, h = 2184, top = 90;
        T.eq(TouchFace.MIN, TouchFace.stackedScale(D, w, h, top, 460, SQUARE), "the controller at its minimum");
        T.eq((int) ((TouchFace.BAR_DP + 460 * TouchFace.MIN) * D), TouchFace.stackedHeight(D, w, h, top, 460, SQUARE), "its room");
        float[] r = lay(D, w, h, top, 460, SQUARE);
        sane(r, w, h, top, "Fold, Amiga");
        T.yes(r[2] < w && Math.abs(r[5]) < .01f, "the picture narrows to the room above the controller, right on it: " + r[2]);
        // the NES face with the same cut-out: just under full width
        float[] nes = lay(D, w, h, top, 272, SQUARE);
        // (94.6% with the 48 dp bar; 95.5% when the bar was 44)
        T.yes(nes[2] >= .94f * w, "a common face: at least 94% of the width: " + nes[2]);
    }

    public static void testAnOpenFoldSidewaysIsTheSameRule() {
        int w = 2184, h = 1968;
        float[] wide = lay(D, w, h, 0, 272, WIDE);
        sane(wide, w, h, 0, "Fold sideways, 16:9");
        T.yes(Math.abs(wide[2] - w) < .01f, "a 16:9 game sideways still takes the full width: " + wide[2]);
        float s = TouchFace.stackedScale(D, w, h, 0, 272, WIDE);
        T.yes(s >= TouchFace.MIN && s < 1f, "with a smaller controller: " + s);
        T.eq(TouchFace.MIN, TouchFace.stackedScale(D, w, h, 0, 272, SQUARE), "a 4:3 game: the controller at its minimum");
        float[] sq = lay(D, w, h, 0, 272, SQUARE);
        sane(sq, w, h, 0, "Fold sideways, 4:3");
    }

    public static void testATabletKeepsTheFullWidthAndRoomForCameras() {
        int w = 1600, h = 2560;
        for (int f : FACES) for (float shape : new float[]{WIDE, SQUARE}) {
            float[] r = lay(2f, w, h, 0, f, shape);
            sane(r, w, h, 0, "tablet, face " + f + ", shape " + shape);
            T.yes(Math.abs(r[2] - w) < .01f, "tablet: full width");
            T.yes(TouchFace.stackedScale(2f, w, h, 0, f, shape) <= TouchFace.MAX, "never larger than MAX");
        }
        T.yes(lay(2f, w, h, 0, 272, SQUARE)[5] > 600, "a 4:3 NES game: a good strip for cameras under the picture");
    }

    public static void testTheSameWindowAlwaysGivesTheSameController() {
        // nothing but the window, the cut-out, the face and the game's shape: the numbers twice are the same
        T.eq(TouchFace.stackedHeight(D, 1968, 2184, 0, 314, SQUARE), TouchFace.stackedHeight(D, 1968, 2184, 0, 314, SQUARE), "same");
    }

    public static void testHiddenThePictureStaysAtTheTop() {
        // Hide controller: nothing under the picture, it stays where it was (it was full width already)
        float[] shown = lay(D, 1080, 2400, 100, 272, WIDE), hidden = StreamTouchPad.place(1080, 2400, 100, 0, WIDE);
        for (int i = 0; i < 4; i++) T.yes(Math.abs(shown[i] - hidden[i]) < .01f, "hidden: the picture doesn't move (" + i + ")");
    }

    public static void testSidewaysOnAPhoneThePictureStaysInTheMiddle() {
        float[] r = StreamTouchPad.middle(2400, 1080, SQUARE);
        T.yes(Math.abs(r[0] - (2400 - 1440) / 2f) < .01f && Math.abs(r[1]) < .01f && Math.abs(r[3] - 1080) < .01f, "4:3, as tall as the screen, in the middle");
        float[] t = StreamTouchPad.middle(2560, 1600, WIDE);
        T.yes(Math.abs(t[1] - (1600 - 1440) / 2f) < .01f, "a tablet sideways: 16:9 in the middle up and down");
    }

    public static void testOnlyUprightOrNearSquareWindowsStack() {
        T.yes(Device.nearSquare(2184, 1968), "an open Fold sideways stacks");
        T.no(Device.nearSquare(2400, 1080), "a phone sideways keeps the see-through face");
    }
}
