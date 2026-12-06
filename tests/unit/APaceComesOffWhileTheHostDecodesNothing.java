package com.yosemite.arcade;

/**
 * DecodePace.rest: a host that stops decoding (stepped away, picture hidden, the game ending) takes its pace off, since
 * it caps the capture of everyone's picture, and keeps what it learnt. It says it again only once its decoder is back
 * and has been behind 3 seconds in a row; a new connection meanwhile says 0, never the old pace.
 */
public final class APaceComesOffWhileTheHostDecodesNothing {

    /** One second of the stream: 60 frames decided on with this backlog each, `decoded` turned out. */
    private static int second(DecodePace p, int backlog, int decoded) {
        for (int i = 0; i < 60; i++) p.decided(backlog, false);
        for (int i = 0; i < decoded; i++) p.decoded();
        return p.second();
    }

    private static int behind(DecodePace p, int decoded) { return second(p, 5, decoded); }

    private static int keepingUp(DecodePace p) { return second(p, 1, 60); }

    private static DecodePace pacedAt37() {
        DecodePace p = new DecodePace(60);
        behind(p, 40);
        behind(p, 40);
        T.eq(37, behind(p, 40), "93% of 40");
        return p;
    }

    public static void testRestingTakesThePaceOffAndKeepsIt() {
        DecodePace p = pacedAt37();
        T.yes(p.rest(), "the server held 37: tell it 0");
        T.eq(0, p.stated(), "the server holds nothing now");
        T.eq(37, p.cap(), "what was learnt is kept");
        T.no(p.rest(), "a second rest has nothing to take off");
    }

    public static void testANewConnectionWhileRestingSaysNothingOld() {
        DecodePace p = pacedAt37();
        p.rest();
        T.eq(0, p.stated(), "a reconnect while away says 0, not 37");
        for (int i = 0; i < 5; i++) T.eq(DecodePace.UNCHANGED, p.second(), "away: no frames decided, nothing said");
    }

    public static void testBackAndBehindItSaysTheKeptPaceAfterThreeSeconds() {
        DecodePace p = pacedAt37();
        p.rest();
        T.eq(DecodePace.UNCHANGED, behind(p, 50), "back, one second behind");
        T.eq(DecodePace.UNCHANGED, behind(p, 50), "two");
        T.eq(37, behind(p, 50), "three: the kept 37 (lower than 93% of 50)");
        T.eq(37, p.stated(), "and the server holds it");
    }

    public static void testBackAndFurtherBehindItSaysTheLowerPace() {
        DecodePace p = pacedAt37();
        p.rest();
        behind(p, 20);
        behind(p, 20);
        T.eq(18, behind(p, 20), "93% of 20 is lower than the kept 37");
    }

    public static void testBackAndKeepingUpItSaysNothing() {
        DecodePace p = pacedAt37();
        p.rest();
        for (int i = 0; i < 60; i++) T.eq(DecodePace.UNCHANGED, keepingUp(p), (i + 1) + " s back and keeping up");
        T.eq(0, p.stated(), "the server still holds nothing");
    }

    public static void testARiseWhileRestingIsKeptNotSaid() {
        DecodePace p = pacedAt37();
        p.rest();
        for (int i = 0; i < 20; i++) T.eq(DecodePace.UNCHANGED, keepingUp(p), "keeping up, nothing said");
        T.eq(41, p.cap(), "the kept pace rose after 20 s keeping up");
        behind(p, 50);
        behind(p, 50);
        T.eq(37, behind(p, 50), "behind within 10 s of that rise: it is taken back, and said");
    }

    public static void testSecondsBeforeTheRestDontCountAfterIt() {
        DecodePace p = pacedAt37();
        behind(p, 30);
        behind(p, 30); // two seconds behind, then away
        p.rest();
        T.eq(DecodePace.UNCHANGED, behind(p, 30), "back: the first second behind, not the third");
    }

    public static void testAResetAfterARestForgetsThePace() {
        DecodePace p = pacedAt37();
        p.rest();
        T.no(p.reset(), "a new picture size: the server already holds nothing");
        T.eq(0, p.cap(), "and nothing is kept");
    }

    public static void testAResetWhilePacedSaysSo() {
        DecodePace p = pacedAt37();
        T.yes(p.reset(), "the server held 37: tell it 0");
    }
}
