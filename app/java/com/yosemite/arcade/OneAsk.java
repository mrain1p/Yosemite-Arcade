package com.yosemite.arcade;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * One question per key on its way at a time (plain Java; a question that throws is noted through Auth.note): whoever asks while the same question is already on its way
 * gets that answer the moment it lands, instead of asking again. GameCounts: a console's page and the library's count
 * round never ask RomM twice at once for the same console.
 */
final class OneAsk<K> {
    interface Question { int ask(); }
    interface Answer { void got(int n); }
    /** Told what the question or a listener threw (the question then answers -1, and every other listener still hears). */
    interface Failed { void failed(String what, Throwable t); }

    private final Map<K, List<Answer>> waiting = new HashMap<>();
    private final Failed failed;

    OneAsk() { this(null); }

    OneAsk(Failed failed) { this.failed = failed; }

    private void failed(String what, Throwable t) {
        if (failed != null) try { failed.failed(what, t); } catch (Throwable ignored) { } // (the log itself failing)
    }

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
        try { n = q.ask(); } catch (Throwable t) { failed("the question for " + key, t); }
        List<Answer> w;
        synchronized (waiting) { w = waiting.remove(key); }
        for (Answer x : w) {
            try { x.got(n); } catch (Throwable t) { failed("a listener of " + key, t); }
        }
        return true;
    }

    /** True while key is being asked. */
    boolean asking(K key) {
        synchronized (waiting) { return waiting.containsKey(key); }
    }
}
