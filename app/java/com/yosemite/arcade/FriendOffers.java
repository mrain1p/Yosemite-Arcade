package com.yosemite.arcade;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

/**
 * The one-time secrets behind "Add friend" links, on the device that made them: each works once and for ten minutes.
 * The secret itself never travels after the link: both apps prove they hold it with a keyed hash (mac) over what they
 * send, so someone else sitting in the room learns nothing they could add themselves with, and the answer to "are you
 * the one who made this link?" (owner) can only come from the device that did.
 * Plain Java (unit tests: AFriendLinkWorksOnceAndForTenMinutes).
 */
final class FriendOffers {

    /** How long a link works. */
    static final long LIFE_MS = 10 * 60_000L;
    /** Links alive at a time on one device ("Send a new link" a few times over): the oldest goes. */
    static final int MOST = 5;

    enum Check {
        OK,
        /** Older than LIFE_MS. */
        EXPIRED,
        /** Someone already added themselves with it. */
        USED,
        /** Not one of this device's (never made here, or long gone). */
        UNKNOWN,
        /** One of ours, but what came with it was not signed with its secret. */
        FORGED
    }

    static final class Offer {
        final String secret, id;
        final long madeAt;
        boolean used;
        /** Who used it (their connection), the friend it made ("" none yet, or none), and whether they gave up since. */
        String asker = "", made = "";
        boolean left;

        Offer(String secret, long madeAt) {
            this.secret = secret;
            this.id = FriendOffers.id(secret);
            this.madeAt = madeAt;
        }

        long expires() { return madeAt + LIFE_MS; }
    }

    private final List<Offer> offers = new ArrayList<>();

    /** A new link's secret, made now. Run-out ones go, and the oldest when there are too many. */
    synchronized Offer make(String secret, long now) {
        tidy(now);
        while (offers.size() >= MOST) offers.remove(0);
        Offer o = new Offer(secret, now);
        offers.add(o);
        return o;
    }

    /** One still to be used and not run out? (the room stays open for it) */
    synchronized boolean any(long now) {
        for (Offer o : offers) if (!o.used && now < o.expires()) return true;
        return false;
    }

    /** The offer with that public id (used or run out too, so the answer can say which); null: not one of ours. */
    synchronized Offer byId(String id) {
        if (id == null) return null;
        for (Offer o : offers) if (o.id.equals(id)) return o;
        return null;
    }

    /** What an ask about that offer gets, now. */
    synchronized Check check(String id, long now) {
        Offer o = byId(id);
        if (o == null) return Check.UNKNOWN;
        if (o.used) return Check.USED;
        return now >= o.expires() ? Check.EXPIRED : Check.OK;
    }

    /**
     * Someone adds themselves with that offer: their name, their server and the pairing code they made there, signed
     * with the secret. OK uses the offer up, at once and for good: whatever happens next, the link is spent.
     */
    synchronized Check take(String id, String mac, String name, String base, String code, String asker, String owner, long now) {
        Check c = check(id, now);
        if (c != Check.OK) return c;
        Offer o = byId(id);
        if (asker == null || asker.isEmpty() || owner == null || owner.isEmpty()) return Check.FORGED;
        if (!same(mac, mac(o.secret, addWords(name, base, code, asker, owner)))) return Check.FORGED;
        o.used = true;
        o.asker = asker;
        return Check.OK;
    }

    /**
     * The one who used that offer gives up (their side timed out, was closed, or found it can't keep me): signed with
     * the secret, from the same connection that sent the add. The offer, so what it made can be undone; null: not theirs
     * to say. It stays used: the link is spent either way.
     */
    synchronized Offer left(String id, String mac, String asker, String owner) {
        Offer o = byId(id);
        if (o == null || !o.used || o.left || asker == null || asker.isEmpty() || !asker.equals(o.asker)) return null;
        if (!same(mac, mac(o.secret, leftWords(id, asker, owner)))) return null;
        o.left = true;
        return o;
    }

