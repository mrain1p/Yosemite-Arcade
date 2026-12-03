package com.yosemite.arcade;

import android.media.MediaCodec;
import android.media.MediaCodecInfo;
import android.media.MediaCodecList;
import android.media.MediaFormat;
import android.os.Build;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Process;
import android.view.Choreographer;
import android.view.Surface;

import java.util.ArrayDeque;

import java.nio.ByteBuffer;

/**
 * Stream picture: Selkies video messages (0x04, 12-byte header + H.264) → hardware decoder → screen.
 *
 * Decoder: the TV's dedicated low-latency one when it has it (Google TV Streamer:
 * c2.mtk.avc.decoder.lowlatency), else a hardware decoder with the low-latency feature, else the
 * default with Moonlight's low-latency keys. Frames are fed straight from the network thread.
 *
 * Showing frames, two ways (Moonlight's names):
 *  - smooth ("balanced", default): decoded frames wait in a queue of at most two; on every screen
 *    refresh (Choreographer) exactly one is handed to the screen. Wi-Fi delivers frames in small clumps;
 *    handing them over as they come made two land in one refresh (one lost) and the next refresh repeat
 *    (measured: 45-53 of 60 frames really shown). Costs at most about one refresh of delay.
 *  - lowest latency: the newest decoded frame goes to the screen at once, older ones are dropped.
 * framesShown counts what Android reports as really rendered (OnFrameRenderedListener).
 *
 * Header (big-endian): u8 0x04, u8 flags (low nibble 1 = keyframe, high nibble codec 1 = H.264),
 * u16 frame id, u16 stripe y, u16 width, u16 height, u16 reference frame id.
 */
final class VideoPipe {

    interface Listener {
        /** The picture can't continue without a keyframe (start, decoder error, a missing frame). */
        void needKeyframe(String why);
        /** A frame we couldn't decode: the server then builds the next frames on one we have. */
        void lostFrame(int id);
        /** First frame on screen. */
        void onFirstFrame(int width, int height);
    }

    private final Listener listener;
    private Surface surface;
    private volatile MediaCodec codec;
    private volatile String codecName = "";
    private int width, height;
    private boolean haveKey;
    private int lastId = -1;
    // Frames we couldn't decode (decoder busy, or built on one of these). Like Selkies' web player: a
    // frame may build on an older frame than the last one (the server picks), so only frames that build on
    // a lost one are skipped; the server hears LOST_FRAME and recovers; a keyframe only after 1 s of that.
    private final ArrayDeque<Integer> lost = new ArrayDeque<>();
    private long lostSince;
    volatile long framesLost, olderRefs; // olderRefs: frames built on an older frame than the last (normal)
    private Thread outThread;
    private volatile boolean running = true;
    private final java.util.concurrent.atomic.AtomicBoolean firstShown = new java.util.concurrent.atomic.AtomicBoolean();
    // stats
    volatile long framesIn, framesShown, framesDropped, inputFull, keyframes, bytesIn;
    volatile long decodeUsSum, decodeCount, decodeUsMax;
    private final long[] queuedAt = new long[64]; // by pts slot: when each frame went into the decoder
    private final boolean paced;
    private final ArrayDeque<Integer> ready = new ArrayDeque<>(); // decoded, waiting for a refresh (paced)
    private HandlerThread vsyncThread;
    private Handler vsync;
    volatile long framesReleased;
    // Game frame rate: the server always streams 60; a 30 fps game sends every frame twice, the copy tiny
    // (nothing changed). Count the frames that carry a picture change; in Auto, a 30 fps game's copies are
    // left out and each game frame stays on screen exactly 2 refreshes (even pacing, no 1-3 judder).
    volatile long framesNew, repeatsSkipped;
    volatile boolean autoRate = true;
    private volatile boolean game30, copiesTiny30; // detected 30 fps game / and its copies are tiny (can be left out)
    private final boolean[] repeatAt = new boolean[64]; // by pts slot
    private double bigAvg = 20_000;
    private int winFrames, winNew, votes30, votes60, winAlt, altVotes30, altVotes60, prevLen, prevLen2;
    private int vsyncsSinceRelease = 9;

