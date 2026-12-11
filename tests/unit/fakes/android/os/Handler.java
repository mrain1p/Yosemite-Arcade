package android.os;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

/**
 * Test stand-in: nothing runs by itself. Whatever the app posts (now or "later") waits in one list until a test
 * calls {@link #runPosted()} (everything) or {@link #runMine()} (only what this handler was given: a screen's main
 * thread apart from its work thread); {@link #forget()} drops it. Delays are ignored.
 */
public class Handler {
    private static final List<Object[]> POSTED = new ArrayList<>(); // {handler, runnable}

    public Handler() { }
    public Handler(Looper looper) { }

    public final boolean post(Runnable r) { synchronized (POSTED) { POSTED.add(new Object[]{this, r}); } return true; }
    public final boolean postDelayed(Runnable r, long ms) { return post(r); }
    public final void removeCallbacks(Runnable r) {
        synchronized (POSTED) { for (Iterator<Object[]> i = POSTED.iterator(); i.hasNext(); ) if (i.next()[1] == r) i.remove(); }
    }
    public final void removeCallbacksAndMessages(Object token) { }

    /** For tests: runs everything posted so far, in order. */
    public static void runPosted() {
        List<Object[]> now;
        synchronized (POSTED) { now = new ArrayList<>(POSTED); POSTED.clear(); }
        for (Object[] p : now) ((Runnable) p[1]).run();
    }

    /** For tests: runs what was posted to this handler so far, in order; the rest keeps waiting. */
    public final void runMine() {
        List<Runnable> now = new ArrayList<>();
        synchronized (POSTED) {
            for (Iterator<Object[]> i = POSTED.iterator(); i.hasNext(); ) {
                Object[] p = i.next();
                if (p[0] == this) { now.add((Runnable) p[1]); i.remove(); }
            }
        }
        for (Runnable r : now) r.run();
    }

    /** For tests: how many runnables wait for this handler. */
    public final int waiting() {
        int n = 0;
        synchronized (POSTED) { for (Object[] p : POSTED) if (p[0] == this) n++; }
        return n;
    }

    /** For tests: drops everything posted so far. */
    public static void forget() { synchronized (POSTED) { POSTED.clear(); } }
}
