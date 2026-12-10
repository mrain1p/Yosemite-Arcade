package com.yosemite.arcade;

/**
 * The upright controller's settings Size and Height (the strip under its bar; TouchFace.SIZE, LIFT_DP) change what
 * the player sees on every screen, and the controller still reaches the screen's foot.
 *
 * The owner, 2026-12-10, on an open Fold (2256 x 2504) with a Switch game: Size Smaller, Normal and Bigger drew the
 * same buttons (the room under a full-width picture sized the face, and Size only raised a cap that room never
 * reached), and Height High left an empty black strip under the controller (the lift was left out of the face's
 * panel). Now Size multiplies the size the window gives (TouchFace.stackedScale), and the lift lies inside the
 * controller's room (TouchFace.stackedRoom), which the plan puts at the screen's foot; touchpad.html draws the face's
 * panel on down to the view's foot.
 */
public final class TheControllersSizeAndHeightShowOnEveryScreen {
    private static final float WIDE = 16 / 9f, SQUARE = 4 / 3f;
    private static final int[] FACES = {240, 272, 314, 398, 460};
    /** {w, h, density x 1000}: a phone, a 16:9 phone, a Galaxy Fold open, the owner's Fold open, a tablet. */
    private static final int[][] WINDOWS = {{1080, 2400, 2625}, {1080, 1920, 2625}, {1968, 2184, 2625}, {2256, 2504, 2750}, {1600, 2560, 2000}};

    private static GameLayout.In upright(int w, int h, float d, int room, float game) {
        GameLayout.In in = new GameLayout.In();
        in.w = w; in.h = h; in.d = d; in.k = Math.max(w, h) / 1920f;
        in.live = true; in.pad = true; in.shown = true;
        in.partUnder = new float[]{0, 0, 1, 1, game, game};
        in.partAlone = in.partUnder;
        in.room = room;
        return in;
    }

    public static void testBiggerIsBiggerAndSmallerSmallerOnEveryScreen() {
        for (int[] win : WINDOWS) for (int f : FACES) for (float shape : new float[]{WIDE, SQUARE}) {
            int w = win[0], h = win[1];
            float d = win[2] / 1000f;
            String what = w + "x" + h + ", face " + f + ", shape " + shape;
            float small = TouchFace.stackedScale(d, w, h, 0, f, shape, 0), normal = TouchFace.stackedScale(d, w, h, 0, f, shape, 1),
                    big = TouchFace.stackedScale(d, w, h, 0, f, shape, 2);
            T.eq(normal, TouchFace.stackedScale(d, w, h, 0, f, shape), what + ": Normal is the size the window gives, as before");
            T.yes(Math.abs(small - normal * TouchFace.SIZE[0]) < 1e-4f, what + ": Smaller is that times " + TouchFace.SIZE[0] + ": " + small + " / " + normal);
            T.yes(Math.abs(big - normal * TouchFace.SIZE[2]) < 1e-4f, what + ": Bigger is that times " + TouchFace.SIZE[2] + ": " + big + " / " + normal);
            int rs = TouchFace.stackedHeight(d, w, h, 0, f, shape, 0), rn = TouchFace.stackedHeight(d, w, h, 0, f, shape, 1),
                    rb = TouchFace.stackedHeight(d, w, h, 0, f, shape, 2);
            T.yes(rs < rn && rn < rb, what + ": and its room grows with it: " + rs + " < " + rn + " < " + rb);
        }
    }

    public static void testOnTheOwnersFoldTheThreeSizesDiffer() {
        // his report: Switch (398) and a 16:9 game, all three sizes the same buttons
        float d = 2.75f;
        float s0 = TouchFace.stackedScale(d, 2256, 2504, 0, 398, WIDE, 0), s1 = TouchFace.stackedScale(d, 2256, 2504, 0, 398, WIDE, 1),
                s2 = TouchFace.stackedScale(d, 2256, 2504, 0, 398, WIDE, 2);
        T.yes(s1 - s0 > .05f && s2 - s1 > .05f, "Smaller, Normal, Bigger: " + s0 + ", " + s1 + ", " + s2);
        // Normal still leaves the picture the full width (the owner's choice on a Fold, 2026-12-08)
        float[] pic = GameLayout.place(2256, 2504, 0, TouchFace.stackedHeight(d, 2256, 2504, 0, 398, WIDE, 1), WIDE);
        T.yes(Math.abs(pic[2] - 2256) < .01f, "Normal: the picture takes the full width: " + pic[2]);
    }

    public static void testEveryHeightReachesTheScreensFootWithTheControlsHigher() {
        for (int[] win : WINDOWS) for (int f : FACES) for (float shape : new float[]{WIDE, SQUARE}) for (int size = 0; size < 3; size++) {
            int w = win[0], h = win[1];
            float d = win[2] / 1000f;
            int lastFoot = Integer.MAX_VALUE;
            for (int dp : TouchFace.LIFT_DP) {
                int lift = Math.round(dp * d), room = TouchFace.stackedRoom(d, w, h, 0, f, shape, size, lift);
                String what = w + "x" + h + ", face " + f + ", shape " + shape + ", size " + size + ", lift " + dp + " dp";
                GameLayout.Plan p = GameLayout.plan(upright(w, h, d, room, shape));
                T.yes(p.face && p.tall, what + ": the upright face shows");
                T.eq(h, p.faceTop + p.faceHeight, what + ": the controller's view reaches the screen's foot");
                // the face (bar and buttons, as the page draws it) ends lift px above the foot: the lift is under it
                int face = TouchFace.stackedHeight(d, w, h - lift, 0, f, shape, size), foot = p.faceTop + face;
                T.eq(h - lift, foot, what + ": the face's foot is the lift above the screen's");
                T.yes(foot <= lastFoot, what + ": higher than with less lift: " + foot + " against " + lastFoot);
                lastFoot = foot;
                T.yes(p.picture[1] + p.picture[3] <= p.faceTop + .01f, what + ": the picture never reaches into the controller");
            }
        }
    }

    public static void testOnAPhoneHeightRaisesTheWholeControllerAndThePictureStays() {
        // a 1080 x 2400 phone: room enough, so the face keeps its size and its bar goes up by the lift
        float d = 2.625f;
        float[] low = null;
        int lowTop = 0;
        for (int i = 0; i < TouchFace.LIFT_DP.length; i++) {
            int lift = Math.round(TouchFace.LIFT_DP[i] * d), room = TouchFace.stackedRoom(d, 1080, 2400, 0, 272, SQUARE, 1, lift);
            GameLayout.Plan p = GameLayout.plan(upright(1080, 2400, d, room, SQUARE));
            T.eq(TouchFace.stackedScale(d, 1080, 2400, 0, 272, SQUARE, 1), TouchFace.stackedScale(d, 1080, 2400 - lift, 0, 272, SQUARE, 1), "the same face at every Height");
            if (low == null) { low = p.picture; lowTop = p.faceTop; continue; }
            for (int k = 0; k < 4; k++) T.yes(Math.abs(low[k] - p.picture[k]) < .01f, "the picture stays where it was (" + k + ")");
            T.eq(lowTop - lift, p.faceTop, "the bar goes up by the lift");
        }
    }
}
