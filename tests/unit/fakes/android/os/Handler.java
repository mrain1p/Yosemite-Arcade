package android.os;

import java.util.ArrayList;
import java.util.List;

/**
 * Test stand-in: nothing runs by itself. Whatever the app posts (now or "later") waits in one list until a test
 * calls {@link #runPosted()}; {@link #forget()} drops it. Delays are ignored.
 */
public class Handler {
    private static final List<Runnable> POSTED = new ArrayList<>();

    public Handler() { }
    public Handler(Looper looper) { }

    public final boolean post(Runnable r) { synchronized (POSTED) { POSTED.add(r); } return true; }
    public final boolean postDelayed(Runnable r, long ms) { return post(r); }
    public final void removeCallbacks(Runnable r) { synchronized (POSTED) { while (POSTED.remove(r)) { } } }
    public final void removeCallbacksAndMessages(Object token) { }

    /** For tests: runs everything posted so far, in order. */
    public static void runPosted() {
        List<Runnable> now;
        synchronized (POSTED) { now = new ArrayList<>(POSTED); POSTED.clear(); }
        for (Runnable r : now) r.run();
    }

    /** For tests: drops everything posted so far. */
    public static void forget() { synchronized (POSTED) { POSTED.clear(); } }
}
