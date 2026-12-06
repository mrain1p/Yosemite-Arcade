package com.yosemite.arcade;

import com.google.zxing.BarcodeFormat;
import com.google.zxing.EncodeHintType;
import com.google.zxing.common.BitMatrix;
import com.google.zxing.qrcode.QRCodeWriter;

import java.nio.ByteBuffer;
import java.util.EnumMap;
import java.util.Map;

/**
 * QrScanner: a camera frame (its brightness plane, with the camera's own row length) is read for the TV's code, the
 * code PadLink accepts comes out whole, a code turned or a code of another kind is still read (and PadLink turns the
 * wrong kind down), and the picture fills the screen without bars whichever way the phone is held.
 */
public final class TheScannerReadsATvsCodeOffACameraFrame {

    private static final String TV_CODE = "https://romm.example.com/arcade-tv/phone.html?v=0.27.0#i=Zm9v%2Bbar%3D&g=snes"
            + "&n=Super%20Mario%20World&c=Super%20Nintendo&s=%2Fstreaming2&d=TV&tv=12345";

    /** A camera-like frame: grey room, the code drawn at (x, y) with `cell` px per module, each row `stride` long. */
    private static byte[] frame(String text, int w, int h, int stride, int x, int y, int cell, boolean turn) throws Exception {
        Map<EncodeHintType, Object> hints = new EnumMap<>(EncodeHintType.class);
        hints.put(EncodeHintType.MARGIN, 2);
        BitMatrix m = new QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, 0, 0, hints);
        byte[] out = new byte[stride * h];
        java.util.Arrays.fill(out, (byte) 90);
        for (int r = 0; r < m.getHeight(); r++) {
            for (int c = 0; c < m.getWidth(); c++) {
                boolean dark = turn ? m.get(r, m.getWidth() - 1 - c) : m.get(c, r);
                for (int dy = 0; dy < cell; dy++) for (int dx = 0; dx < cell; dx++) {
                    out[(y + r * cell + dy) * stride + x + c * cell + dx] = (byte) (dark ? 20 : 235);
                }
            }
        }
        return out;
    }

    private static String scan(byte[] plane, int stride, int pixelStride, int w, int h) {
        byte[] luma = new byte[w * h];
        QrScanner.copyLuma(ByteBuffer.wrap(plane), stride, pixelStride, w, h, luma);
        return QrScanner.read(luma, w, h);
    }

    public static void testATvsCodeIsReadOffAFrameWithLongerRows() throws Exception {
        byte[] f = frame(TV_CODE, 640, 400, 704, 150, 40, 4, false);
        String text = scan(f, 704, 1, 640, 400);
        T.eq(TV_CODE, text, "the code comes out whole, the padding at each row's end left out");
        PadLink l = PadLink.parse(text);
        T.yes(l != null && l.kind == PadLink.DIRECT, "and it is a controller code");
        T.eq("12345", l.tv, "with the TV's number");
    }

    public static void testATightFrameIsReadToo() throws Exception {
        byte[] f = frame(TV_CODE, 640, 400, 640, 200, 60, 4, false);
        T.eq(TV_CODE, scan(f, 640, 1, 640, 400), "rows exactly the picture's width");
    }

    public static void testACodeHeldSidewaysIsRead() throws Exception {
        byte[] f = frame(TV_CODE, 640, 400, 640, 150, 40, 4, true);
        T.eq(TV_CODE, scan(f, 640, 1, 640, 400), "a phone held sideways to the TV still reads it");
    }

    public static void testAPixelOfTwoBytesIsCopiedRight() {
        // 3 x 2 picture, every pixel two bytes (the second is junk), rows 8 long
        byte[] plane = {1, 9, 2, 9, 3, 9, 0, 0, 4, 9, 5, 9, 6, 9, 0, 0};
        byte[] out = new byte[6];
        QrScanner.copyLuma(ByteBuffer.wrap(plane), 8, 2, 3, 2, out);
        T.eq("[1, 2, 3, 4, 5, 6]", java.util.Arrays.toString(out), "only the brightness bytes");
    }

    public static void testAFrameWithoutACodeReadsNothing() {
        byte[] grey = new byte[320 * 240];
        java.util.Arrays.fill(grey, (byte) 120);
        T.eq(null, QrScanner.read(grey, 320, 240), "an empty room");
    }

    public static void testASignInCodeIsReadButIsNoControllerCode() throws Exception {
        String signIn = "http://192.168.0.10:8123/0123456789abcdef0123456789abcdef/"; // the phone sign-in page: 32 hex
        byte[] f = frame(signIn, 640, 400, 640, 180, 60, 5, false);
        String text = scan(f, 640, 1, 640, 400);
        T.eq(signIn, text, "the camera reads it");
        T.eq(null, PadLink.parse(text), "but it is not a controller code: the scanner says so and goes on");
    }

    public static void testTheReadingSizeIsNearTwelveEightyWide() {
        int[] w = {4000, 1920, 1280, 960, 640, 320};
        int[] h = {3000, 1080, 720, 720, 480, 240};
        T.eq(2, QrScanner.pick(w, h), "1280 x 720 when there is one");
        T.eq(1, QrScanner.pick(new int[]{4000, 1920, 1440}, new int[]{3000, 1080, 1080}), "a wide one near it before a 4:3 one");
        T.eq(0, QrScanner.pick(new int[]{4000}, new int[]{3000}), "the only size, too big as it is");
    }

    public static void testAnUprightPhonesPictureIsTurned() {
        T.yes(QrScanner.turned(90, 0, false), "back camera, phone upright");
        T.no(QrScanner.turned(90, 90, false), "back camera, phone sideways");
        T.yes(QrScanner.turned(270, 0, true), "front camera, phone upright");
        T.no(QrScanner.turned(0, 0, false), "a tablet's camera that already lies like the screen");
    }

    public static void testThePictureFillsTheScreenWithoutBars() {
        int[] s = QrScanner.cover(720, 1280, 1080, 2400); // upright phone, picture turned
        T.yes(s[0] >= 1080 && s[1] >= 2400, "covers the whole screen");
        T.eq(1350, s[0], "kept in shape: 720 x 1280 at 2400 / 1280");
        int[] side = QrScanner.cover(1280, 720, 2400, 1080);
        T.yes(side[0] >= 2400 && side[1] >= 1080 && (side[0] == 2400 || side[1] == 1080), "sideways: one side exact");
    }
}
