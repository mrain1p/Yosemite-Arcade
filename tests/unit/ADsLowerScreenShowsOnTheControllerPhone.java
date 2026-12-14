package com.yosemite.arcade;

/**
 * A DS or 3DS's lower screen on a phone that is the controller of a game on a TV (PadScreen, the bar's Touch): which
 * consoles have it, what of the stream's picture it is, the words between the phone and its TV (PadSeat.screenBytes,
 * touchAtBytes; StreamParty reads them), where a finger on it lands on the seat, and the TV's upper screen alone
 * meanwhile (StreamActivity.tvSurface).
 */
public class ADsLowerScreenShowsOnTheControllerPhone {

    public static void testOnlyAConsoleWhoseTouchScreenIsAPartOfItsPicture() {
        for (String slug : new String[]{"nds", "nintendo-ds-lite", "nintendo-dsi", "nintendo-dsi-xl", "3ds", "new-nintendo-3ds"})
            T.yes(PadScreen.has(slug), slug + ": its lower screen");
        T.no(PadScreen.has("switch"), "the Switch's touch screen is its whole picture: nothing to show beside the TV");
        T.no(PadScreen.has("psvita"), "nor the Vita's");
        T.no(PadScreen.has("snes"), "no touch screen");
        T.no(PadScreen.has(null), "nothing known yet");
    }

    public static void testTheLowerScreenIsFourByThree() {
        near(4 / 3f, PadScreen.shape("nds"), 0.001f, "a DS: 256 x 192");
        near(4 / 3f, PadScreen.shape("3ds"), 0.001f, "a 3DS: 320 x 240");
    }

    public static void testWhatOfTheStreamsPictureItIs() {
        // a 1920 x 1080 stream: the DS's game is 720 wide in its middle, its lower screen the lower half
        float[] ds = PadScreen.part("nds", 16 / 9f);
        near(600 / 1920f, ds[0], 0.001f, "DS: from the game's left edge");
        near(0.5f, ds[1], 0.001f, "from the join of the two screens");
        near(1320 / 1920f, ds[2], 0.001f, "to the game's right edge");
        near(1f, ds[3], 0.001f, "to the bottom");
        // the 3DS's game is 900 wide, its lower screen the middle 720 of the lower half
        float[] n3 = PadScreen.part("3ds", 16 / 9f);
        near(600 / 1920f, n3[0], 0.001f, "3DS: the centred 320 of the 400");
        near(1320 / 1920f, n3[2], 0.001f, "to its right edge");
        near(0.5f, n3[1], 0.001f, "the lower half");
    }

    public static void testTheBoxCutsTheRestOff() {
        // a box 720 x 540 showing the DS's lower screen of a 16:9 stream: the whole picture is 1920 x 1080 behind it
        int[] c = PadScreen.cut(720, 540, PadScreen.part("nds", 16 / 9f));
        T.eq(1920, c[2], "the whole picture's width");
        T.eq(1080, c[3], "and height");
        T.eq(-600, c[0], "moved left so the lower screen starts at the box's edge");
        T.eq(-540, c[1], "and up by the upper screen");
    }

    public static void testThePhoneSaysItShowsItAndTheTvAnswers() {
        byte[] f = PadSeat.screenBytes(4321, 1);
        T.eq(12, f.length, "12 bytes");
        T.eq(StreamParty.FRAME_SCREEN, f[8] & 0xFF, "the screen frame");
        T.eq(1, PadSeat.screenWord(f, f.length, "4321"), "shows it, for the TV whose code it was");
        T.eq(-1, PadSeat.screenWord(f, f.length, "4322"), "another TV's is not ours");
        T.eq(-1, PadSeat.screenWord(f, f.length, null), "a code without a TV number hears none");
        T.eq(2, PadSeat.screenWord(PadSeat.screenBytes(4321, 2), 12, "4321"), "the TV's answer: it touches for this phone");
        T.eq(-1, PadSeat.screenWord(f, 11, "4321"), "a short frame");
    }

    public static void testAFingerLandsWhereItIsOnTheSeat() {
        int[] desk = {1920, 1080};
        float[] scr = StreamTouchPad.touchScreen("nds");
        byte[] mid = PadSeat.touchAtBytes(4321, 0.5f, 0.5f, true);
        T.eq(16, mid.length, "16 bytes");
        T.eq(StreamParty.FRAME_TOUCH_AT, mid[8] & 0xFF, "the touch-at frame");
        T.eq(1, (int) mid[9], "held");
        T.eq(4321, ((mid[10] & 0xFF) << 8) | (mid[11] & 0xFF), "for the TV whose code it was");
        int[] p = StreamParty.touchAt(mid, "nds", scr, desk);
        near(960, p[0], 1, "the lower screen's middle across");
        near(810, p[1], 1, "and down: the middle of the lower half");
        int[] corner = StreamParty.touchAt(PadSeat.touchAtBytes(4321, 0f, 0f, false), "nds", scr, desk);
        near(600, corner[0], 1, "its top left corner");
        near(540, corner[1], 1, "at the join");
        int[] out = StreamParty.touchAt(PadSeat.touchAtBytes(4321, 7f, -3f, true), "nds", scr, desk);
        near(1320, out[0], 1, "a finger outside is kept inside");
        near(540, out[1], 1, "the touch screen");
        // the 3DS: the centred 320 of the 400 wide lower half of a 900 wide game
        int[] n3 = StreamParty.touchAt(PadSeat.touchAtBytes(4321, 0f, 1f, true), "3ds", StreamTouchPad.touchScreen("3ds"), desk);
        near(600, n3[0], 1, "3DS: the lower screen's left edge");
        near(1079, n3[1], 1, "the bottom");
    }

