package com.yosemite.arcade;

import java.util.ArrayDeque;

/**
 * What to do with each stream frame when the decoder may be behind (plain Java; the stream seat's own web client's
 * DecodeGate, same numbers). VideoPipe asks it once per frame, as the frame arrives.
 *
 * A frame is let go only once the decoder has had more than {@link #OVERLOAD_QUEUE} frames waiting for
 * {@link #OVERLOAD_HOLD_MS}: a short clump is decoded late rather than lost. A frame let go is reported
 * (LOST_FRAME) and the server's shared encoder then predicts past it; a frame built on one let go is let go too.
 * A frame that names itself as its reference (the encoder does not say what it builds on) can't be repaired that
 * way: the gate asks for a keyframe instead. So does a run of frames built on lost ones lasting
 * {@link #LOST_RECOVERY_MS}. A keyframe is never let go; one that finds the decoder behind is decoded in place of
 * everything waiting ahead of it ({@link #FLUSH}), which all predicts from before it and would only show late.
 * With others taking the picture, where a frame let go costs everyone a keyframe (a guest, Android's software decoder, a
 * frame that doesn't say what it builds on), the backlog may stand {@link #SHARED_HOLD_MS} instead. A hardware host's
 * LOST_FRAME needs no keyframe here; it costs one only when a viewer on Android's software decoder is in (its
 * {@link #OLDER} ask, spaced by KeyAsk), which the host can't tell. The seat's web client never meets that case (like
 * {@link #OLDER}), so its numbers are otherwise the same.
 *
 * Incident (0.27.17, 2026-12-06): the player called every frame lost that found no free decoder input within 8 ms,
 * keyframes too. A slow emulator's decoder sent about 57 LOST_FRAMEs a second, and the seat's shared encoder,
 * left with nothing to predict from, sent about 23 keyframes a second to every viewer.
 */
final class DecodeGate {

    /** Frames of decode backlog that count as falling behind. */
    static final int OVERLOAD_QUEUE = 6;
    /** How long that backlog must stand before a frame is let go, in ms. */
    static final long OVERLOAD_HOLD_MS = 250;
    /** With others in, how long a backlog may stand before a frame is let go when that costs everyone a keyframe, in ms. */
    static final long SHARED_HOLD_MS = 1000;
    /** How long frames may go undecodable before a keyframe is asked for, in ms. */
    static final long LOST_RECOVERY_MS = 1000;
    /** How many lost frame ids are remembered (a frame builds on one of the last few). */
    static final int LOST_MEMORY = 64;
    /** A remembered id this far behind the frame being decided is forgotten (ids are 16-bit and come round). */
    static final int LOST_HORIZON = 32768;

    /** Decode it. */
    static final int DECODE = 0;
    /** A keyframe while behind: throw away what waits for the decoder, then decode it. */
    static final int FLUSH = 1;
    /** Let go because the decoder stood behind; tell the server (LOST_FRAME). */
    static final int DROP = 2;
    /** Built on a frame that was let go; tell the server (LOST_FRAME). */
    static final int DEPENDENT = 3;
    /** Let go because the decoder stood behind, and the encoder doesn't say what it builds on: ask for a keyframe. */
    static final int DROP_FOR_KEY = 4;
    /** Frames built on lost ones for over a second: ask for a keyframe. */
    static final int STALE = 5;
    /** Waiting for a keyframe: skip. */
    static final int NO_KEY = 6;
    /** Built on an older frame than the one before it, for a decoder that can't follow that: ask for a keyframe. */
    static final int OLDER = 7;

    /**
     * The decoder decodes only a frame built on the one before it (Android's software decoder: c2.android.*,
     * OMX.google.*). After someone's LOST_FRAME the seat's shared encoder builds the next frame on an older one, often
     * the last keyframe; that decoder draws it on the wrong frame and the picture smears until the next keyframe
     * (seen 2026-12-11 on the phone emulator, a guest of a host that let frames go: the same frames decoded clean on
     * a PC). So such a frame is skipped and a keyframe asked for. A hardware decoder follows any reference.
     */
    volatile boolean chainOnly;
    /** This decoder's frames let go are reported (LOST_FRAME); a guest's aren't. */
    volatile boolean host = true;
    /** Someone else takes the picture: a keyframe asked here reaches them too. */
    volatile boolean shared;
    private int last = -1; // the last frame decided for the decoder (-1: none since a keyframe was needed)

    private final ArrayDeque<Integer> lost = new ArrayDeque<>();
    private long lostSince, overloadSince;
    private boolean haveKey, needKey;

    /** A new decoder (or none): it needs a keyframe before anything else. */
    void configured() {
        haveKey = false;
        needKey = true;
        reset();
    }

    /** Nothing decoded so far can be built on: only a keyframe is usable. */
    void invalidated() {
        needKey = true;
    }

    private void reset() {
        lost.clear();
        lostSince = 0;
        overloadSince = 0;
    }

    /**
     * @param key     the frame decodes on its own
     * @param id      its id (16-bit)
     * @param ref     the id it builds on; its own id where the encoder doesn't say
     * @param backlog frames handed to the decoder (or waiting to be) that have not come out yet, less those the
     *                decoder holds even while it keeps up (DecoderHold)
     * @param now     a clock in ms, above 0
     */
    int decide(boolean key, int id, int ref, int backlog, long now) {
        if (key) {
            haveKey = true;
            needKey = false;
            reset();
            last = id;
            return backlog > OVERLOAD_QUEUE ? FLUSH : DECODE;
        }
        if (!haveKey || needKey) return NO_KEY;
        boolean tracked = ref != id;
        if (chainOnly && tracked && ref != last) {
            needKey = true;
            return OLDER;
        }
        while (!lost.isEmpty() && ((id - lost.peekFirst()) & 0xFFFF) >= LOST_HORIZON) lost.pollFirst();
        if (tracked && lost.contains(ref)) {
            remember(id);
            if (lostSince == 0) lostSince = now; // (cleared by a "keeping up again" frame: the 1 s starts here, SP-D8)
            if (now - lostSince > LOST_RECOVERY_MS) {
                needKey = true;
                return STALE;
            }
            return DEPENDENT;
        }
        if (backlog > OVERLOAD_QUEUE) {
            // a let-go that a keyframe must mend waits longer while others share that keyframe; a hardware host's
            // LOST_FRAME needs no keyframe here (it costs one only when a viewer on Android's software decoder is in:
            // its OLDER ask, spaced by KeyAsk)
            if (overloadSince == 0) overloadSince = now;
            else if (now - overloadSince > (shared && (!host || chainOnly || !tracked) ? SHARED_HOLD_MS : OVERLOAD_HOLD_MS)) {
                if (!tracked) {
                    needKey = true;
                    return DROP_FOR_KEY;
                }
                remember(id);
                if (lostSince == 0) lostSince = now;
                return DROP;
            }
            last = id;
            return DECODE;
        }
        // keeping up again: the 1 s clock starts over only here, not on every frame that happens not to need a lost one
        overloadSince = 0;
        lostSince = 0;
        last = id;
        return DECODE;
    }

    private void remember(int id) {
        lost.addLast(id);
        if (lost.size() > LOST_MEMORY) lost.pollFirst();
    }
}