    VideoPipe(Listener listener, boolean paced) {
        this.listener = listener;
        this.paced = paced;
        vsyncThread = new HandlerThread("arcade-video-vsync", Process.THREAD_PRIORITY_URGENT_DISPLAY);
        vsyncThread.start();
        vsync = new Handler(vsyncThread.getLooper());
        if (paced) vsync.post(() -> Choreographer.getInstance().postFrameCallback(onRefresh));
    }

    /** Smooth pacing: one decoded frame per screen refresh. */
    private final Choreographer.FrameCallback onRefresh = new Choreographer.FrameCallback() {
        @Override public void doFrame(long frameTimeNanos) {
            if (!running) return;
            MediaCodec c = codec;
            vsyncsSinceRelease++;
            Integer idx = null;
            boolean hold = autoRate && copiesTiny30 && vsyncsSinceRelease < 2; // each game frame stays 2 refreshes
            if (!hold) synchronized (ready) { idx = ready.pollFirst(); }
            if (idx != null && c != null) {
                try { c.releaseOutputBuffer(idx, frameTimeNanos); framesReleased++; vsyncsSinceRelease = 0; firstOut(); } catch (Exception ignored) { }
            }
            Choreographer.getInstance().postFrameCallback(this);
        }
    };

    String decoderName() { return codecName; }

    /** Game runs at about 30 fps (detected), for the stats. */
    boolean game30() { return game30; }

    /** Auto frame rate is evening out a 30 fps game (its copies are tiny, so they're left out). */
    boolean evenCadence() { return autoRate && paced && copiesTiny30; }

    /** Network thread: is this frame a copy of the last one (tiny)? Also votes on the game's frame rate. */
    private boolean countRate(int len) {
        boolean repeat = len < 1500 && len < bigAvg / 8;
        if (!repeat) { framesNew++; winNew++; bigAvg += (len - bigAvg) * 0.02; }
        // A constant-bitrate encoder still spends bits on a copy (it sharpens the same picture), so copies
        // aren't tiny there; but a 30 fps game then gives a steady small/big/small/big rhythm a 60 fps game doesn't.
        if (prevLen2 > 0 && ((prevLen < prevLen2) != (len < prevLen))
                && Math.min(len, prevLen) < 0.85 * Math.max(len, prevLen)) winAlt++;
        prevLen2 = prevLen; prevLen = len;
        if (++winFrames >= 60) { // about a second
            if (winNew >= 24 && winNew <= 36) { votes30++; votes60 = 0; }
            else if (winNew > 45) { votes60++; votes30 = 0; }
            // fewer than 24: a still screen (menu, pause): no vote
            if (votes30 >= 2) copiesTiny30 = true;
            if (votes60 >= 2) copiesTiny30 = false;
            if (winNew >= 24) { // not a still screen
                if (winAlt >= 48) { altVotes30++; altVotes60 = 0; }
                else if (winAlt <= 30) { altVotes60++; altVotes30 = 0; }
            }
            boolean alt30 = altVotes30 >= 2 ? true : altVotes60 >= 2 ? false : game30 && !copiesTiny30;
            game30 = copiesTiny30 || alt30;
            winFrames = 0; winNew = 0; winAlt = 0;
        }
        return repeat;
    }

    /** The surface is ready (or gone, with null). Frames before that are skipped; a keyframe follows. */
    synchronized void setSurface(Surface s) {
        surface = s;
        releaseCodec();
        haveKey = false;
        if (s != null) listener.needKeyframe("surface ready");
    }

