package com.yosemite.arcade;

/**
 * Which part of the camera's picture goes into the 4:3 picture sent to friends, and which way up: plain Java, no
 * Android (CameraTurn draws it on the graphics chip).
 *
 * The camera's picture comes with Android's transform for it (SurfaceTexture.getTransformMatrix): for the camera2
 * API that already turns it upright for the phone held its natural way (upright), and mirrors a front camera, as a
 * preview should look. What is left: turn it for the way the phone is held now (the display's rotation), take the
 * mirror out (friends see you as a camera does), and cut the middle 4:3 from it, so upright your face fills a
 * friend's sideways tile. Your own picture of yourself ("You") is the same, mirrored, as a mirror is.
 *
 * Should a camera come without that turn (its sensor sideways but the transform not turning), the sensor's own
 * angle is added here instead.
 */
final class CameraFrame {
    private CameraFrame() { }

    /**
     * Texture coordinates for the four corners of the drawn picture: bottom-left, bottom-right, top-left, top-right,
     * x then y (8 numbers). m: the SurfaceTexture's transform (4x4, column by column). bw x bh: the camera's buffer
     * size. sensorDeg: the camera's SENSOR_ORIENTATION. displayDeg: the display's rotation (0, 90, 180, 270).
     * aspect: the drawn picture's width over its height. self: your own picture of yourself (a mirror).
     */
    static float[] corners(float[] m, int bw, int bh, int sensorDeg, boolean front, int displayDeg, float aspect, boolean self) {
        boolean swap = Math.abs(m[0]) + Math.abs(m[5]) < Math.abs(m[1]) + Math.abs(m[4]); // the transform turns by 90
        boolean mirrored = m[0] * m[5] - m[4] * m[1] > 0; // (an unmirrored transform flips y: GL's rows run upward)
        int turn = turn(swap || sensorDeg % 180 == 0, sensorDeg, front, displayDeg);
        float nw = swap ? bh : bw, nh = swap ? bw : bh;           // the picture as the transform gives it
        float tw = turn % 180 == 90 ? nh : nw, th = turn % 180 == 90 ? nw : nh; // and turned for the phone now
        float cw = Math.min(tw, th * aspect), ch = cw / aspect;  // the middle cut in the drawn shape
        double r = Math.toRadians(turn);
        float cos = (float) Math.round(Math.cos(r)), sin = (float) Math.round(Math.sin(r));
        float[] out = new float[8];
        float[][] at = {{-.5f, -.5f}, {.5f, -.5f}, {-.5f, .5f}, {.5f, .5f}};
        for (int i = 0; i < 4; i++) {
            float x = at[i][0] * cw, y = at[i][1] * ch;
            if (self && front) x = -x; // your own picture of a front camera is a mirror
            float rx = x * cos + y * sin, ry = -x * sin + y * cos;  // the turn, as a point is looked up
            float s = rx / nw + .5f, t = ry / nh + .5f;
            if (mirrored) s = 1 - s;                                 // the mirror taken out
            out[2 * i] = m[0] * s + m[4] * t + m[12];
            out[2 * i + 1] = m[1] * s + m[5] * t + m[13];
        }
        return out;
    }

    /**
     * How far the picture is turned as a point is looked up (clockwise, in degrees) from the picture drawn to the
     * camera's true (unmirrored) picture. A phone turned one way turns the back camera's view the other way; the
     * front camera faces you, so it turns with the phone. Without Android's own turn, the sensor's angle comes off.
     */
    static int turn(boolean androidTurned, int sensorDeg, boolean front, int displayDeg) {
        int t = front ? -displayDeg : displayDeg;
        if (!androidTurned) t -= sensorDeg;
        return ((t % 360) + 360) % 360;
    }

    /**
     * Your own picture of yourself straight from the camera (no turn: a TV's USB webcam; a phone's plain camera shows
     * none, as it sends you sideways, LocalMedia.canPreview),
     * as a TextureView shows it. The view draws the camera's picture as Android hands it over (turned upright for the
     * device held its natural way, a front camera already mirrored) stretched to the view's vw x vh. This undoes the
     * stretch, turns the picture for the way the device is held now (displayDeg: the display's rotation), cuts its
     * middle to the view's shape and mirrors a USB (external) camera, which Android doesn't, so you see yourself as
     * in a mirror. bw x bh: the camera's buffer; sensorDeg: its SENSOR_ORIENTATION.
     * Returns the 9 values of an android.graphics.Matrix (row by row) for TextureView.setTransform.
     */
    static float[] selfView(int vw, int vh, int bw, int bh, int sensorDeg, boolean external, int displayDeg) {
        boolean sideways = ((sensorDeg % 180) + 180) % 180 == 90;
        float cw = sideways ? bh : bw, ch = sideways ? bw : bh;     // the picture as Android turned it
        int rot = ((-displayDeg % 360) + 360) % 360;                 // clockwise on screen, to undo the display's turn
        float dw = rot % 180 == 0 ? cw : ch, dh = rot % 180 == 0 ? ch : cw;
        float s = Math.max(vw / dw, vh / dh);                        // covers the view: the middle is kept
        float cos = (float) Math.round(Math.cos(Math.toRadians(rot))), sin = (float) Math.round(Math.sin(Math.toRadians(rot)));
        float f = external ? -1 : 1;
        float sx = cw / vw, sy = ch / vh;                            // the stretch undone
        float a = f * s * cos * sx, b = -f * s * sin * sy, c = s * sin * sx, d = s * cos * sy;
        float cx = vw / 2f, cy = vh / 2f;
        return new float[]{a, b, cx - a * cx - b * cy, c, d, cy - c * cx - d * cy, 0, 0, 1};
    }
}
