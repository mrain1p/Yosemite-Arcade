package com.yosemite.arcade;

import java.io.IOException;
import java.io.InputStream;
import java.net.SocketTimeoutException;
import java.util.ArrayList;
import java.util.List;

/**
 * SelkiesSocket.QuietRead, the one judge of "the server went silent" (review 2026-12-24, finding 36): a phone player
 * stepped away from a quiet game without the picture; the limit was lifted from the main thread, but the read already
 * waiting still ran out after its 15 s and the game showed a lost connection and reconnected. A read that runs out
 * of time asks the limit in force now, and ends only when that long has really passed since the last byte.
 */
public final class AReadThatRanOutOfTimeAsksTheSilenceLimitAgain {

    /** A socket's stream by script: each read either runs out after so many ms (a negative entry) or gives a byte. */
    private static final class Line extends InputStream {
        final int[] script; int at; long clock;
        Line(int... script) { this.script = script; }
        @Override public int read() throws IOException {
            if (at >= script.length) return -1;
            int step = script[at++];
            if (step < 0) { clock += -step; throw new SocketTimeoutException("Read timed out"); }
            clock += step;
            return 7;
        }
        @Override public int read(byte[] b, int off, int len) throws IOException {
            int c = read();
            if (c < 0) return -1;
            b[off] = (byte) c;
            return 1;
        }
    }

    private static final class Rig implements SelkiesSocket.QuietRead.Limit {
        final Line line; int limit; final List<Integer> waits = new ArrayList<>();
        final SelkiesSocket.QuietRead in;
        Rig(int limit, int... script) {
            this.limit = limit;
            line = new Line(script);
            in = new SelkiesSocket.QuietRead(line, this) { @Override long now() { return line.clock; } };
        }
        @Override public int ms() { return limit; }
        @Override public void waitFor(int ms) { waits.add(ms); }
        boolean silent() throws IOException {
            try { in.read(new byte[4], 0, 4); return false; } catch (SocketTimeoutException e) { return true; }
        }
    }

    public static void testSilenceForTheWholeLimitEndsTheConnection() throws Exception {
        Rig r = new Rig(15_000, -15_000);
        T.yes(r.silent(), "15 s of nothing with a 15 s limit is a silent server");
        T.eq(0, r.waits.size(), "and nothing more is waited for");
    }

    public static void testALimitLiftedDuringTheWaitKeepsTheConnection() throws Exception {
        Rig r = new Rig(15_000, -15_000, 60_000);
        r.limit = 0; // stepped away: setSilence(0) while the read waits
        T.no(r.silent(), "the old wait running out is not a silent server");
        T.eq(1, r.waits.size(), "it waits on");
        T.eq(0, (int) r.waits.get(0), "for as long as it takes");
    }

    public static void testALongerLimitWaitsOnlyForWhatIsLeft() throws Exception {
        Rig r = new Rig(15_000, -15_000, -75_000);
        r.limit = 90_000;
        T.yes(r.silent(), "silent once the limit in force has passed");
        T.eq(1, r.waits.size(), "after one more wait");
        T.eq(75_000, (int) r.waits.get(0), "of what was left of it");
    }

    public static void testTheLimitCountsFromTheLastByte() throws Exception {
        Rig r = new Rig(15_000, 10_000, -10_000, 1_000);
        T.no(r.silent(), "a byte came");
        T.no(r.silent(), "10 s after it is not yet 15 s of silence");
        T.eq(5_000, (int) r.waits.get(0), "5 s are left");
    }

    public static void testWhatIsLeft() {
        T.eq(0L, SelkiesSocket.QuietRead.left(0, 1_000_000), "no limit: forever");
        T.eq(-1L, SelkiesSocket.QuietRead.left(15_000, 15_000), "the limit has passed");
        T.eq(1L, SelkiesSocket.QuietRead.left(15_000, 14_999), "the rest of it");
    }
}
