package com.yosemite.arcade;

/**
 * StreamInput.keysym: the key names in the phone pads' touch maps (design/pads: "key:space", "key:f1", keypad
 * digits) become the X11 key numbers the stream server takes ("kd,<keysym>").
 */
public final class PhonePadKeysBecomeX11Keys {

    public static void testLettersAndDigitsAreTheirOwnCode() {
        for (char c = 'a'; c <= 'z'; c++) T.eq((int) c, StreamInput.keysym(String.valueOf(c)), "letter " + c);
        for (char c = '0'; c <= '9'; c++) T.eq((int) c, StreamInput.keysym(String.valueOf(c)), "digit " + c);
    }

    public static void testNamedKeys() {
        T.eq(0x20, StreamInput.keysym("space"), "space");
        T.eq(0xff0d, StreamInput.keysym("return"), "return");
        T.eq(0xff1b, StreamInput.keysym("esc"), "esc");
        T.eq(0xff08, StreamInput.keysym("backspace"), "backspace");
        T.eq(0xffbe, StreamInput.keysym("f1"), "f1");
        T.eq(0xffc2, StreamInput.keysym("f5"), "f5");
        T.eq(0xffc6, StreamInput.keysym("f9"), "f9 (Pause on the Super Cassette Vision)");
        T.eq(0xff51, StreamInput.keysym("left"), "left");
        T.eq(0xff52, StreamInput.keysym("up"), "up");
        T.eq(0xff53, StreamInput.keysym("right"), "right");
        T.eq(0xff54, StreamInput.keysym("down"), "down");
    }

    /** The Commodore's RUN/STOP is Esc in VICE; keypad stars and hashes are the plain characters. */
    public static void testConsoleSpecials() {
        T.eq(StreamInput.keysym("esc"), StreamInput.keysym("runstop"), "RUN/STOP");
        T.eq((int) '*', StreamInput.keysym("*"), "keypad *");
        T.eq((int) '#', StreamInput.keysym("#"), "keypad #");
    }

    /** A name the app doesn't know sends nothing (0), rather than some other key. */
    public static void testUnknownNamesAreNoKey() {
        for (String n : new String[]{"", "A", "f12", "ctrl", "é", "spacebar", "!!"}) T.eq(0, StreamInput.keysym(n), "\"" + n + "\"");
    }
}
