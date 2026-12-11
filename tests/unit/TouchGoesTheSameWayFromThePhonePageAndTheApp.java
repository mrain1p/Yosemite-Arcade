package com.yosemite.arcade;

/**
 * Touch (the bar's button, for a console with a touch screen): the app's controller screen and the phone page agree on
 * which consoles have it and how (TouchFace.touchKind, pad_touch.js PadTouch.touchKind), and the app's room frame is
 * the phone page's (PadSeat.touchBytes, phone.html touchToTv; StreamParty.roomTouch reads it).
 */
public class TouchGoesTheSameWayFromThePhonePageAndTheApp {
    public static void testWhichConsolesAreTouchedAndHow() {
        T.eq("stylus", TouchFace.touchKind("nds"), "the DS: its own pointer, by the right stick and R2");
        T.eq("stylus", TouchFace.touchKind("nintendo-dsi"), "and the DSi");
        T.eq("mouse", TouchFace.touchKind("3ds"), "the 3DS: the TV's mouse");
        T.eq("mouse", TouchFace.touchKind("switch"), "the Switch");
        T.eq("mouse", TouchFace.touchKind("psvita"), "the Vita");
        T.eq(null, TouchFace.touchKind("snes"), "no touch screen, no Touch");
        T.eq(null, TouchFace.touchKind(null), "nothing known yet");
    }

    public static void testThePageSaysTheSame() throws Exception {
        String js = new String(java.nio.file.Files.readAllBytes(java.nio.file.Paths.get("app/assets/pad_touch.js")), "UTF-8");
        T.yes(js.contains("(nds|nintendo-ds-lite|nintendo-dsi|nintendo-dsi-xl)") && js.contains("(3ds|new-nintendo-3ds|switch|psvita)"),
                "pad_touch.js names the same consoles");
    }

    public static void testTheFrameIsThePhonePagesFrame() {
        byte[] f = PadSeat.touchBytes(4321, -3, 250, 1);
        T.eq(16, f.length, "16 bytes");
        T.eq(StreamParty.FRAME_TOUCH, f[8] & 0xFF, "the touch frame");
        T.eq(1, (int) f[9], "held");
        T.eq(4321, ((f[10] & 0xFF) << 8) | (f[11] & 0xFF), "for the TV whose code it was");
        T.eq(-3, (int) (short) (((f[12] & 0xFF) << 8) | (f[13] & 0xFF)), "dx");
        T.eq(200, (int) (short) (((f[14] & 0xFF) << 8) | (f[15] & 0xFF)), "dy, kept to 200 as the TV keeps it");
    }
}
