package com.yosemite.arcade;

/**
 * CameraFrame.selfView: your own picture ("You") straight from the camera (a TV's USB webcam; the phone cases keep
 * the geometry right for any camera) fills its tile the right way up, uncut in one direction, its middle kept, mirrored as a mirror is. The view
 * draws Android's picture stretched to the tile; each check follows a point of that stretched picture to where the
 * transform puts it in the tile (x right, y down, as on screen).
 */
public final class YourOwnPictureIsAMirrorTheRightWayUp {

    private static final int VW = 256, VH = 192; // a camera tile

    private static float[] at(float[] m, float x, float y) {
        return new float[]{m[0] * x + m[1] * y + m[2], m[3] * x + m[4] * y + m[5]};
    }

    private static void lands(float[] m, float x, float y, float wantX, float wantY, String why) {
        float[] p = at(m, x, y);
        if (Math.abs(p[0] - wantX) > 0.01 || Math.abs(p[1] - wantY) > 0.01)
            throw new T.Failed(why + ": (" + x + ", " + y + ") expected at (" + wantX + ", " + wantY + ") but was at (" + p[0] + ", " + p[1] + ")");
    }

    public static void testATvsUsbWebcamIsMirrored() {
        // 4:3 into a 4:3 tile, nothing turned: only left and right swap
        float[] m = CameraFrame.selfView(VW, VH, 320, 240, 0, true, 0);
        lands(m, 0, 0, VW, 0, "the picture's top-left");
        lands(m, VW, VH, 0, VH, "the picture's bottom-right");
        lands(m, VW / 2f, VH / 2f, VW / 2f, VH / 2f, "the middle");
        T.eq(0f, m[6], "no perspective");
        T.eq(1f, m[8], "an affine matrix");
    }

    public static void testABuiltInFrontCameraIsLeftAsAndroidMirrorsIt() {
        // Android mirrors a front camera itself: mirrored again it would read as a camera, not a mirror
        float[] m = CameraFrame.selfView(VW, VH, 320, 240, 0, false, 0);
        lands(m, 0, 0, 0, 0, "the top-left");
        lands(m, VW, VH, VW, VH, "the bottom-right");
    }

    public static void testAWiderWebcamKeepsItsMiddle() {
        // 16:9 (320 x 180) into 4:3: full height, the sides cut, nothing squeezed
        float[] m = CameraFrame.selfView(VW, VH, 320, 180, 0, true, 0);
        float w = 320 * (VH / 180f); // its width at the tile's height
        lands(m, 0, 0, VW / 2f + w / 2, 0, "the top-left goes past the right edge (mirrored)");
        lands(m, VW, VH, VW / 2f - w / 2, VH, "the bottom-right past the left edge");
    }

    public static void testAnUprightPhoneShowsTheMiddleOfItsUprightPicture() {
        // a phone held its natural way: Android hands over an upright 480 x 640 picture (sensor at 270)
        float[] m = CameraFrame.selfView(VW, VH, 640, 480, 270, false, 0);
        float s = VW / 480f, h = 640 * s; // full width, taller than the tile
        lands(m, 0, VH / 2f, 0, VH / 2f, "its left edge on the tile's left edge");
        lands(m, VW, VH / 2f, VW, VH / 2f, "its right edge on the tile's right edge");
        lands(m, VW / 2f, 0, VW / 2f, VH / 2f - h / 2, "its top above the tile (the middle is kept)");
        lands(m, VW / 2f, VH, VW / 2f, VH / 2f + h / 2, "its bottom below the tile");
    }

    public static void testAPhoneHeldSidewaysShowsYouTheRightWayUp() {
        // turned left (display at 90): the top of the phone's own picture is now on your left
        float[] m = CameraFrame.selfView(VW, VH, 640, 480, 270, false, 90);
        lands(m, VW / 2f, 0, 0, VH / 2f, "turned left: the picture's top goes to the tile's left edge");
        lands(m, VW / 2f, VH, VW, VH / 2f, "and its bottom to the right edge");
        // turned right (270): the other way
        m = CameraFrame.selfView(VW, VH, 640, 480, 270, false, 270);
        lands(m, VW / 2f, 0, VW, VH / 2f, "turned right: the picture's top goes to the tile's right edge");
        // upside down (180): top to bottom
        m = CameraFrame.selfView(VW, VH, 640, 480, 270, false, 180);
        float h = 640 * (VW / 480f);
        lands(m, VW / 2f, 0, VW / 2f, VH / 2f + h / 2, "upside down: the picture's top goes below the tile");
    }

    public static void testSidewaysThePictureFillsTheTileExactly() {
        // 640 x 480 turned upright by Android, turned back sideways for the hold: 4:3 again, no cut
        float[] m = CameraFrame.selfView(VW, VH, 640, 480, 270, false, 90);
        float[][] corners = {{0, 0}, {VW, 0}, {0, VH}, {VW, VH}};
        for (float[] c : corners) {
            float[] p = at(m, c[0], c[1]);
            boolean onCorner = (Math.abs(p[0]) < .01 || Math.abs(p[0] - VW) < .01) && (Math.abs(p[1]) < .01 || Math.abs(p[1] - VH) < .01);
            T.yes(onCorner, "the corner (" + c[0] + ", " + c[1] + ") lands on a corner of the tile, not at (" + p[0] + ", " + p[1] + ")");
        }
    }
}
