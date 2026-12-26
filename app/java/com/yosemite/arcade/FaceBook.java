package com.yosemite.arcade;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/**
 * Who has which profile picture on one server, as told so far (plain Java; Faces keeps one and shows the pictures).
 * A person is known by name, as every face in the app is drawn for a name; RomM's names are one per account whatever
 * their case.
 *
 * Two facts make it simple. RomM can replace an account's picture but never take it away, so "has one" is never
 * unlearnt. And RomM has no mark that changes with the picture (an account's updated_at moves with every request it
 * makes), so the mark is the app's own: when a device saves a picture it says the time (the stamp), the later stamp
 * wins, and a source with none (stamp 0: RomM itself, a device that saved nothing) leaves a known one as it is.
 */
final class FaceBook {

    /** One person's picture as last told. */
    static final class Entry {
        final String base;
        final int uid;
        final boolean has;
        /** When a device of theirs last saved one (ms); 0: not told. */
        final long stamp;

        Entry(String base, int uid, boolean has, long stamp) {
            this.base = base;
            this.uid = uid;
            this.has = has;
            this.stamp = stamp;
        }

        /** RomM's address of the picture, without the server. */
        String path() { return "/api/users/" + uid + "/avatar"; }

        /** One picture: the account and its stamp. */
        String key() { return uid + "|" + stamp; }
    }

    private final Map<String, Entry> byName = new HashMap<>();

    /** Takes what a source says about one account; true when that changes what is to be shown for the name. */
    synchronized boolean learn(String base, String name, int uid, boolean has, long stamp) {
        if (base == null || name == null || name.trim().isEmpty() || uid <= 0) return false;
        String n = name.trim().toLowerCase(Locale.ROOT);
        Entry was = byName.get(n);
        if (!has) stamp = 0;
        if (was != null && was.uid == uid && was.base.equals(base)) {
            has |= was.has;
            stamp = Math.max(stamp, was.stamp);
            if (has == was.has && stamp == was.stamp) return false;
        }
        byName.put(n, new Entry(base, uid, has, stamp));
        return true;
    }

    /** What is known for a name; null: nothing yet. */
    synchronized Entry of(String name) {
        return name == null ? null : byName.get(name.trim().toLowerCase(Locale.ROOT));
    }
}
