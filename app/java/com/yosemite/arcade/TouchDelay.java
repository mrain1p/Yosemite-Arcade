package com.yosemite.arcade;

import java.util.Arrays;
import java.util.Locale;

/**
 * Finger-to-game delay of the controller on the phone's own screen (StreamTouchPad), measured per press in two parts:
 * Android's own delivery (the touch read to our view getting it; a native controller would pay it too) and our page's
 * cost (our view getting it to the press's message leaving on the stream socket; only this part would go with a
 * native touch path). Plain Java: the numbers only, kept for the session summary and the Debug log.
 *
 * The decision it serves: a native touch controller (no page) is worth building only if, on a real phone, the
 * page's part has a median above about 8 ms or its slowest tenth above 16 ms (one frame).
 */
final class TouchDelay {
    /** A Debug log line every this many presses. */
    static final int BATCH = 50;
    /** The session summary looks at this many of the latest presses at most. */
    static final int KEEP = 1000;

    private final int[] android = new int[KEEP], page = new int[KEEP];
    private int total;

    /** One press, in ms. True when it completes a batch (time for a Debug log line). */
    synchronized boolean add(long androidMs, long pageMs) {
        int i = total % KEEP;
        android[i] = (int) Math.max(0, Math.min(10_000, androidMs));
        page[i] = (int) Math.max(0, Math.min(10_000, pageMs));
        total++;
        return total % BATCH == 0;
    }

    synchronized int count() { return total; }

    /** The latest batch: "Touch delay (50 presses): Android to the pad 4 ms median, pad to the game's message ...". */
    synchronized String batchLine() {
        int n = Math.min(BATCH, Math.min(total, KEEP));
        return "Touch delay (" + n + " presses): " + parts(n);
    }

    /** For the session's one-line summary: "" when nothing was pressed. */
    synchronized String summary() {
        int n = Math.min(total, KEEP);
        return n == 0 ? "" : "touch delay over " + n + " presses: " + parts(n);
    }

    private String parts(int n) {
        int[] a = latest(android, n), p = latest(page, n);
        return String.format(Locale.ROOT, "Android to the pad %d ms median, pad to the game's message %d ms median / %d ms for the slowest tenth",
                median(a), median(p), slowestTenth(p));
    }

    /** The n latest values of a ring, sorted. */
    private int[] latest(int[] ring, int n) {
        int[] r = new int[n];
        for (int k = 0; k < n; k++) r[k] = ring[((total - 1 - k) % KEEP + KEEP) % KEEP];
        Arrays.sort(r);
        return r;
    }

    static int median(int[] sorted) {
        int n = sorted.length;
        if (n == 0) return 0;
        return n % 2 == 1 ? sorted[n / 2] : (sorted[n / 2 - 1] + sorted[n / 2] + 1) / 2;
    }

    /** Where the slowest tenth starts (the 90th percentile, nearest rank). */
    static int slowestTenth(int[] sorted) {
        int n = sorted.length;
        if (n == 0) return 0;
        int rank = (int) Math.ceil(0.9 * n);
        return sorted[Math.max(0, Math.min(n - 1, rank - 1))];
    }
}
