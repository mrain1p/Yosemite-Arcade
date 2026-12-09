package com.yosemite.arcade;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * One question per key on its way at a time (plain Java): whoever asks while the same question is already on its way
 * gets that answer the moment it lands, instead of asking again. GameCounts: a console's page and the library's count
 * round never ask RomM twice at once for the same console.
 */
final class OneAsk<K> {
    interface Question { int ask(); }
    interface Answer { void got(int n); }
    /** Told when a question or an answer threw: a mistake in the caller's code, which would otherwise vanish here. */
    interface Threw { void threw(Throwable t); }

    private final Map<K, List<Answer>> waiting = new HashMap<>();
    private final Threw threw;

    OneAsk() { this(null); }

    OneAsk(Threw threw) { this.threw = threw; }

    /**
     * Asks q on this thread (blocking) and answers a, and everyone who came meanwhile, with what it said (-1 when it
     * failed). When the same key is already being asked, returns at once: a is answered on that asker's thread.
     * True: this call asked.
     */
    boolean ask(K key, Question q, Answer a) {
        synchronized (waiting) {
            List<Answer> w = waiting.get(key);
            if (w != null) { w.add(a); return false; }
            w = new ArrayList<>();
            w.add(a);
            waiting.put(key, w);
        }
        int n = -1;
        try { n = q.ask(); } catch (Throwable t) { tell(t); }
        List<Answer> w;
        synchronized (waiting) { w = waiting.remove(key); }
        for (Answer x : w) {
            try { x.got(n); } catch (Throwable t) { tell(t); }
        }
        return true;
    }

    private void tell(Throwable t) {
        if (threw != null) try { threw.threw(t); } catch (Throwable ignored) { }
    }

    /** True while key is being asked. */
    boolean asking(K key) {
        synchronized (waiting) { return waiting.containsKey(key); }
    }
}
