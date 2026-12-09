package com.yosemite.arcade;

/**
 * FrameFeed, the frames decided on and waiting for the decoder (review 2026-12-08, stream-pipeline K3): the network
 * thread queues copies (the socket reuses its buffer), the feed thread takes them in order, and a flush, a new surface
 * or a lost decoder drops what waits, including the frame being handed over at that moment.
 */
public final class AFrameQueuedBeforeAFlushNeverReachesTheDecoder {

    private static byte[] frame(int fill, int n) {
        byte[] d = new byte[12 + n];
        for (int i = 12; i < d.length; i++) d[i] = (byte) fill;
        return d;
    }

    private static void add(FrameFeed q, byte[] d, boolean key) {
        q.add(d, 12, d.length - 12, 1920, 1080, 1, key, false, false);
    }

    public static void testFramesComeOutInOrderAsCopies() throws Exception {
        FrameFeed q = new FrameFeed();
        byte[] buf = frame(1, 100);
        add(q, buf, true);
        for (int i = 12; i < buf.length; i++) buf[i] = 9; // the socket reuses its buffer for the next message
        add(q, frame(2, 50), false);
        FrameFeed.Frame a = q.take();
        T.eq(100, a.len, "the first frame's picture, after its 12-byte header");
        T.eq((byte) 1, a.data[0], "a copy: the reused buffer doesn't change it");
        T.yes(a.key, "the keyframe");
        q.done(a);
        FrameFeed.Frame b = q.take();
        T.eq(50, b.len, "then the second");
        T.eq((byte) 2, b.data[49], "its own bytes");
        T.no(b.key, "not a keyframe");
    }

    public static void testTheFrameBeingHandedOverCountsAsWaiting() throws Exception {
        FrameFeed q = new FrameFeed();
        add(q, frame(1, 10), true);
        add(q, frame(2, 10), false);
        T.eq(2, q.waiting(), "two queued");
        FrameFeed.Frame f = q.take();
        T.eq(2, q.waiting(), "one queued, one with the decoder's feed thread");
        q.done(f);
        T.eq(1, q.waiting(), "handed over");
    }

    public static void testADropMakesWhatWaitsAndWhatIsBeingHandedOverStale() throws Exception {
        FrameFeed q = new FrameFeed();
        add(q, frame(1, 10), true);
        add(q, frame(2, 10), false);
        FrameFeed.Frame taken = q.take();
        T.no(q.stale(taken), "nothing dropped yet");
        q.drop();
        T.yes(q.stale(taken), "taken before the drop: handed to no decoder");
        T.eq(1, q.waiting(), "only the one being handed over is left, and it is stale");
        q.done(taken);
        add(q, frame(3, 10), true);
        FrameFeed.Frame next = q.take();
        T.eq((byte) 3, next.data[0], "the frame after the drop comes next, not the dropped one");
        T.no(q.stale(next), "and it goes to the decoder");
    }

    public static void testClosingWakesAWaitingFeedThread() throws Exception {
        final FrameFeed q = new FrameFeed();
        final FrameFeed.Frame[] got = { new FrameFeed.Frame() };
        Thread feed = new Thread(() -> {
            try { got[0] = q.take(); } catch (InterruptedException ignored) { }
        });
        feed.start();
        Thread.sleep(50);
        q.close();
        feed.join(2000);
        T.no(feed.isAlive(), "the feed thread is not left waiting");
        T.eq(null, got[0], "and gets no frame");
        add(q, frame(1, 10), true);
        T.eq(null, q.take(), "closed: nothing more is taken");
    }
}
