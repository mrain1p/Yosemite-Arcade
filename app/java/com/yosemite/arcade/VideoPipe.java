package com.yosemite.arcade;

import android.os.Handler;
import android.os.HandlerThread;
import android.os.Process;
import android.os.SystemClock;
import android.view.Surface;

/**
 * Stream picture: Selkies video messages (0x04, 12-byte header + H.264) → hardware decoder → screen. Four parts:
 *  - this pipe, on the network thread: decides on each frame as it arrives ({@link DecodeGate}) and queues a copy; it
 *    never waits for the decoder, so sound and the socket keep flowing while it is behind. A decoder that stays
 *    behind gets fewer frames: {@link DecodePace} asks the server for a lower frame rate (DECODE_PACE), once a second,
 *    from the host's connection only. The game's own frame rate is {@link FrameRate}'s.
 *  - {@link FrameFeed}: the frames decided on, waiting for the decoder.
 *  - {@link VideoDecoder}: the decoder ({@link Decoders} chooses it: the TV's dedicated low-latency one when it has it,
 *    e.g. the Google TV Streamer's c2.mtk.avc.decoder.lowlatency, else a hardware one with the low-latency feature,
 *    else the default with Moonlight's low-latency keys) and its two threads: "arcade-video-in" waits for a free input
 *    buffer and hands each frame over (opening the decoder at a keyframe), "arcade-video-out" takes decoded frames.
 *  - {@link FrameShow}: decoded frames to the screen, smooth (one per refresh) or lowest latency.
 * The counters are {@link VideoStats}'; framesShown counts what Android reports as really rendered.
 *
 * Header (big-endian): u8 0x04, u8 flags (low nibble 1 = keyframe, high nibble the codec: 1 H.264, 2 VP8, 3 VP9,
 * 4 AV1, 5 H.265, the seat's own numbers), u16 frame id, u16 stripe y, u16 width, u16 height, u16 reference frame id.
 * The pipe decodes whatever codec the frames say, opening the device's decoder for it at a keyframe. The app asks the
 * seat for H.264 (every device decodes it in hardware); the others arrive only from a debug start command so far.
 *
 * Locks, in this order only: the decoder's, then the feed lock ({@link FrameFeed}, which also guards the gate) or
 * {@link #paceSay}.
 */
final class VideoPipe extends VideoStats {

    interface Listener {
        /** The picture can't continue without a keyframe (start, decoder error, a missing frame). */
        void needKeyframe(String why);
        /** A frame we let go (host only): the server's encoder then builds the next frames on one we have. */
        void lostFrame(int id);
        /** First frame on screen. */
        void onFirstFrame(int width, int height);
        /** The picture came at another size after the first (the decoder opened again for it): the screen's shape follows. */
        default void onSize(int width, int height) { }
        /**
         * The decoder can't keep up: ask the server for this many frames a second (0: as many as the stream has). Called
         * with the decision it says, under one lock (no other pace call comes between): queue it, nothing slow.
         * @param why null: the decoder's own change; else what says it (a rest, a new connection), and the caller logs
         */
        void decodePace(int fps, String why);
    }

    /** Why a keyframe is asked for after {@link DecodeGate#OLDER}: one of the asks that wait longer each time (the listeners). */
    static final String OLDER_ASK = "built on an older frame (software decoder)";

    /** The frame rate the stream is asked for (StreamActivity's SETTINGS): a pace that rises to it asks for nothing. */
    static final int STREAM_FPS = 60;

    private final Listener listener;
    /**
     * This pipe's connection is the stream's host: its LOST_FRAME and DECODE_PACE reach the server (rule 10). A guest's
     * frames let go are repaired by a keyframe, and it asks for no pace (that sets the capture rate of everyone's game).
     */
    volatile boolean host = true;
    /** Auto frame rate: under Smooth, a 30 fps game's tiny copies are left out and each game frame stays on screen 2 refreshes. */
    volatile boolean autoRate = true;
    /** Someone else takes this game's picture: a keyframe asked here reaches them too (KeyAsk, DecodeGate.shared). Main thread writes. */
    volatile boolean shared;
    private volatile boolean running = true;

    // ---- the gate: the network thread decides, the feed thread hands over (all under the feed lock, `frames`) ----
    private final FrameFeed frames = new FrameFeed();
    private final DecodeGate gate = new DecodeGate();
    private final DecodePace pace = new DecodePace(STREAM_FPS);
    /**
     * A pace is decided and said in one step: the tick, a rest and a new size run on different threads, and one that
     * came between another's decision and its DECODE_PACE would be overtaken by it (the server left holding a pace
     * DecodePace thinks is off). DecodePace's own lock isn't used for this: the decoder threads count frames under it.
     */
    private final Object paceSay = new Object();
    private int lastId = -1;
    private long lastAskMs;
    private boolean waitIsRepair; // the keyframe waited for was asked to mend a picture (its follow-up waits as it did)
    private volatile boolean everPaced;
    private final FrameRate rate = new FrameRate();
    private final Handler vsync;
    private final FrameShow show;
    private final VideoDecoder decoder;