    /** Network thread. */
    void onFrame(byte[] d, int len) {
        if (len <= 12) return;
        boolean repeat = countRate(len);
        framesIn++;
        repeatAt[(int) (framesIn & 63)] = repeat; // pts = framesIn after this
        bytesIn += len;
        boolean key = (d[1] & 0x0F) == 1;
        int codecId = (d[1] >> 4) & 0x0F;
        int id = ((d[2] & 0xFF) << 8) | (d[3] & 0xFF);
        int w = ((d[6] & 0xFF) << 8) | (d[7] & 0xFF), h = ((d[8] & 0xFF) << 8) | (d[9] & 0xFF);
        int ref = ((d[10] & 0xFF) << 8) | (d[11] & 0xFF);
        if (codecId != 1) { listener.needKeyframe("not H.264"); return; }
        synchronized (this) {
            if (surface == null || !running) return; // a frame still on its way after stop() must not reopen the decoder
            if (key) {
                keyframes++;
                // the output side died (decoder error): start the decoder over with this keyframe
                boolean outDead = codec != null && outThread != null && !outThread.isAlive();
                if (codec == null || outDead || w != width || h != height) {
                    releaseCodec();
                    if (!openCodec(w, h)) return;
                }
                haveKey = true;
            } else if (!haveKey || codec == null) {
                return; // waiting for a keyframe (already asked for)
            } else {
                while (!lost.isEmpty() && ((id - lost.peekFirst()) & 0xFFFF) >= 32768) lost.pollFirst();
                if (ref != id && lost.contains(ref)) { // builds on a frame we couldn't decode
                    markLost(id);
                    return;
                }
                lostSince = 0;
                if (ref != lastId) olderRefs++;
            }
            lastId = id;
            if (key) { lost.clear(); lostSince = 0; }
            try {
                int in = codec.dequeueInputBuffer(8_000);
                if (in < 0) { inputFull++; markLost(id); return; }
                ByteBuffer b = codec.getInputBuffer(in);
                b.clear();
                b.put(d, 12, len - 12);
                long pts = framesIn; // a counter: only used to find when it went in
                queuedAt[(int) (pts & 63)] = System.nanoTime();
                codec.queueInputBuffer(in, 0, len - 12, pts, key ? MediaCodec.BUFFER_FLAG_KEY_FRAME : 0);
            } catch (Exception e) {
                releaseCodec();
                haveKey = false;
                listener.needKeyframe("decoder error: " + e.getMessage());
            }
        }
    }

    /** Remembers a frame we skipped and tells the server; after a second of it, asks for a keyframe. */
    private void markLost(int id) {
        framesLost++;
        lost.addLast(id);
        if (lost.size() > 64) lost.pollFirst();
        long now = System.currentTimeMillis();
        if (lostSince == 0) lostSince = now;
        if (now - lostSince > 1000) {
            haveKey = false;
            lost.clear();
            lostSince = 0;
            listener.needKeyframe("frames lost for 1 s");
        } else {
            listener.lostFrame(id);
        }
    }

    void stop() {
        running = false;
        synchronized (this) { releaseCodec(); }
        vsyncThread.quitSafely();
    }

    /**
     * First frame handed to the screen (also when a TV never reports rendered frames). No lock on this pipe: it is
     * called from the decoder's frame-rendered callback, which on Android 7 holds the decoder's own lock, while
     * stop() holds this pipe and waits for that decoder lock in MediaCodec.stop(): a deadlock (Fire TV froze on quit).
     */
    private void firstOut() {
        if (firstShown.compareAndSet(false, true)) listener.onFirstFrame(width, height);
    }

    String pacing() { return paced ? "smooth" : "lowest latency"; }

    // ---- decoder ------------------------------------------------------------------------------

