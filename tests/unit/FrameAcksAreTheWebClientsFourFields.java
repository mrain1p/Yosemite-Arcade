package com.yosemite.arcade;

/**
 * FrameAck: the host's acks read "CLIENT_FRAME_ACK <id> <heldMs> <stamp ms, one decimal> <binary bytes in>", as the
 * seat's own web client sends them, and an id always goes with its own frame's arrival. The seat logged 42 acks "held
 * past the ms since its send: an earlier frame's, no round trip" (2026-12-06), from an id paired with the frame before.
 */
public final class FrameAcksAreTheWebClientsFourFields {

    private static final long MS = 1_000_000L;
    /** Made-up clock: epoch 1,700,000,000,000 ms at nanoTime 5 s. */
    private static FrameAck ack() { return new FrameAck(1_700_000_000_000L, 5_000 * MS); }

    public static void testNothingBeforeTheFirstFrame() {
        T.eq(null, ack().next(6_000 * MS, 0), "no frame yet");
    }

    public static void testTheFourFieldsInTheWebClientsOrder() {
        FrameAck a = ack();
        a.arrived(812, 6_000 * MS);
        T.eq("CLIENT_FRAME_ACK 812 12 1700000001012.0 345678", a.next(6_012 * MS, 345_678),
                "id, held 12 ms, the stamp 1012 ms after the origin's, the bytes");
    }

    public static void testTheStampKeepsOneDecimal() {
        FrameAck a = ack();
        a.arrived(1, 5_000 * MS);
        T.eq("CLIENT_FRAME_ACK 1 0 1700000000000.3 0", a.next(5_000 * MS + 260_000, 0), "0.26 ms rounds to .3");
        a.arrived(2, 5_001 * MS);
        T.eq("CLIENT_FRAME_ACK 2 1 1700000000001.9 10", a.next(5_001 * MS + 940_000, 10), "held 0.94 ms rounds to 1");
    }

    public static void testHeldIsFromItsOwnFramesArrival() {
        FrameAck a = ack();
        a.arrived(100, 6_000 * MS);
        a.arrived(101, 6_016 * MS);
        String s = a.next(6_020 * MS, 0);
        T.yes(s.startsWith("CLIENT_FRAME_ACK 101 4 "), "frame 101 waited 4 ms, not the 20 since frame 100: " + s);
    }

    public static void testANewIdIsAckedEveryTick() {
        FrameAck a = ack();
        a.arrived(1, 6_000 * MS);
        T.yes(a.next(6_010 * MS, 0) != null, "first ack");
        a.arrived(2, 6_050 * MS);
        T.yes(a.next(6_060 * MS, 0) != null, "a new frame");
    }

    public static void testTheSameFreshIdIsAckedAgain() {
        FrameAck a = ack();
        a.arrived(1, 6_000 * MS);
        a.next(6_010 * MS, 0);
        T.yes(a.next(6_060 * MS, 0) != null, "the same id, its frame 60 ms old: acked again (the web client's rule)");
    }

    public static void testAStillPictureIsAckedOnceASecond() {
        FrameAck a = ack();
        a.arrived(7, 6_000 * MS);
        a.next(7_100 * MS, 0); // the frame is 1.1 s old
        T.eq(null, a.next(7_150 * MS, 0), "the same id, old, acked 50 ms ago");
        T.eq(null, a.next(8_050 * MS, 0), "950 ms since the last ack");
        T.yes(a.next(8_100 * MS, 0) != null, "a second since the last ack");
    }

    public static void testANewConnectionAcksNothingOld() {
        FrameAck a = ack();
        a.arrived(500, 6_000 * MS);
        a.reset();
        T.eq(null, a.next(6_010 * MS, 0), "the old connection's frame is not acked on the new one");
        a.arrived(3, 6_020 * MS);
        T.yes(a.next(6_030 * MS, 0).startsWith("CLIENT_FRAME_ACK 3 10 "), "the new one's first frame");
    }
}