    /**
     * One refresh thread for the app's life, shared by each game's pipe in turn: the Choreographer Android makes for
     * it can't be closed, so a thread per game left one behind at every game's end (StrictMode: "dispose not called").
     * A stopped pipe's callbacks see running false and post nothing more. The pace tick and the frame-rendered
     * callbacks run there too.
     */
    private static HandlerThread vsyncThread;

    private static synchronized android.os.Looper vsyncLooper() {
        if (vsyncThread == null || !vsyncThread.isAlive()) {
            vsyncThread = new HandlerThread("arcade-video-vsync", Process.THREAD_PRIORITY_URGENT_DISPLAY);
            vsyncThread.start();
        }
        return vsyncThread.getLooper();
    }

    /** appVsyncOffset, presentationDeadline: the display's (ns, 0 unknown), for lowest delay's hold before Android 13. */
    VideoPipe(Listener listener, boolean paced, long appVsyncOffset, long presentationDeadline) {
        this.listener = listener;
        vsync = new Handler(vsyncLooper());
        show = new FrameShow(vsync, paced, this, () -> autoRate && rate.copiesTiny30(), this::firstOut,
                appVsyncOffset, presentationDeadline);
        decoder = new VideoDecoder(heard, frames, show, this, vsync);
        vsync.postDelayed(paceTick, 1000);
    }

    /** Once a second: does the decoder keep up? (Host only: a guest asks for no pace.) */
    private final Runnable paceTick = new Runnable() {
        @Override public void run() {
            if (!running) return;
            vsync.postDelayed(this, 1000);
            if (!host) return;
            int cap;
            synchronized (paceSay) {
                int changed = pace.second();
                cap = pace.stated();
                if (changed != DecodePace.UNCHANGED) {
                    if (changed > 0) everPaced = true;
                    listener.decodePace(changed, null);
                }
            }
            if (cap > 0) {
                pacedSeconds++;
                if (lowestPace == 0 || cap < lowestPace) lowestPace = cap;
            }
        }
    };

    /**
     * A new connection: the pace is said again (0 to clear one asked for earlier), unless this stream was never paced.
     * Resting (the host stepped away or its picture is hidden) it is 0: a kept pace waits until the decoder is behind again.
     */
    void restatePace() {
        synchronized (paceSay) {
            if (everPaced && host) listener.decodePace(pace.stated(), "a new connection");
        }
    }

    /**
     * The host stops decoding its picture (stepped away, the picture hidden, the stream ending): the pace caps everyone's
     * capture, so it comes off; what was learnt is kept. True when the server held one: DECODE_PACE 0 went out (host).
     */
    boolean restPace(String why) {
        synchronized (paceSay) {
            if (!pace.rest()) return false;
            if (host) listener.decodePace(0, why);
            return true;
        }
    }

    /**
     * Decode backlog: frames decided on and not yet turned out by the decoder, less those it holds even while keeping
     * up (DecoderHold). Under the feed lock.
     */
    private int backlog() {
        if (decoder.opening()) return 0;
        return frames.waiting() + decoder.behind();
    }

    /** Smooth pacing's queue in words, or lowest delay's hold, for the stream's end line. */
    String queueSummary() { return show.queueSummary(); }

    String decoderName() { return decoder.name(); }

    /** The header's codec number the decoder is open for (1 H.264, 5 H.265; 0 none yet). Any thread. */
    int codecNow() { return decoder.codec(); }

    /**
     * Debug mode's press-to-picture probe (DelayProbe): armed by each press, the arrival (nanoTime) of the first new frame
     * after it, 0 until one came, and the codec the frames come in. Written on the network thread only while armed, so a
     * game without a probe pays one volatile read a frame.
     */
    volatile long probeNewAt;
    volatile int probeCodec;
    private volatile boolean probeArmed;

    void probeArm() { probeNewAt = 0; probeArmed = true; }

    void probeDisarm() { probeArmed = false; }

    /** Frames the decoder holds even while it keeps up (for the stats). */
    int decoderHolds() { return decoder.holds(); }

    /** Game runs at about 30 fps (detected), for the stats. */
    boolean game30() { return rate.game30(); }

    /** Frames that carried a picture change (not a tiny copy), for the stats. */
    long framesNew() { return rate.framesNew; }

    /** Auto frame rate is evening out a 30 fps game (its copies are tiny, so they're left out). */
    boolean evenCadence() { return autoRate && show.paced() && rate.copiesTiny30(); }

    /** The surface is ready (or gone, with null). Frames before that are skipped; a keyframe follows. */
    void setSurface(Surface s) {
        synchronized (decoder) {
            decoder.setSurface(s);
            synchronized (frames) {
                gate.configured();
                frames.drop();
                lastAskMs = SystemClock.uptimeMillis();
                waitIsRepair = false;
            }
            if (s == null) return;
            decoder.start();
            listener.needKeyframe("surface ready");
        }
    }

