package com.yosemite.arcade;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Who came online, quietly: which names in the hangout's list of people are worth a "Sam is online" card
 * (PlayingWatch.people). Plain logic, no Android. The rules, so the card never nags:
 * nothing while the list is still filling after this device entered the room (SETTLE_MS: everyone already there
 * is not news); nobody who was away for less than AWAY_MS (a blip, a restart, a switch of screens); each arrival once.
 */
final class Arrivals {
    static final long SETTLE_MS = 30_000, AWAY_MS = 5 * 60_000;

    private final Map<String, Long> leftAt = new HashMap<>(); // lower-case name -> when it was last seen going
    private Set<String> here = new HashSet<>();
    private long quietUntil = Long.MAX_VALUE; // (no room entered yet: nothing is news)

    /** This device entered the room (or came back to it) at t: the list fills now, and none of it is news. */
    void entered(long t) {
        quietUntil = t + SETTLE_MS;
        for (String n : here) leftAt.put(n, t); // (we were the ones away: whoever is still there was never gone)
        here = new HashSet<>();
    }

    /** The room is left (signed out, another server): nothing is known any more. */
    void forget() {
        here = new HashSet<>();
        leftAt.clear();
        quietUntil = Long.MAX_VALUE;
    }

    /** The list of people as it is at t. Returns the names (as written) that just came online and are worth telling. */
    List<String> arrived(List<String> now, long t) {
        Set<String> next = new HashSet<>();
        List<String> out = new ArrayList<>();
        for (String n : now) {
            if (n == null || n.isEmpty()) continue;
            String k = n.toLowerCase(Locale.ROOT);
            if (!next.add(k) || here.contains(k)) continue;
            Long left = leftAt.get(k);
            boolean back = left != null && t - left < AWAY_MS;
            if (t >= quietUntil && !back) out.add(n);
        }
        for (String k : here) if (!next.contains(k)) leftAt.put(k, t);
        here = next;
        return out;
    }
}
