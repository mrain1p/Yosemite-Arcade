package com.yosemite.arcade;

/**
 * Who is told about a change: any number of listeners, each added and removed by identity (the same one added twice
 * is told once; removing one that isn't there does nothing), told in the order they were added. Safe from any thread
 * and while it is being changed: a telling goes through the list as it was when the telling began, so a listener that
 * removes itself (or adds another) while being told changes only the next telling.
 *
 * A screen adds its listener when it comes up and removes the same object when it goes, so a screen that goes late
 * never takes away the next one's (a single slot cleared with "= null" did). Keep the listener in a field: a method
 * reference ({@code this::changed}) is a new object each time it is written, and could never be removed.
 * Plain Java (the unit tests use it).
 */
final class Listeners<T> {

    /** What each listener is told. */
    interface Tell<T> { void to(T listener); }

    private static final Object[] NONE = new Object[0];
    private volatile Object[] all = NONE;

    /** l is told from now on (again: nothing changes). */
    synchronized void add(T l) {
        if (l == null) return;
        Object[] was = all;
        for (Object o : was) if (o == l) return;
        Object[] now = new Object[was.length + 1];
        System.arraycopy(was, 0, now, 0, was.length);
        now[was.length] = l;
        all = now;
    }

    /** l is no longer told (only that very object: never one that another screen added). */
    synchronized void remove(T l) {
        Object[] was = all;
        for (int i = 0; i < was.length; i++) {
            if (was[i] != l) continue;
            if (was.length == 1) { all = NONE; return; }
            Object[] now = new Object[was.length - 1];
            System.arraycopy(was, 0, now, 0, i);
            System.arraycopy(was, i + 1, now, i, was.length - i - 1);
            all = now;
            return;
        }
    }

    /** Whether anyone listens now. */
    boolean any() { return all.length > 0; }

    /** Whether l listens now. */
    boolean has(T l) {
        for (Object o : all) if (o == l) return true;
        return false;
    }

    /** Tells each listener there is now, in the order they were added, on this thread. */
    @SuppressWarnings("unchecked")
    void each(Tell<T> tell) {
        for (Object o : all) tell.to((T) o);
    }

    /** Runs every Runnable listener, on this thread. */
    static void run(Listeners<Runnable> l) {
        for (Object o : l.all) ((Runnable) o).run();
    }
}