    /**
     * Network thread: decides on the frame (DecodeGate) and queues a copy for the feed thread. Never waits for the
     * decoder.
     */
    void onFrame(byte[] d, int len) {
        if (len <= 12) return;
        boolean repeat = rate.count(len); // (a copy of the last frame? also votes on the game's frame rate)
        if (probeArmed) { probeCodec = (d[1] >> 4) & 0x0F; if (!repeat && probeNewAt == 0) probeNewAt = System.nanoTime(); }
        framesIn++;
        bytesIn += len;
        boolean key = (d[1] & 0x0F) == 1;
        int codecId = (d[1] >> 4) & 0x0F;
        int id = ((d[2] & 0xFF) << 8) | (d[3] & 0xFF);
        int w = ((d[6] & 0xFF) << 8) | (d[7] & 0xFF), h = ((d[8] & 0xFF) << 8) | (d[9] & 0xFF);
        int ref = ((d[10] & 0xFF) << 8) | (d[11] & 0xFF);
        if (Decoders.mimeOf(codecId) == null) { listener.needKeyframe("unknown codec " + codecId); return; }
        if (!decoder.hasSurface() || !running) return; // a frame still on its way after stop() must not reopen the decoder
        if (key) keyframes++;
        long now = SystemClock.uptimeMillis();
        boolean report = false;
        String ask = null;
        synchronized (frames) {
            int waiting = backlog();
            gate.chainOnly = decoder.software();
            gate.host = host;
            gate.shared = shared;
            int decision = gate.decide(key, id, ref, waiting, now);
            if (decision != DecodeGate.NO_KEY) pace.decided(waiting, decision != DecodeGate.DECODE);
            if (decision == DecodeGate.FLUSH) {
                // all that waits predicts from before this keyframe and would only show late: it goes, and the
                // keyframe is decoded in its place
                flushes++;
                frames.drop();
            }
            switch (decision) {
                case DecodeGate.FLUSH:
                case DecodeGate.DECODE:
                    if (!key && ref != lastId) olderRefs++;
                    lastId = id;
                    frames.add(d, 12, len - 12, w, h, codecId, key, repeat, decision == DecodeGate.FLUSH);
                    break;
                case DecodeGate.DROP:
                case DecodeGate.DEPENDENT:
                    framesLost++;
                    if (decision == DecodeGate.DROP) gateDrops++;
                    if (host && !decoder.software()) report = true; // the server's encoder predicts past it
                    else { // a guest can't say so; Android's software decoder would freeze on the gap
                        gate.invalidated();
                        ask = host ? "frame let go (software decoder)" : "frame let go (guest)";
                    }
                    break;
                case DecodeGate.DROP_FOR_KEY:
                    framesLost++;
                    gateDrops++;
                    ask = "decoder behind";
                    break;
                case DecodeGate.STALE:
                    framesLost++;
                    ask = "frames lost for 1 s";
                    break;
                case DecodeGate.OLDER:
                    framesLost++;
                    ask = OLDER_ASK;
                    break;
                default: // NO_KEY: asked already; again once a second, in case that keyframe never came
                    if (now - lastAskMs >= 1000) ask = waitIsRepair ? KeyAsk.WAITING : "no keyframe yet";
            }
            if (ask != null) {
                lastAskMs = now;
                if (!KeyAsk.WAITING.equals(ask)) waitIsRepair = KeyAsk.repair(ask);
            }
        }
        if (report) listener.lostFrame(id);
        if (ask != null) listener.needKeyframe(ask);
    }

    void stop() {
        running = false;
        show.stop();
        decoder.stop();
        frames.close();
        decoder.release();
        vsync.removeCallbacksAndMessages(null); // (the thread stays for the next game)
    }

    /** The picture changed size or format: the pace learnt for the old one doesn't hold. */
    private void newSize() {
        synchronized (paceSay) {
            if (pace.reset() && host) listener.decodePace(0, null);
        }
    }

    // ---- what the decoder says ------------------------------------------------------------------

    private final VideoDecoder.Owner heard = new VideoDecoder.Owner() {
        @Override public void newSize() { VideoPipe.this.newSize(); }

        @Override public void restart(String why) {
            synchronized (frames) { gate.configured(); frames.drop(); lastAskMs = SystemClock.uptimeMillis(); waitIsRepair = false; }
            listener.needKeyframe(why);
        }

        @Override public void outputStopped() {
            synchronized (frames) { gate.invalidated(); lastAskMs = SystemClock.uptimeMillis(); waitIsRepair = false; }
            listener.needKeyframe("decoder output stopped");
        }

        @Override public void decoded() { pace.decoded(); }

        @Override public void resized(int width, int height) { listener.onSize(width, height); }
    };

    /** First frame handed to the screen (FrameShow: no lock taken). */
    private void firstOut() { listener.onFirstFrame(decoder.width(), decoder.height()); }
}
