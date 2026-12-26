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
        Friend old = byHandle(n.handle());
        if (old != null) friends.remove(old);
        friends.add(n);
        return old;
    }

    synchronized Friend remove(String handle) {
        Friend f = byHandle(handle);
        if (f != null) friends.remove(f);
        return f;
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
            o.put("v", 1).put("see", see).put("friends", a).put("blocked", new JSONArray(blocked));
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
