package com.yosemite.arcade;

/**
 * The host's frame acks (plain Java), as the stream seat's own web client sends them:
 * {@code CLIENT_FRAME_ACK <id> <heldMs> <stamp> <bytes>}. The id is the newest frame that arrived; heldMs how long it
 * waited for this ack (the server takes it off the round trip it measures); the stamp the sender's clock in epoch ms
 * with one decimal, from one steady clock (the server reads the acks' spacing off it); bytes the binary message bytes
 * the socket has taken in so far (the server reads off it what its path still holds of the stream).
 *
 * The id and its arrival are kept together: an ack never pairs a new id with the time of the frame before it (the seat
 * then logs "an earlier frame's, no round trip" and throws the ack away). Sent every tick while frames come; with the
 * same id over {@link #QUIET_MS}, once that often (the web client's rule).
 *
 * Called from the network thread (arrived) and the ack thread (next): synchronized.
 */
final class FrameAck {

    /** An id unchanged and a frame older than this: acked once this often instead of every tick. */
    static final long QUIET_MS = 1000;

    private final long originEpochMs, originNanos;
    private int id = -1;
    private long at;          // nanoTime when that frame arrived
    private int ackedId = -1;
    private long ackedAt;     // nanoTime of the last ack

    /** @param originEpochMs the wall clock (epoch ms) at originNanos: the stamps count on from it, steadily */
    FrameAck(long originEpochMs, long originNanos) {
        this.originEpochMs = originEpochMs;
        this.originNanos = originNanos;
    }

    /** A video frame arrived (network thread). */
    synchronized void arrived(int frameId, long nowNanos) {
        id = frameId;
        at = nowNanos;
    }

    /** A new connection: nothing to ack until its first frame. */
    synchronized void reset() {
        id = -1;
        ackedId = -1;
    }

    /** The ack to send now, or null (no frame yet, or acked recently enough). */
    synchronized String next(long nowNanos, long bytesIn) {
        if (id < 0) return null;
        long quiet = QUIET_MS * 1_000_000L;
        if (id == ackedId && nowNanos - ackedAt < quiet && nowNanos - at >= quiet) return null;
        ackedId = id;
        ackedAt = nowNanos;
        long held = Math.max(0, (nowNanos - at + 500_000) / 1_000_000);
        long tenths = originEpochMs * 10 + Math.max(0, nowNanos - originNanos + 50_000) / 100_000;
        return text(id, held, tenths, bytesIn);
    }

    /** {@code CLIENT_FRAME_ACK <id> <heldMs> <stamp ms, one decimal> <bytes>}. */
    static String text(int id, long heldMs, long stampTenthsMs, long bytes) {
        return "CLIENT_FRAME_ACK " + id + " " + heldMs + " " + stampTenthsMs / 10 + "." + stampTenthsMs % 10 + " " + bytes;
    }
}
