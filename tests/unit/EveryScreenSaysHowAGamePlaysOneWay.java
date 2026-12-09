package com.yosemite.arcade;

/** How: one rule for how a game plays here, and its words by place (a cover, a console's tile, a strip, a button). */
public final class EveryScreenSaysHowAGamePlaysOneWay {

    public static void testStreamedComesFirst() {
        T.eq(How.STREAMED, How.of(true, true, true), "streamed beats this device's own player");
        T.eq(How.STREAMED, How.of(true, false, false), "streamed even before the stream list is read");
        T.eq(How.HERE, How.of(false, true, false), "this device's player");
        T.eq(How.NOWHERE, How.of(false, false, true), "neither, once the stream list is known");
        T.eq(How.UNKNOWN, How.of(false, false, false), "nothing is called unplayable before that");
        T.eq(true, How.STREAMED.plays() && How.HERE.plays(), "both play");
        T.eq(false, How.NOWHERE.plays() || How.UNKNOWN.plays(), "neither plays");
    }

    public static void testACoverLeavesCantToItsVeil() {
        T.eq("Streamed", How.STREAMED.cover("this phone"), "streamed");
        T.eq("On this phone", How.HERE.cover("this phone"), "here");
        T.eq("", How.NOWHERE.cover("this phone"), "the veil says it");
        T.eq("", How.UNKNOWN.cover("this phone"), "not known");
    }

    public static void testAConsolesTileSaysCant() {
        T.eq("Streamed", How.STREAMED.tag("this phone"), "streamed");
        T.eq("Can't play here yet", How.NOWHERE.tag("this phone"), "known can't");
        T.eq("", How.UNKNOWN.tag("this phone"), "not known");
    }

    public static void testAStripSaysWhereFrom() {
        T.eq("Streams from your server with Dolphin", How.STREAMED.line("this phone", "your server", "Dolphin"), "with its emulator");
        T.eq("Streams from Home", How.STREAMED.line("this phone", "Home", ""), "no emulator");
        T.eq("Plays on this phone", How.HERE.line("this phone", "your server", ""), "here");
        T.eq("Can't play here yet", How.NOWHERE.line("this phone", "your server", ""), "can't");
        T.eq(null, How.UNKNOWN.line("this phone", "your server", ""), "not known: nothing");
        String[] p = How.STREAMED.parts("this phone", "your server", null);
        T.eq("Streams", p[0], "bold part");
        T.eq("from your server", p[1], "the rest");
    }

    public static void testTheMenusButton() {
        T.eq("Play", How.STREAMED.action("this phone"), "streamed");
        T.eq("Play on this phone", How.HERE.action("this phone"), "here");
        T.eq(null, How.NOWHERE.action("this phone"), "no button");
    }
}