    public static void testTheTvShowsTheUpperScreenAloneAsLargeAsItFits() {
        // a 1920 x 1080 TV, a DS: the upper screen (720 x 540 of the stream) fills the height, 1440 wide in the middle
        float[] part = {600 / 1920f, 0f, 1320 / 1920f, 0.5f};
        float[] game = GameLayout.middle(1920, 1080, 4 / 3f);
        int[] at = StreamActivity.tvSurface(part, game, game);
        T.eq(3840, at[2], "the stream's whole picture twice as wide as the screen");
        T.eq(2160, at[3], "and twice as tall: the lower screen is off the bottom");
        T.eq(-960, at[0], "the upper screen in the middle across");
        T.eq(0, at[1], "from the top");
    }

    public static void testTheTvsPictureIsAsBeforeWithBothScreens() {
        // both screens: the game where it always was, the stream's picture the whole screen
        float[] g = GameLayout.gameIn(256 / 384f, 16 / 9f);
        float[] game = {g[0] * 1920, g[1] * 1080, (g[2] - g[0]) * 1920, (g[3] - g[1]) * 1080};
        int[] at = StreamActivity.tvSurface(g, game, game);
        T.eq(0, at[0], "left");
        T.eq(0, at[1], "top");
        T.eq(1920, at[2], "the screen's width");
        T.eq(1080, at[3], "and height");
        // a strip of cameras shrinks it: scaled with the plan, the game's offset kept (as placeTv always did)
        float[] to = {100, 135, game[2] * 0.75f, game[3] * 0.75f};
        int[] strip = StreamActivity.tvSurface(g, game, to);
        T.eq(1440, strip[2], "three quarters as wide");
        T.eq(810, strip[3], "and as tall");
        T.eq(Math.round(100 - game[0] * 0.75f), strip[0], "the game at the plan's left");
        T.eq(135, strip[1], "and top");
    }

    public static void testSidewaysTheScreenIsInTheMiddleAsLargeAsTheHandsLetIt() {
        // a 2400 x 1080 phone held sideways: a 4:3 screen fills the height, 1440 wide in the middle
        float[] free = PadScreen.between(2400, 1080, 0, 4 / 3f, new float[0][], 130, 0, 0);
        near(480, free[0], 0.5f, "nothing drawn on it: as large as it fits");
        near(1440, free[2], 0.5f, "its full width");
        // a little of the console's body stays above and below it
        float[] edged = PadScreen.between(2400, 1080, 0, 4 / 3f, new float[0][], 130, 40, 0);
        near(1000, edged[3], 0.5f, "40 px above and below");
        near(40, edged[1], 0.5f, "from 40 px down");
        near(1200, edged[0] + edged[2] / 2, 0.5f, "in the middle across");
        // a D-pad drawn to 560 px and buttons from 1700: the buttons are the nearer; the screen stays in the middle
        float[][] hands = {{140, 500, 560, 900}, {1700, 440, 2150, 930}, {20, 15, 450, 110}, {1150, 0, 1250, 80}};
        float[] at = PadScreen.between(2400, 1080, 0, 4 / 3f, hands, 130, 0, 0);
        near(700, at[0], 0.5f, "as far from the middle on the left");
        near(1000, at[2], 0.5f, "as the buttons are on the right");
        near(750, at[3], 0.5f, "its shape kept");
        near((1080 - 750) / 2f, at[1], 0.5f, "in the middle of the height");
        // hands pushed further apart (the controller's Spread) leave a larger screen
        float[][] wide = {{40, 500, 460, 900}, {1850, 440, 2300, 930}};
        float[] larger = PadScreen.between(2400, 1080, 0, 4 / 3f, wide, 130, 0, 0);
        near(550, larger[0], 0.5f, "still in the middle");
        near(1300, larger[2], 0.5f, "and larger than before");
        // and it keeps a little off the nearer hand
        float[] off = PadScreen.between(2400, 1080, 0, 4 / 3f, hands, 130, 0, 30);
        near(940, off[2], 0.5f, "30 px off the buttons, both sides alike");
        near(1200, off[0] + off[2] / 2, 0.5f, "in the middle all the same");
        // the shoulder buttons at the top, and what lies across the middle, are passed over
        float[] top = PadScreen.between(2400, 1080, 0, 4 / 3f, new float[][]{{20, 15, 700, 110}, {1100, 400, 1300, 500}}, 130, 0, 0);
        near(1440, top[2], 0.5f, "a shoulder button over its corner does not make it smaller");
        // the body's hinge strip along the top: the screen lies under it, in the middle of what is left
        float[] hinged = PadScreen.between(2400, 1080, 130, 4 / 3f, new float[0][], 130, 40, 0);
        near(870, hinged[3], 0.5f, "the height left under the strip, 40 px above and below");
        near(170, hinged[1], 0.5f, "from 40 px under the strip");
        float[] hingedHands = PadScreen.between(2400, 1080, 130, 4 / 3f, hands, 130, 0, 0);
        near(130 + (1080 - 130 - hingedHands[3]) / 2f, hingedHands[1], 0.5f, "narrowed by the hands: in the middle of what is under the strip");
        // a face too wide for the screen: never under SIDE_LEAST of the full size
        float[] least = PadScreen.between(2400, 1080, 0, 4 / 3f, new float[][]{{0, 300, 1100, 900}, {1300, 300, 2400, 900}}, 130, 0, 0);
        near(1440 * PadScreen.SIDE_LEAST, least[2], 0.5f, "no smaller than that");
        near(1200, least[0] + least[2] / 2, 0.5f, "and still in the middle");
    }

    private static void near(float want, float got, float by, String why) {
        T.yes(Math.abs(want - got) <= by, why + " (wanted " + want + ", got " + got + ")");
    }
}
