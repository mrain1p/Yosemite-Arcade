package com.yosemite.arcade;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

/**
 * One person's friends on other servers, as this device keeps them (plain Java; Friends reads and writes it, per
 * server and person). A friend is not a user: no account on either server. Each side holds one profile-only key
 * (RomM scope me.read) on the other's account, and that is all a friendship is:
 * <ul>
 * <li>key: my key on their server. It goes only to their server's own address (RommApi.friend), where it reads their
 *     friends room and proves me to their app. It can delete itself there, which is how I take myself off.</li>
 * <li>dev: the RomM device their key is filed under on MY account (RomM names it for every call made with that key),
 *     which is how my app knows a connection is theirs; token: that key's id there, so I can delete it.</li>
 * </ul>
 * Keys are sign-ins to someone's server: they stay on this device, never in RomM (a friend can read ui_settings).
 * So the list is this device's own. Also here: the people blocked, and what friends see of me.
 * Unit tests: AFriendIsKeptUntilRemovedAndABlockedOneNeverComesBack.
 */
final class FriendBook {

    /** What friends see of me. */
    static final int SEE_PLAYING = 0, SEE_ONLINE = 1, SEE_NOTHING = 2;
    static final String[] SEE_LABELS = {"Online and what I’m playing", "Online only", "Appear offline"};

    static final class Friend {
        /** Their name as their own RomM says it, and their server's address (its origin). */
        String name = "", base = "";
        String key = "";
        /** My key's id on their server (to delete it there), 0 unknown. */
        long mine;
        String dev = "";
        /** Their key's id on my server, 0 unknown. */
        long token;
        long at;

        String handle() { return FriendLinks.handle(name, base); }

        JSONObject json() {
            JSONObject o = new JSONObject();
            try { o.put("name", name).put("base", base).put("key", key).put("mine", mine).put("dev", dev).put("token", token).put("at", at); } catch (Exception ignored) { }
            return o;
        }

        static Friend from(JSONObject o) {
            Friend f = new Friend();
            f.name = o.optString("name");
            f.base = o.optString("base");
            f.key = o.optString("key");
            f.mine = o.optLong("mine");
            f.dev = o.optString("dev");
            f.token = o.optLong("token");
            f.at = o.optLong("at");
            return f.handle() == null || f.name.isEmpty() ? null : f;
        }
    }

    private final List<Friend> friends = new ArrayList<>();
    /** Handles of the people blocked (lower case). */
    private final List<String> blocked = new ArrayList<>();
    /** Handles of people who were friends and were removed (lower case, the newest 50): still theirs alone. */
    private final List<String> former = new ArrayList<>();
    private int see = SEE_ONLINE;

    synchronized List<Friend> all() { return new ArrayList<>(friends); }
    synchronized boolean none() { return friends.isEmpty(); }
    synchronized int see() { return see; }
    synchronized void setSee(int s) { see = s == SEE_PLAYING || s == SEE_NOTHING ? s : SEE_ONLINE; }

    synchronized Friend byHandle(String handle) {
        if (handle == null) return null;
        for (Friend f : friends) if (handle.equalsIgnoreCase(f.handle())) return f;
        return null;
    }

    /** The friend whose key is filed under that device of my account; null: nobody's (a removed friend's key too). */
    synchronized Friend byDev(String dev) {
        if (dev == null || dev.isEmpty()) return null;
        for (Friend f : friends) if (dev.equals(f.dev)) return f;
        return null;
    }

    /** Adds, or replaces the one with the same name on the same server (added again: the old keys are the caller's to delete). */
    synchronized Friend put(Friend n) {
        former.remove(n.handle().toLowerCase(java.util.Locale.ROOT));
        Friend old = byHandle(n.handle());
        if (old != null) friends.remove(old);
        friends.add(n);
        return old;
    }

    synchronized Friend remove(String handle) {
        Friend f = byHandle(handle);
        if (f != null) {
            friends.remove(f);
            String k = f.handle().toLowerCase(java.util.Locale.ROOT);
            former.remove(k);
            former.add(k);
            while (former.size() > 50) former.remove(0);
        }
        return f;
    }

    /**
     * Why someone whose real name is now known (handle: as their own RomM gave it) can't be added: "failed" for one
     * who is blocked, "already" for one on the list (adding again would make new keys and throw the working ones
     * away), "failed" when the RomM device the new key is filed under (dev) is a friend's already (two people must
     * never share one, or one could be taken for the other). null: go on.
     */
    synchronized String whyNot(String handle, String dev) {
        if (isBlocked(handle)) return "failed";
        if (byHandle(handle) != null) return "already";
        if (dev != null && !dev.isEmpty() && byDev(dev) != null) return "failed";
        return null;
    }

    /** Whether the keys under that RomM device may be deleted after an add that didn't finish: never a friend's. */
    synchronized boolean spare(String dev) { return dev != null && !dev.isEmpty() && byDev(dev) == null; }

