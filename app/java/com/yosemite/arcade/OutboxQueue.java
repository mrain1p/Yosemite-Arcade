package com.yosemite.arcade;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * The rules of messages that wait (Outbox), on a plain list (no Android: the unit tests read them on the PC).
 * Oldest first; at most 20 per person; a day at most, as long as Play together's inbox keeps a message (a TV shows
 * one that waited as a new message, with no time on it, so it must not be days old).
 */
final class OutboxQueue {

    private OutboxQueue() { }

    static final int PER_PERSON = 20;
    static final long KEEP_MS = 24 * 3600_000L;

    static final class Item {
        String to = "", text = "", wid = "";
        long wrote;
    }

    /** Adds one at the end. Returns the ones that fell off (that person had 20 waiting already: the oldest go). */
    static List<Item> add(List<Item> q, Item i) {
        List<Item> dropped = new ArrayList<>();
        int n = 0;
        for (Item o : q) if (o.to.equalsIgnoreCase(i.to)) n++;
        for (Iterator<Item> it = q.iterator(); n >= PER_PERSON && it.hasNext(); ) {
            Item o = it.next();
            if (o.to.equalsIgnoreCase(i.to)) { it.remove(); dropped.add(o); n--; }
        }
        q.add(i);
        return dropped;
    }

    /** Takes out and returns the ones too old to go. */
    static List<Item> expire(List<Item> q, long now) {
        List<Item> out = new ArrayList<>();
        for (Iterator<Item> it = q.iterator(); it.hasNext(); ) {
            Item o = it.next();
            if (now - o.wrote > KEEP_MS) { it.remove(); out.add(o); }
        }
        return out;
    }

    /** The next one for that person (the oldest), or null. */
    static Item next(List<Item> q, String to) {
        for (Item o : q) if (o.to.equalsIgnoreCase(to)) return o;
        return null;
    }

    /** That one went: it never goes again. False when it wasn't there. */
    static boolean done(List<Item> q, String wid) {
        for (Iterator<Item> it = q.iterator(); it.hasNext(); ) if (it.next().wid.equals(wid)) { it.remove(); return true; }
        return false;
    }

    /** The people something waits for, each once (lower-case key -> the name as written). */
    static Map<String, String> recipients(List<Item> q) {
        Map<String, String> out = new LinkedHashMap<>();
        for (Item o : q) {
            String k = o.to.toLowerCase(Locale.ROOT);
            if (!out.containsKey(k)) out.put(k, o.to);
        }
        return out;
    }

    /** It may go now: we are in the hangout, one of their connections is there and says so, and their Yosemite
     *  Arcade is new enough for a message to one person. */
    static boolean canDeliver(boolean inHangout, boolean theyAreThere, boolean tooOld) {
        return inHangout && theyAreThere && !tooOld;
    }
}
