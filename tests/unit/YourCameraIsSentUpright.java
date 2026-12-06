package com.yosemite.arcade;

/**
 * CameraFrame: a phone's camera reaches friends the right way up however the phone is held, unmirrored, cut to the
 * middle 4:3 (a friend's tile is sideways 4:3). The transforms below are built the way Android's SurfaceTexture
 * builds them (GLConsumer: the buffer's flips and turn, then a flip of y); each check says where in the camera's
 * upright picture a corner of the sent picture comes from.
 */
public final class YourCameraIsSentUpright {

    // 4x4, column by column, as getTransformMatrix gives them
    private static final float[] FLIP_V = {1, 0, 0, 0, 0, -1, 0, 0, 0, 0, 1, 0, 0, 1, 0, 1};
    private static final float[] FLIP_H = {-1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1, 0, 1, 0, 0, 1};
    private static final float[] ROT_90 = {0, 1, 0, 0, -1, 0, 0, 0, 0, 0, 1, 0, 1, 0, 0, 1};

    private static float[] mul(float[] a, float[] b) {
        float[] r = new float[16];
        for (int c = 0; c < 4; c++) for (int row = 0; row < 4; row++) {
            float v = 0;
            for (int k = 0; k < 4; k++) v += a[k * 4 + row] * b[c * 4 + k];
            r[c * 4 + row] = v;
        }
        return r;
    }

    /** A back camera turned by Android (sensor at 90): the picture is upright for an upright phone. */
    private static final float[] BACK = mul(FLIP_V, ROT_90);
    /** A front camera (sensor at 270): turned and mirrored, as a preview. */
    private static final float[] FRONT = mul(FLIP_V, mul(FLIP_H, ROT_90));

    /** Where the point (s, t) of the upright picture (t up) lies in the texture. */
    private static float[] at(float[] m, float s, float t) { return new float[]{m[0] * s + m[4] * t + m[12], m[1] * s + m[5] * t + m[13]}; }

    /** The corners (bottom-left, bottom-right, top-left, top-right) come from these points of the upright picture. */
    private static void from(float[] got, float[] m, float[][] st, String why) {
        for (int i = 0; i < 4; i++) {
            float[] want = at(m, st[i][0], st[i][1]);
            if (Math.abs(want[0] - got[2 * i]) > 1e-4 || Math.abs(want[1] - got[2 * i + 1]) > 1e-4)
                throw new T.Failed(why + ": corner " + i + " expected (" + want[0] + ", " + want[1] + ") but was ("
                        + got[2 * i] + ", " + got[2 * i + 1] + ")");
        }
    }

    private static final float A = 4 / 3f;

    public static void testAnUprightPhoneSendsTheMiddleOfItsPicture() {
        // the upright picture is 480 x 640: its middle 480 x 360 fills the 4:3 tile
        float lo = .5f - 180 / 640f, hi = .5f + 180 / 640f;
        from(CameraFrame.corners(BACK, 640, 480, 90, false, 0, A, false), BACK,
                new float[][]{{0, lo}, {1, lo}, {0, hi}, {1, hi}}, "back camera, upright");
    }

    public static void testASidewaysPhoneSendsTheWholePictureTurned() {
        // turned left (display at 90): the phone's right side is up, its top is to the left
        from(CameraFrame.corners(BACK, 640, 480, 90, false, 90, A, false), BACK,
                new float[][]{{0, 1}, {0, 0}, {1, 1}, {1, 0}}, "back camera, turned left");
        // turned right (270): the phone's left side is up
        from(CameraFrame.corners(BACK, 640, 480, 90, false, 270, A, false), BACK,
                new float[][]{{1, 0}, {1, 1}, {0, 0}, {0, 1}}, "back camera, turned right");
        // upside down (180)
        float lo = .5f - 180 / 640f, hi = .5f + 180 / 640f;
        from(CameraFrame.corners(BACK, 640, 480, 90, false, 180, A, false), BACK,
                new float[][]{{1, hi}, {0, hi}, {1, lo}, {0, lo}}, "back camera, upside down");
    }

