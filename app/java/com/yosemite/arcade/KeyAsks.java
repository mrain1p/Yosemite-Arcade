package com.yosemite.arcade;

import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;

/**
 * Asking a friend's camera for a full picture (RoomLink.wantKey), at most once a second per person: a tile waiting
 * for its first picture asks on every frame it can't use, and a full picture is the largest one, sent to the whole
 * room. Plain Java.
 */
final class KeyAsks {
    static final long GAP_MS = 1000;

    private final Map<String, Long> last = new HashMap<>();

    /** True when this person may be asked now (and counts it as asked). Any thread. */
    synchronized boolean ask(String id, long now) {
        Long t = last.get(id);
        if (t != null && now - t < GAP_MS) return false;
        last.put(id, now);
        if (last.size() > 32) { // people come and go: forget the ones not asked for a while
            for (Iterator<Long> it = last.values().iterator(); it.hasNext(); ) if (now - it.next() >= GAP_MS) it.remove();
        }
        return true;
    }
}
