package com.yosemite.arcade;

/**
 * Every TV in a game's room repeats "menu open" (0x50) with its own number while its menu is open. The controller
 * screen (PadSeat) heeds only the TV whose code it scanned, as the phone page does. Before 2026-12-06 another TV's
 * open menu sent every press of this controller to a menu that wasn't open, and the game got nothing.
 */
public class AControllerHeedsOnlyItsOwnTvsMenu {

    private static byte[] frame(boolean open, int tv) {
        byte[] f = new byte[13];
        f[8] = (byte) StreamParty.FRAME_MENU;
        f[10] = (byte) (open ? 1 : 0);
        f[11] = (byte) (tv >> 8);
        f[12] = (byte) tv;
        return f;
    }

    public static void testItsOwnTvsMenuCounts() {
        T.eq(1, PadSeat.menuWord(frame(true, 4321), 13, "4321"), "open");
        T.eq(0, PadSeat.menuWord(frame(false, 4321), 13, "4321"), "closed");
        T.eq(1, PadSeat.menuWord(frame(true, 16000), 13, "16000"), "a five-digit number");
    }

    public static void testAnotherTvsMenuIsIgnored() {
        T.eq(-1, PadSeat.menuWord(frame(true, 1234), 13, "4321"), "another TV's open menu");
        T.eq(-1, PadSeat.menuWord(frame(false, 1234), 13, "4321"), "nor its closing");
    }

    public static void testWhatCantSayWhoseIsIgnored() {
        T.eq(-1, PadSeat.menuWord(frame(true, 4321), 12, "4321"), "a frame without the TV's number");
        T.eq(-1, PadSeat.menuWord(frame(true, 4321), 13, null), "a code without a TV number");
    }
}