    public static void testTheFrontCameraIsSentUnmirrored() {
        // Android mirrors a front camera's picture (a preview): the sent one is as the camera sees, so x comes back
        float lo = .5f - 180 / 640f, hi = .5f + 180 / 640f;
        from(CameraFrame.corners(FRONT, 640, 480, 270, true, 0, A, false), FRONT,
                new float[][]{{1, lo}, {0, lo}, {1, hi}, {0, hi}}, "front camera, upright");
    }

    public static void testTheFrontCameraTurnsWithThePhone() {
        // turned left (90): from the camera's side, facing you, the phone turned the other way than for the back one
        from(CameraFrame.corners(FRONT, 640, 480, 270, true, 90, A, false), FRONT,
                new float[][]{{0, 0}, {0, 1}, {1, 0}, {1, 1}}, "front camera, turned left");
        from(CameraFrame.corners(FRONT, 640, 480, 270, true, 270, A, false), FRONT,
                new float[][]{{1, 1}, {1, 0}, {0, 1}, {0, 0}}, "front camera, turned right");
    }

    public static void testYourOwnPictureIsAMirrorOfWhatIsSent() {
        for (int d = 0; d < 360; d += 90) {
            float[] sent = CameraFrame.corners(FRONT, 640, 480, 270, true, d, A, false);
            float[] self = CameraFrame.corners(FRONT, 640, 480, 270, true, d, A, true);
            // left and right swap: bottom-left <-> bottom-right, top-left <-> top-right
            int[] swap = {1, 0, 3, 2};
            for (int i = 0; i < 4; i++) {
                T.yes(Math.abs(self[2 * i] - sent[2 * swap[i]]) < 1e-4 && Math.abs(self[2 * i + 1] - sent[2 * swap[i] + 1]) < 1e-4,
                        "display at " + d + ": corner " + i + " of your own picture is the mirror of the sent one");
            }
        }
    }

    public static void testACameraAndroidDidNotTurnIsTurnedBySensorAngle() {
        // sensor at 90, transform only flips y: the camera's own picture is sideways (its left edge is the top)
        float lo = .5f - 180 / 640f, hi = .5f + 180 / 640f;
        from(CameraFrame.corners(FLIP_V, 640, 480, 90, false, 0, A, false), FLIP_V,
                new float[][]{{hi, 0}, {hi, 1}, {lo, 0}, {lo, 1}}, "back camera Android didn't turn, upright");
        // held turned left, that sensor is the right way up already
        from(CameraFrame.corners(FLIP_V, 640, 480, 90, false, 90, A, false), FLIP_V,
                new float[][]{{0, 0}, {1, 0}, {0, 1}, {1, 1}}, "back camera Android didn't turn, turned left");
    }

    public static void testTheTurnForEveryHold() {
        int[] d = {0, 90, 180, 270};
        int[] back = {0, 90, 180, 270}, front = {0, 270, 180, 90};
        for (int i = 0; i < 4; i++) {
            T.eq(back[i], CameraFrame.turn(true, 90, false, d[i]), "back camera, display at " + d[i]);
            T.eq(front[i], CameraFrame.turn(true, 270, true, d[i]), "front camera, display at " + d[i]);
        }
        T.eq(270, CameraFrame.turn(false, 90, false, 0), "not turned by Android: the sensor's angle comes off");
        T.eq(0, CameraFrame.turn(false, 90, false, 90), "a 90 sensor held turned left is upright as it is");
    }

    public static void testANoTurnCameraSendsAsBefore() {
        // nothing turned, nothing mirrored, sideways picture at its own shape: the whole buffer, flipped in y only
        from(CameraFrame.corners(FLIP_V, 640, 480, 0, false, 0, A, false), FLIP_V,
                new float[][]{{0, 0}, {1, 0}, {0, 1}, {1, 1}}, "plain camera");
    }
}