    /** Takes a link back before anyone used it (the Add friend screen made a new one, or was closed). */
    synchronized void drop(String id) {
        for (Iterator<Offer> it = offers.iterator(); it.hasNext(); ) if (it.next().id.equals(id)) it.remove();
    }

    private void tidy(long now) {
        // kept an hour past their end, so a late try still hears "expired" or "already used", not silence
        for (Iterator<Offer> it = offers.iterator(); it.hasNext(); ) if (now - it.next().expires() > 60 * 60_000L) it.remove();
    }

    // ---- the proofs, the same on both sides ------------------------------------------------------------------

    /** The public name of a secret: said in the room so the maker knows which link is meant. */
    static String id(String secret) { return mac(secret, "id").substring(0, 12); }

    // Every signature names the two connections it passes between (asker: the one who opened the link; owner: its
    // maker), as RomM itself names them. So a third connection in the room that hands an ask or an answer on gets
    // words signed for someone else: it can't sit in the middle of an add (review 2026-12-26).

    /** What the link's maker answers to "are you the one?" (nonce: the asker's random word). */
    static String ownerWords(String nonce, String asker, String owner) { return "owner|" + nonce + "|" + asker + "|" + owner; }

    /** What the one who adds themselves signs. */
    static String addWords(String name, String base, String code, String asker, String owner) {
        return "add|" + name + "|" + base + "|" + code + "|" + asker + "|" + owner;
    }

    /** What the link's maker signs when it answers with its own pairing code. */
    static String leftWords(String offer, String asker, String owner) { return "left|" + offer + "|" + asker + "|" + owner; }

    static String addedWords(String name, String code, String asker, String owner) { return "added|" + name + "|" + code + "|" + asker + "|" + owner; }

    /** HMAC-SHA256 of words under the secret, in hex. "" when it can't be made (never equal to a real one: same). */
    static String mac(String secret, String words) {
        try {
            javax.crypto.Mac m = javax.crypto.Mac.getInstance("HmacSHA256");
            m.init(new javax.crypto.spec.SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            StringBuilder sb = new StringBuilder();
            for (byte b : m.doFinal(words.getBytes(StandardCharsets.UTF_8))) sb.append(String.format("%02x", b & 0xff));
            return sb.toString();
        } catch (Exception e) {
            return "";
        }
    }

    /** Two proofs are the same one (never true for an empty one), compared in the same time whatever differs. */
    static boolean same(String a, String b) {
        if (a == null || b == null || a.isEmpty() || a.length() != b.length()) return false;
        int d = 0;
        for (int i = 0; i < a.length(); i++) d |= a.charAt(i) ^ b.charAt(i);
        return d == 0;
    }

    // ---- words -----------------------------------------------------------------------------------------------

    /** "Works for 9 more minutes" / "Works for 40 more seconds" / "This link has run out": under the code and the Share button. */
    static String left(long expires, long now) {
        long ms = expires - now;
        if (ms <= 0) return "This link has run out";
        if (ms >= 60_000L) { long m = (ms + 59_999L) / 60_000L; return "Works once, for " + m + " more minute" + (m == 1 ? "" : "s"); }
        long s = Math.max(1, ms / 1000);
        return "Works once, for " + s + " more second" + (s == 1 ? "" : "s");
    }

    /** What the one who opened a link that didn't work is told. name: who sent it. */
    static String refusedWords(String why, String name) {
        String who = name == null || name.isEmpty() ? "your friend" : name;
        if ("used".equals(why)) return "This link was already used. Ask " + who + " for a new one.";
        if ("expired".equals(why)) return "This link has expired. Ask " + who + " for a new one.";
        return "That didn't work. Ask " + who + " for a new link.";
    }

    /** The word a Check travels as. */
    static String why(Check c) {
        return c == Check.USED ? "used" : c == Check.EXPIRED || c == Check.UNKNOWN ? "expired" : "failed";
    }
}
