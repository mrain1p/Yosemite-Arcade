package com.yosemite.arcade;

/**
 * LanWords: the words on the TV's phone page socket, one table for both Java sides. What PadLan (the app as a phone)
 * writes, PhoneHub (the TV) reads back the same, and the other way. Before (review 2026-12-08, PP-C1) each side wrote
 * every word as its own string literal, and the hub learned "ask for your seat back" while only one path used it.
 */
public final class ThePhoneAndTheTvSpeakOneTable {

    public static void testAPressGoesThereAndBack() {
        LanWords.Said s = LanWords.Said.read(LanWords.press(true, 0, 1f));
        T.eq(LanWords.Said.PRESS, s.kind, "a press");
        T.yes(s.button, "a button");
        T.eq(0, s.i, "A");
        T.eq(1f, s.v, "down");
        s = LanWords.Said.read(LanWords.press(false, 1, -0.5f));
        T.no(s.button, "a stick axis");
        T.eq(1, s.i, "the left stick's up-down");
        T.eq(-0.5f, s.v, "half up");
    }

    public static void testAHelloNamesItsSeat() {
        LanWords.Said s = LanWords.Said.read(LanWords.hello("Sam", 2));
        T.eq(LanWords.Said.HELLO, s.kind, "a hello");
        T.eq("Sam", s.text, "the name");
        T.eq(2, s.i, "the seat it held");
        T.eq(-1, LanWords.Said.read(LanWords.hello("Sam", -1)).i, "none yet");
    }

    public static void testKeysAndTheMouse() {
        LanWords.Said k = LanWords.Said.read(LanWords.key("f9", true));
        T.eq(LanWords.Said.KEY, k.kind, "a key");
        T.eq("f9", k.text, "which");
        T.yes(k.down, "down");
        T.no(LanWords.Said.read(LanWords.key("f9", false)).down, "up");
        T.eq(null, LanWords.key("a,b", true), "a name the line can't carry is not sent");
        LanWords.Said m = LanWords.Said.read(LanWords.mouse(500, -3));
        T.eq(LanWords.Said.MOUSE, m.kind, "the mouse");
        T.eq(200, m.i, "at most 200 a move");
        T.eq(-3, m.dy, "down-up");
        LanWords.Said b = LanWords.Said.read(LanWords.mouseButtons(0xFF));
        T.eq(LanWords.Said.MOUSE_BUTTONS, b.kind, "mouse buttons");
        T.eq(31, b.i, "left, middle, right and the wheel, as the phone page sends them");
    }

    public static void testAChatLineIsOneLineAndNotTooLong() {
        LanWords.Said c = LanWords.Said.read(LanWords.say("hi,\nthere"));
        T.eq(LanWords.Said.CHAT, c.kind, "a chat line");
        T.eq("hi, there", c.text, "one line, its commas kept");
        StringBuilder lng = new StringBuilder();
        for (int i = 0; i < 400; i++) lng.append('x');
        T.eq(LanWords.CHAT_MAX, LanWords.Said.read(LanWords.say(lng.toString())).text.length(), "cut");
        T.eq(LanWords.CHAT_MAX, LanWords.Said.read("chat," + lng).text.length(), "also when a page sends it long");
        T.eq(null, LanWords.say("  "), "nothing to say");
        T.eq(LanWords.Said.OTHER, LanWords.Said.read("chat,  ").kind, "an empty line is nothing");
    }

    public static void testWhatCantBeReadIsNothing() {
        T.eq(LanWords.Said.OTHER, LanWords.Said.read(LanWords.PING).kind, "ping keeps the line alive only");
        T.eq(LanWords.Said.OTHER, LanWords.Said.read("b,x,1").kind, "not a number");
        T.eq(LanWords.Said.OTHER, LanWords.Said.read("b,1").kind, "a field missing");
        T.eq(LanWords.Said.OTHER, LanWords.Said.read("m,1").kind, "a mouse move without its second half");
        T.eq(LanWords.Said.OTHER, LanWords.Said.read("k,,1").kind, "a key without a name");
        T.eq(LanWords.Said.OTHER, LanWords.Said.read(null).kind, "nothing");
    }

    public static void testTheTvsWordsComeBackTheSame() {
        LanWords.Heard s = LanWords.Heard.read(LanWords.slot(3, 1));
        T.eq(LanWords.Heard.SLOT, s.kind, "a seat");
        T.eq(3, s.n, "player 3 as the game shows it");
        T.eq(1, s.seat, "on the TV's seat 1");
        T.eq(0, LanWords.Heard.read(LanWords.slot(0, -1)).n, "no seat");
        LanWords.Heard c = LanWords.Heard.read(LanWords.chat("Sam, the host", "hi,\nall"));
        T.eq(LanWords.Heard.CHAT, c.kind, "a chat line");
        T.eq("Sam  the host", c.from, "no comma in a name");
        T.eq("hi, all", c.text, "the text on one line, its commas kept");
        T.eq(120, LanWords.Heard.read(LanWords.rumble(120)).n, "a buzz");
        T.eq(LanWords.Heard.WAIT, LanWords.Heard.read(LanWords.WAIT).kind, "between games");
        T.eq(LanWords.Heard.GAME, LanWords.Heard.read(LanWords.GAME).kind, "a game started");
        T.eq(LanWords.Heard.FULL, LanWords.Heard.read(LanWords.FULL).kind, "every seat taken");
        T.eq(LanWords.Heard.BYE, LanWords.Heard.read(LanWords.BYE).kind, "the TV let go");
    }
}