    /**
     * Whether that name is an outside friend's: on the list now. The name's shape decides nothing (review 2026-12-26):
     * someone on your own server whose RomM name has an @ in it is one of your server's people like any other.
     */
    synchronized boolean isFriend(String name) { return byHandle(name) != null; }

    /**
     * Whether that name belongs to an outside friend, now or before: on the list, blocked, or removed. Only Friends
     * may deliver under such a name. A connection in your own server's hangout that calls itself one is not heard
     * (its name there is whatever its app wrote), so nobody on your server can pose as your friend from elsewhere.
     */
    synchronized boolean claims(String name) {
        if (name == null) return false;
        String k = name.trim().toLowerCase(java.util.Locale.ROOT);
        return byHandle(name.trim()) != null || blocked.contains(k) || former.contains(k);
    }

    /**
     * A friend's server refuses my key (401 or 403). Once is not the end: a proxy in front of it, or a server
     * starting up, says the same. They removed me only when RomM itself said so three times over ten minutes or more.
     */
    static final class Refusals {
        static final int TIMES = 3;
        static final long OVER_MS = 10 * 60_000L;
        private int n;
        private long first;

        /** One answer to a look at their server. True: it is over, take them off the list. */
        boolean gone(int code, String body, long now) {
            if (code == 200) { n = 0; return false; }
            if (code != 401 && code != 403 || !rommSays(body)) return false; // (no answer, a proxy's page: says nothing)
            if (n == 0) first = now;
            n++;
            return n >= TIMES && now - first >= OVER_MS;
        }

        /** RomM's own refusal is a small JSON object with "detail" in it; a proxy's error page is not. */
        static boolean rommSays(String body) {
            String b = body == null ? "" : body.trim();
            return b.startsWith("{") && b.endsWith("}") && b.contains("\"detail\"") && b.length() < 2000;
        }
    }

    /** Ignored for good: off the list, and a new link from them does nothing. */
    synchronized Friend block(String handle) {
        Friend f = remove(handle);
        String k = handle == null ? "" : handle.toLowerCase(java.util.Locale.ROOT);
        if (!k.isEmpty() && !blocked.contains(k)) blocked.add(k);
        return f;
    }

    synchronized void unblock(String handle) {
        if (handle != null) blocked.remove(handle.toLowerCase(java.util.Locale.ROOT));
    }

    synchronized boolean isBlocked(String handle) {
        return handle != null && blocked.contains(handle.toLowerCase(java.util.Locale.ROOT));
    }

    synchronized List<String> blocked() { return new ArrayList<>(blocked); }

    synchronized String json() {
        JSONObject o = new JSONObject();
        try {
            JSONArray a = new JSONArray();
            for (Friend f : friends) a.put(f.json());
            o.put("v", 1).put("see", see).put("friends", a).put("blocked", new JSONArray(blocked)).put("former", new JSONArray(former));
        } catch (Exception ignored) { }
        return o.toString();
    }

    static FriendBook from(String json) {
        FriendBook b = new FriendBook();
        if (json == null || json.isEmpty()) return b;
        try {
            JSONObject o = new JSONObject(json);
            b.setSee(o.optInt("see", SEE_ONLINE));
            JSONArray a = o.optJSONArray("friends");
            for (int i = 0; a != null && i < a.length(); i++) {
                JSONObject x = a.optJSONObject(i);
                Friend f = x == null ? null : Friend.from(x);
                if (f != null && b.byHandle(f.handle()) == null) b.friends.add(f);
            }
            JSONArray fo = o.optJSONArray("former");
            for (int i = 0; fo != null && i < fo.length(); i++) {
                String k = fo.optString(i).toLowerCase(java.util.Locale.ROOT);
                if (!k.isEmpty() && !b.former.contains(k) && b.byHandle(k) == null) b.former.add(k);
            }
            JSONArray bl = o.optJSONArray("blocked");
            for (int i = 0; bl != null && i < bl.length(); i++) {
                String k = bl.optString(i).toLowerCase(java.util.Locale.ROOT);
                if (!k.isEmpty() && !b.blocked.contains(k)) b.blocked.add(k);
            }
        } catch (Exception ignored) { }
        return b;
    }

    // ---- what is said and shown ------------------------------------------------------------------------------

    /** The mark of someone who is not on your server. */
    static final String OTHER = "Other server";

    /**
     * What my app tells a friend about me, by my setting: the app decides what it sends, so "Online only" never
     * sends a game's name and "Appear offline" says off (and my room is not published at all: Friends).
     */
    static JSONObject hello(int see, String game) {
        JSONObject o = new JSONObject();
        try {
            o.put("on", see != SEE_NOTHING);
            if (see == SEE_PLAYING && game != null && !game.isEmpty()) o.put("game", game.length() > 120 ? game.substring(0, 120) : game);
        } catch (Exception ignored) { }
        return o;
    }

    /** What an outside friend is doing, for the quieter line under their name (after the mark, OTHER).
     *  game: what they said they play ("" none). */
    static String line(boolean online, String game) {
        if (!online) return "Offline";
        return game == null || game.isEmpty() ? "Online" : "Playing " + game;
    }
}
