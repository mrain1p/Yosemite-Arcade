package android.os;

/** Test stand-in: the PC's own clock, or the time a test set with {@link #set} (so "80 ms later" is exact). */
public final class SystemClock {
    private static volatile long fixed = -1;
    private SystemClock() { }
    public static long uptimeMillis() { return fixed >= 0 ? fixed : System.nanoTime() / 1_000_000L; }
    public static long elapsedRealtime() { return uptimeMillis(); }

    /** For tests: the clock stands at `ms` from now on; -1 = the real clock again. */
    public static void set(long ms) { fixed = ms; }
}
