package com.yosemite.arcade;

import java.util.Arrays;

/**
 * The stream path's own round trip, for the stats overlay ("delay N ms") and the end line: a websocket ping on the
 * game's stream socket every 2 s, carrying the time it was queued (SelkiesSocket.pingTimed); every RFC 6455 server
 * echoes it in a pong, so nothing is asked of a server owner. The pong comes behind the picture already on its way,
 * as a press's answer would. A late pong still counts: it carries its own time. Host and guest alike (a control frame
 * is none of rule 10's host-only messages). Plain Java; synchronized: the main thread starts a connection, the ack
 * thread asks, the reading thread hears the answers, any thread reads.
 */
final class NetDelay {
    /** One ping every 2 s (about 14 bytes up, 10 down). */
    static final long EVERY_NS = 2_000_000_000L;
    /** No answer this long: the next ping goes anyway (a late answer still counts: it carries its own time). */
    static final long WAIT_NS = 5_000_000_000L;
    /** The overlay: the median of the last 15 answers (about 30 s). */
    static final int RECENT = 15;
    /** The end line: the latest hour's answers. */
    static final int KEEP = 1800;
    /** This many pings on a connection and none answered: this server answers no pings, and no more go. */
    static final int GIVE_UP = 3;
    /** A connection's median is logged (Debug mode) at its 5th answer. */
    static final int FIRST_LOG = 5;

    private final int[] recent = new int[RECENT], all = new int[KEEP];
    private int recentCount, measured, asked, worst = -1, connAsked, connAnswered;
    private long lastAsk, waitingSince;
    private boolean askedHere, waiting, silent, gaveUpSaid;

    /** A new connection (main thread, as it is made): its own count towards giving up, and the overlay's range starts again. */
    synchronized void newConnection() {
        connAsked = 0; connAnswered = 0; silent = false; recentCount = 0; askedHere = false; waiting = false;
    }

    /** Ack thread, each 50 ms tick with the connection open: true when a ping should go now. */
    synchronized boolean due(long now) {
        if (silent) return false;
        if (waiting) {
            if (now - waitingSince < WAIT_NS) return false;
            if (connAnswered == 0 && connAsked >= GIVE_UP) { silent = true; return false; }
        }
        if (askedHere && now - lastAsk < EVERY_NS) return false;
        lastAsk = waitingSince = now;
        askedHere = waiting = true;
        asked++; connAsked++;
        return true;
    }

    /** Reading thread: a pong's round trip. True once per connection, at its FIRST_LOG-th answer (the caller logs). */
    synchronized boolean answered(long rttNs) {
        if (rttNs < 0 || rttNs > 60_000_000_000L) return false; // not one of ours
        int ms = (int) ((rttNs + 500_000) / 1_000_000);
        recent[recentCount % RECENT] = ms; recentCount++;
        all[measured % KEEP] = ms; measured++;
        worst = Math.max(worst, ms);
        waiting = false;
        return ++connAnswered == FIRST_LOG;
    }

    /** True once a game, when a connection gave up on pings (the caller logs it). */
    synchronized boolean gaveUpNow() {
        if (!silent || gaveUpSaid) return false;
        gaveUpSaid = true;
        return true;
    }

    /** The last RECENT answers, sorted; empty with fewer than 3 (the overlay shows nothing yet). */
    private int[] recentSorted() {
        int n = Math.min(recentCount, RECENT);
        if (n < 3) return new int[0];
        int[] r = Arrays.copyOf(recent, n);
        Arrays.sort(r);
        return r;
    }

    /** The overlay's delay, ms (-1: not yet). */
    synchronized int recentMedian() { int[] r = recentSorted(); return r.length == 0 ? -1 : TouchDelay.median(r); }
    synchronized int recentLow() { int[] r = recentSorted(); return r.length == 0 ? -1 : r[0]; }
    synchronized int recentHigh() { int[] r = recentSorted(); return r.length == 0 ? -1 : r[r.length - 1]; }

    /** For the end line: "" when never asked. */
    synchronized String summary() {
        int unanswered = Math.max(0, asked - measured - (waiting ? 1 : 0));
        if (measured == 0) return asked > 0 ? ", network delay not measured (no answer to pings)" : "";
        // (past KEEP the ring holds the latest KEEP, not in time order: sorted, that doesn't matter)
        int[] s = Arrays.copyOf(all, Math.min(measured, KEEP));
        Arrays.sort(s);
        return ", network delay over " + measured + " pings: " + TouchDelay.median(s) + " ms median / " + TouchDelay.slowestTenth(s)
                + " ms for the slowest tenth, worst " + worst + " ms" + (unanswered > 0 ? " (" + unanswered + " unanswered)" : "");
    }
}
