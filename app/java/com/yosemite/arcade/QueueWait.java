package com.yosemite.arcade;

/**
 * What smooth pacing's queue costs, counted for the stream's end line (plain Java).
 *
 * Smooth pacing hands one decoded frame to the screen per refresh, from a queue of at most two (VideoPipe). This
 * counts, at every refresh that takes a frame: how long that frame stood in line, whether a second one stood behind
 * it, and the refreshes that found nothing while the stream was flowing (the screen repeats a frame).
 *
 * Measured on a Google TV Streamer on Wi-Fi (2026-12-07, a 60 fps game, four runs): frames wait about 20 ms, two
 * stand in line at about 80% of refreshes, and 2 to 15 refreshes in four minutes find nothing. The second frame is
 * not idle: Wi-Fi delivers frames in clumps and the queue dips to one every second or two. A rule that let the oldest
 * go once two had stood for 2 s (longer after a miss) fired 18 times in four minutes, took the wait from 20 to 18 ms
 * and made the screen repeat 52 frames instead of 2 to 15: no gain, so it was not kept. Whoever wants the 12 ms
 * picks Lowest delay, which shows every frame as it comes and repeats more.
 *
 * Called from the refresh thread; read at the end of the stream: synchronized.
 */
final class QueueWait {

    /** A refresh that finds nothing counts while the last frame was taken at most this long ago (the stream flows). */
    static final int FLOWING_MS = 100;

    private long lastTaken = -1;
    private long taken, waitedMsSum, twoWaiting, ranDry;

    /**
     * A refresh that takes a frame from the queue (not one that holds a 30 fps game's frame a second time).
     *
     * @param depth       frames waiting, before one is taken
     * @param oldestAgeMs how long the one about to be shown has waited
     */
    synchronized void refresh(int depth, int oldestAgeMs, long nowMs) {
        if (depth <= 0) {
            if (lastTaken >= 0 && nowMs - lastTaken <= FLOWING_MS) ranDry++;
            return;
        }
        lastTaken = nowMs;
        taken++;
        waitedMsSum += Math.max(0, oldestAgeMs);
        if (depth >= 2) twoWaiting++;
    }

    /** For the stream's end line: "frames waited 20 ms for their refresh, two waiting 83%, 12 refreshes found none". */
    synchronized String summary() {
        if (taken == 0) return "no frames paced";
        return "frames waited " + waitedMsSum / taken + " ms for their refresh, two waiting " + twoWaiting * 100 / taken
                + "%, " + ranDry + " refreshes found none";
    }
}
