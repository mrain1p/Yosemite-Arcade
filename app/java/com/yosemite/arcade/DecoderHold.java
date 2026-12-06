package com.yosemite.arcade;

/**
 * How many frames the decoder holds even while it keeps up (plain Java), so that VideoPipe counts as backlog only the
 * frames it is behind by.
 *
 * Some decoders give a frame out only once a few later ones have gone in (an older hardware decoder without the
 * low-latency mode may fill H.264's picture buffer first, 4 frames or more at 1080p), at any frame rate. Counting
 * those as waiting would make such a decoder look behind all the time: the gate would let frames go and the pace slide
 * to its floor, for a TV that keeps up. The seat's own web client counts only decode requests its decoder has not
 * taken yet (WebCodecs' decodeQueueSize), which leaves them out too.
 *
 * Measured as the fewest frames handed in after a frame by the time that frame came out, lowest since the decoder
 * opened. A decoder that keeps up shows its real depth within a few frames; one behind from the start shows a little
 * more, which it is then counted from.
 *
 * Called from the decoder's output thread and the network thread: synchronized.
 */
final class DecoderHold {

    /** H.264 never holds more than 16 frames (its largest picture buffer): a frame out later than that was late. */
    static final int MOST = 16;

    private int held = -1; // -1: not known yet (nothing turned out)

    /** A new decoder: its depth is not known yet. */
    synchronized void reset() {
        held = -1;
    }

    /** Frames it holds while keeping up, as far as known (0 until a frame came out). */
    synchronized int held() {
        return Math.max(0, held);
    }

    /** The decoder turned out the frame handed to it as number pts, when frames up to number fed had gone in. */
    synchronized void turnedOut(long pts, long fed) {
        long after = fed - pts;
        if (after < 0 || after > MOST) return;
        if (held < 0 || after < held) held = (int) after;
    }

    /** Of the frames inside the decoder (handed in, not out yet), how many it is behind by. */
    synchronized int behind(long inside) {
        return (int) Math.max(0, Math.min(1000, inside - Math.max(0, held)));
    }
}
