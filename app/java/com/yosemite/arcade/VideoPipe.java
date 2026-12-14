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
 *    from the host's connection only. The game's own frame rate is {@link FrameRate}'s; in Auto a 30 fps game whose
 *    copies cost bits is streamed at 30 ({@link GamePace}). The server holds one pace: the lower of the two
 *    ({@link #sayPace}).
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
         * Ask the server for this many frames a second (0: as many as the stream has): the decoder can't keep up, or a
         * 30 fps game is streamed at 30. Called with the decision it says, under one lock (no other pace call comes
         * between): queue it, nothing slow.
         * @param why null: the decoder's own change, the game asking nothing (the listener says it in the decoder's
         *     words); else what says it (a rest, a new connection, the game's frame rate), and the caller logs
         */
        void decodePace(int fps, String why);
        /** A change of the game's pace (or the decoder's while the game's holds), in words for the event log. */
        default void paceNote(String words) { }
    }

    /** {@link #restPace}: the decoder's pace was held (it comes back once the decoder is behind again). */
    static final int RESTED_DECODER = 1;
    /** {@link #restPace}: the game's 30 was held (asked again once the picture is back). */
    static final int RESTED_GAME = 2;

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
    /**
     * Auto frame rate: under Smooth, a 30 fps game's tiny copies are left out and each game frame stays on screen 2
     * refreshes; the host has a game whose copies cost bits streamed at 30 (GamePace). Read anywhere; written only by
     * {@link #setAutoRate}.
     */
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
    private final GamePace game = new GamePace(); // (under paceSay)
    private int said; // the pace the server holds from us, the decoder's and the game's in one (under paceSay)
    private volatile boolean gameAt30; // the seat streams 30 for this game (GamePace.streaming30): even it out, say so
    private volatile boolean gameResting; // the host stopped decoding (restPace) and the picture isn't back yet
    private long lastFramesIn; // (the pace tick's)
    private int lastId = -1;
    private long lastAskMs;
    private boolean waitIsRepair; // the keyframe waited for was asked to mend a picture (its follow-up waits as it did)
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
        show = new FrameShow(vsync, paced, this, () -> autoRate && (rate.copiesTiny30() || gameAt30), this::firstOut,
                appVsyncOffset, presentationDeadline);
        decoder = new VideoDecoder(heard, frames, show, this, vsync);
        vsync.postDelayed(paceTick, 1000);
    }

    /** Once a second. */
    private final Runnable paceTick = new Runnable() {
        @Override public void run() {
            if (!running) return;
            vsync.postDelayed(this, 1000);
            paceSecond();
        }
    };

    /**
     * Once a second (the refresh thread): does the decoder keep up, and does the game run at 30? Both paces are said
     * as one. Host only: a guest asks for no pace.
     */
    void paceSecond() {
        if (!host) return;
        String note = null;
        int cap;
        synchronized (paceSay) {
            boolean decoder = pace.second() != DecodePace.UNCHANGED;
            cap = pace.stated();
            long in = framesIn;
            int perS = (int) (in - lastFramesIn);
            lastFramesIn = in;
            String why = game.second(autoRate, !gameResting, cap > 0, perS, rate);
            String wire = sayPace(why == null);
            if (why != null) note = why + "; " + wire;
            else if (decoder && game.wanted() != 0) // (with the game asking nothing, the listener says the decoder's)
                note = (cap > 0 ? "the decoder keeps up with " + cap + " fps" : "the decoder keeps up again") + "; " + wire;
            if (gameAt30) gamePacedSeconds++;
            gamePaceChecks = game.checks;
            gamePaceBackTo60 = game.backTo60;
            gamePaceRefused = game.refused();
        }
        if (cap > 0) {
            pacedSeconds++;
            if (lowestPace == 0 || cap < lowestPace) lowestPace = cap;
        }
        if (note != null) listener.paceNote(note);
    }

    /**
     * Under paceSay: the lower of the decoder's pace and the game's goes to the server where it changed (0: neither).
     * decoderOnly: the change is the decoder's own (in its words by the listener while the game asks nothing).
     * Returns what happened on the wire, in words.
     */
    private String sayPace(boolean decoderOnly) {
        int d = pace.stated(), g = game.wanted();
        int want = d == 0 ? g : g == 0 ? d : Math.min(d, g);
        rate.held = game.state == GamePace.ASKED;
        gameAt30 = game.streaming30();
        if (want == said) return want == 0 ? "the server stays at the full frame rate" : "the server stays at " + want;
        said = want;
        if (host) listener.decodePace(want, decoderOnly && g == 0 ? null : "the game's frame rate");
        return want == 0 ? "asked the server for the full frame rate"
                : want == g ? "asked the server for " + want : "asked the server for the decoder's pace of " + want + " fps";
    }

    /**
     * A new connection: the pace is said again, 0 too (whether the seat forgets a pace with the client that asked for
     * it isn't known, and one left from a game that ended without a word would cap this one). Resting (the host stepped
     * away or its picture is hidden) it is 0.
     */
    void restatePace() {
        synchronized (paceSay) {
            if (host) listener.decodePace(said, "a new connection");
        }
    }

    /**
     * The host stops decoding its picture (stepped away, the picture hidden, the stream ending): a pace caps everyone's
     * capture, so it comes off (DECODE_PACE 0, host), and the game's 30 isn't asked for again until the picture is back.
     * What the decoder learnt is kept. Returns which pace the server held: {@link #RESTED_DECODER}, {@link #RESTED_GAME}.
     */
    int restPace(String why) {
        synchronized (paceSay) {
            gameResting = true;
            boolean d = pace.rest(), g = game.rest();
            rate.held = false;
            gameAt30 = false;
            if (said > 0 && host) listener.decodePace(0, why);
            said = 0;
            return (d ? RESTED_DECODER : 0) | (g ? RESTED_GAME : 0);
        }
    }

    /** Frame rate Auto (true) or 60 (the game menu, a screen's start). Main thread. */
    void setAutoRate(boolean auto) {
        autoRate = auto;
        if (auto) return; // (the tick asks once the game shows 30 again)
        String note = null;
        synchronized (paceSay) {
            String why = game.autoOff();
            if (why != null) note = why + "; " + sayPace(false);
        }
        if (note != null) listener.paceNote(note);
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

    /** Frames the decoder holds even while it keeps up (for the stats). */
    int decoderHolds() { return decoder.holds(); }

    /** Game runs at about 30 fps (detected), for the stats. */
    boolean game30() { return rate.game30(); }

    /** Frames that carried a picture change (not a tiny copy), for the stats. */
    long framesNew() { return rate.framesNew; }

    /** Auto frame rate is evening out a 30 fps game (its copies are tiny, so they're left out, or it's streamed at 30). */
    boolean evenCadence() { return autoRate && show.paced() && (rate.copiesTiny30() || gameAt30); }

    /** The seat streams 30 for this game (GamePace), for the stats. */
    boolean gameStreaming30() { return gameAt30; }

    /** Streamed at 30: frames that showed one game frame twice (the capture's beat slipping against the game's). */
    long twiceAt30() { return rate.twiceAt30; }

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
            gameResting = false; // (the game's 30 may be asked for again)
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

    /** The picture changed size: the decoder's pace learnt for the old size doesn't hold (the game's does). */
    private void newSize() {
        String note = null;
        synchronized (paceSay) {
            boolean held = pace.reset();
            String wire = sayPace(true);
            if (held && game.wanted() != 0) note = "the picture changed size, the decoder's pace is off; " + wire;
        }
        if (note != null && host) listener.paceNote(note);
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
