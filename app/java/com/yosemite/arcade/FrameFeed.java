package com.yosemite.arcade;

import java.util.ArrayDeque;

/**
 * The frames decided on and waiting for the decoder (plain Java): the network thread adds a copy of each (the socket
 * reuses its buffer), the decoder's feed thread takes them in order. Its lock is the picture's feed lock: VideoPipe
 * decides on a frame (DecodeGate) and queues it in one step under it. A flush, a new surface or a decoder that is gone
 * drops what waits, and a frame taken before that is stale: the feed thread hands it to nobody.
 */
final class FrameFeed {

    /** A copy of one frame on its way to the decoder. */
    static final class Frame {
        byte[] data = new byte[0];
        int len, w, h, gen, codec;
        boolean key, flush, repeat;
    }

    /** Copies kept for reuse. */
    static final int SPARE = 8;

    private final ArrayDeque<Frame> feed = new ArrayDeque<>();  // decided on, waiting for a decoder input buffer
    private final ArrayDeque<Frame> spare = new ArrayDeque<>(); // copies to reuse
    private Frame feeding;           // the one the feed thread is handing over
    private volatile int superseded; // a drop: frames queued before it are not fed
    private boolean closed;

    /**
     * Queues a copy of {@code n} bytes of {@code d} from {@code off} (the frame's picture, after its header) and wakes
     * the feed thread. flush: a keyframe that starts the decoder over from what it holds.
     */
    synchronized void add(byte[] d, int off, int n, int w, int h, int codec, boolean key, boolean repeat, boolean flush) {
        Frame f = spare.isEmpty() ? new Frame() : spare.pollFirst();
        if (f.data.length < n) f.data = new byte[Math.max(n, 64 * 1024)];
        System.arraycopy(d, off, f.data, 0, n);
        f.len = n; f.w = w; f.h = h; f.key = key; f.repeat = repeat; f.codec = codec;
        f.flush = flush;
        f.gen = superseded;
        feed.addLast(f);
        notifyAll();
    }

    /** Frames waiting, and the one being handed over. */
    synchronized int waiting() { return feed.size() + (feeding != null ? 1 : 0); }

    /** Throws away what waits (and makes the frame being handed over stale). */
    synchronized void drop() {
        superseded++;
        Frame f;
        while ((f = feed.pollFirst()) != null) spareFrame(f);
    }

    /**
     * The feed thread: the next frame, waiting as long as it takes; null once closed. It is being handed over until
     * {@link #done}.
     */
    synchronized Frame take() throws InterruptedException {
        while (!closed && feed.isEmpty()) wait(200);
        if (closed) return null;
        Frame f = feed.pollFirst();
        feeding = f;
        return f;
    }

    /** The feed thread is done with the frame {@link #take} gave it. */
    synchronized void done(Frame f) {
        feeding = null;
        spareFrame(f);
    }

    /** Dropped since it was queued: it goes to no decoder. Any thread, no lock. */
    boolean stale(Frame f) { return f.gen != superseded; }

    /** The picture ends: what waits is dropped and a waiting take() returns null. */
    synchronized void close() {
        closed = true;
        drop();
        notifyAll();
    }

    private void spareFrame(Frame f) {
        if (spare.size() < SPARE) spare.addLast(f);
    }
}
