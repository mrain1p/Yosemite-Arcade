package com.yosemite.arcade;

/**
 * StreamOutage: one "connection lost" line per outage, and an outage ends only when frames that arrived after the
 * drop are shown. Seen 2026-12-12 through the fault proxy (cut, then refused): the second the connection dropped still
 * showed frames from before it, which ended the outage at once; the log had two "connection lost" lines and the app
 * tried four times instead of three.
 */
public final class OneOutageIsOneConnectionLostLine {
    private static final long S = 1_000_000_000L;

    public static void testTheSecondOfTheDropDoesNotEndTheOutage() {
        StreamOutage o = new StreamOutage();
        T.yes(o.playsAgain(30, 9 * S), "playing before any drop");
        T.yes(o.dropped(10 * S), "the drop: its line is written");
        T.no(o.playsAgain(30, 9 * S + S / 2), "that second's frames came before the drop");
        T.no(o.dropped(12 * S), "the first try fails: no second line");
        T.no(o.dropped(14 * S), "nor for the next");
    }

    public static void testFramesAfterTheDropEndIt() {
        StreamOutage o = new StreamOutage();
        o.dropped(10 * S);
        T.yes(o.playsAgain(30, 11 * S), "a frame that arrived after the drop");
        o.fresh(); // (the screen ends the outage for a running game that plays again)
        T.yes(o.dropped(20 * S), "the next drop is a new outage, logged");
    }

    public static void testAReconnectPickedByThePlayerIsLoggedAgain() {
        StreamOutage o = new StreamOutage();
        o.dropped(10 * S);
        o.mark(30 * S);
        o.fresh();
        T.no(o.playsAgain(30, 29 * S), "frames from before the reconnect are old");
        T.yes(o.dropped(31 * S), "the reconnect fails: logged");
    }

    public static void testADialogMarkKeepsTheOutage() {
        StreamOutage o = new StreamOutage();
        o.dropped(10 * S);
        o.mark(12 * S);
        T.no(o.dropped(13 * S), "the dialog came up: still the same outage");
    }
}