    private boolean openCodec(int w, int h) {
        String name = pickDecoder();
        for (int attempt = 0; attempt < 3; attempt++) {
            MediaCodec c = null;
            try {
                c = name != null ? MediaCodec.createByCodecName(name) : MediaCodec.createDecoderByType(MediaFormat.MIMETYPE_VIDEO_AVC);
                MediaFormat f = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, w, h);
                if (attempt < 2) {
                    if (Build.VERSION.SDK_INT >= 30) f.setInteger(MediaFormat.KEY_LOW_LATENCY, 1);
                    f.setInteger(MediaFormat.KEY_PRIORITY, 0); // real time
                }
                if (attempt == 0 && c.getName().toLowerCase(java.util.Locale.ROOT).contains("mtk")) {
                    f.setInteger("vdec-lowlatency", 1); // MediaTek (Moonlight)
                }
                c.configure(f, surface, null, 0);
                c.setOnFrameRenderedListener((mc, pts, nanoTime) -> {
                    framesShown++;
                    firstOut();
                }, vsync);
                c.start();
                codec = c;
                codecName = c.getName();
                width = w; height = h;
                lastId = -1;
                startOutput(c);
                return true;
            } catch (Exception e) {
                if (c != null) c.release();
            }
        }
        listener.needKeyframe("no decoder");
        return false;
    }

    /** The TV's low-latency H.264 decoder if it has one; null = Android's default. */
    static String pickDecoder() {
        String best = null;
        int bestScore = -1;
        for (MediaCodecInfo i : new MediaCodecList(MediaCodecList.REGULAR_CODECS).getCodecInfos()) {
            if (i.isEncoder()) continue;
            boolean avc = false;
            for (String t : i.getSupportedTypes()) if (t.equalsIgnoreCase(MediaFormat.MIMETYPE_VIDEO_AVC)) avc = true;
            if (!avc) continue;
            String n = i.getName().toLowerCase(java.util.Locale.ROOT);
            if (n.contains("secure")) continue;
            int score = 0;
            boolean software = Build.VERSION.SDK_INT >= 29 ? i.isSoftwareOnly() : n.startsWith("omx.google") || n.startsWith("c2.android");
            if (!software) score += 10;
            try {
                if (Build.VERSION.SDK_INT >= 30 && i.getCapabilitiesForType(MediaFormat.MIMETYPE_VIDEO_AVC)
                        .isFeatureSupported(MediaCodecInfo.CodecCapabilities.FEATURE_LowLatency)) score += 5;
            } catch (Exception ignored) { }
            if (n.endsWith(".lowlatency") || n.contains("low-latency") || n.contains("lowlatency")) score += 5;
            if (score > bestScore) { bestScore = score; best = i.getName(); }
        }
        return best;
    }

    private void startOutput(final MediaCodec c) {
        outThread = new Thread(() -> {
            Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_DISPLAY);
            MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
            while (running && codec == c) {
                try {
                    int idx = c.dequeueOutputBuffer(info, 20_000);
                    if (idx < 0) continue;
                    long now = System.nanoTime();
                    long us = (now - queuedAt[(int) (info.presentationTimeUs & 63)]) / 1000;
                    if (us > 0 && us < 1_000_000) {
                        decodeUsSum += us; decodeCount++;
                        if (us > decodeUsMax) decodeUsMax = us;
                    }
                    if (paced && autoRate && copiesTiny30 && repeatAt[(int) (info.presentationTimeUs & 63)]) {
                        c.releaseOutputBuffer(idx, false); // a copy of the frame already queued
                        repeatsSkipped++;
                        continue;
                    }
                    if (paced) {
                        synchronized (ready) {
                            ready.addLast(idx);
                            while (ready.size() > 2) { c.releaseOutputBuffer(ready.pollFirst(), false); framesDropped++; }
                        }
                        continue;
                    }
                    // lowest latency: newest only, drop the older ones already decoded
                    int next;
                    while ((next = c.dequeueOutputBuffer(info, 0)) >= 0) {
                        c.releaseOutputBuffer(idx, false);
                        framesDropped++;
                        idx = next;
                    }
                    c.releaseOutputBuffer(idx, now);
                    framesReleased++;
                    firstOut();
                } catch (Exception e) {
                    break; // codec released or failed: the input side reopens it on the next keyframe
                }
            }
        }, "arcade-video-out");
        outThread.start();
    }

    private void releaseCodec() {
        MediaCodec c = codec;
        codec = null;
        synchronized (ready) { ready.clear(); } // buffers of the old decoder
        if (c == null) return;
        try { c.stop(); } catch (Exception ignored) { }
        try { c.release(); } catch (Exception ignored) { }
        Thread t = outThread;
        if (t != null && t != Thread.currentThread()) {
            try { t.join(200); } catch (InterruptedException ignored) { }
        }
    }
}
