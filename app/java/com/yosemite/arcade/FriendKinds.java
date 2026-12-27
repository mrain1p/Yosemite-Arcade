package com.yosemite.arcade;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Every kind of message two friends' apps send each other in a friends room (Friends), one row each: who may send
 * it. A friends room is one person's own: its owner sits in it, and each friend who is on joins it. Nothing in it is
 * ever sent to the whole room: every message goes to one connection (RomM's webrtc-signal), where RomM names the
 * connection it came from, and a message counts under the friend that connection proved to be, never a name
 * written in it (architecture rule 11). A kind not here is dropped.
 * Plain Java (unit tests: EachFriendMessageKindHasOneRule).
 */
final class FriendKinds {

    private FriendKinds() { }

    /** The mark every message of ours carries, so a call signal or another app's message is never read as one. */
    static final String MARK = "arcadeFriend";

    /** Who may send a kind, judged by the receiver. */
    enum Sender {
        /** Any connection in my own room, proved or not: the first words of someone who wants in. */
        NEWCOMER,
        /** The owner's connection of a room I joined (the connection its owner published, or proved with a link's secret). */
        OWNER,
        /** A friend: in my own room a connection that proved its key, in a friend's room its owner. */
        FRIEND
    }

    private static final Map<String, Sender> ALL;

    static {
        Map<String, Sender> k = new LinkedHashMap<>();
        // adding, with a link's secret (FriendOffers)
        k.put("ask", Sender.NEWCOMER);    // are you the one who made this link? {offer, n}
        k.put("owner", Sender.OWNER);     // yes: {offer, proof} or no: {offer, why}
        k.put("add", Sender.NEWCOMER);    // add me: {offer, name, base, code, mac}
        k.put("added", Sender.OWNER);     // done, here is mine: {offer, name, code, mac}
        k.put("refused", Sender.OWNER);   // not added: {offer, why}
        k.put("left", Sender.NEWCOMER);   // I gave up on the add I sent: {offer, mac}. Whatever you made of it goes
        // proving who a connection is
        k.put("key", Sender.NEWCOMER);    // the key you gave me on your server: {key}
        k.put("nokey", Sender.OWNER);     // that key is none of my friends' (you were removed)
        // between friends
        k.put("hello", Sender.FRIEND);    // {on, game?}: what my setting lets you see
        k.put("msg", Sender.FRIEND);      // {text, wid?, ack?, wrote?}
        k.put("got", Sender.FRIEND);      // {wid}: that message arrived
        k.put("invite", Sender.FRIEND);   // {link, game, console?}: into my game, by its invite link
        k.put("removed", Sender.FRIEND);  // you are off my list (and I am off yours)
        ALL = Collections.unmodifiableMap(k);
    }

    static Map<String, Sender> all() { return ALL; }

    /** Who may send it; null: not one of ours. */
    static Sender of(String type) { return type == null ? null : ALL.get(type); }

    /**
     * The one gate for a message that arrived in a friends room.
     * mine: the room is my own. owner: it came from the connection that is the room's owner (never true in my own
     * room: I am its owner). proved: the connection proved to be a friend of mine (in my room: by its key; in a
     * friend's room that is its owner, once I know it).
     */
    static boolean takes(String type, boolean mine, boolean owner, boolean proved) {
        Sender s = of(type);
        if (s == null) return false;
        switch (s) {
            case NEWCOMER: return mine;
            case OWNER: return !mine && owner;
            default: return mine ? proved : owner && proved;
        }
    }

    /** The kinds the rest of the app sends to a friend as it does to someone on its own server (Hangout.send). */
    static boolean carries(String hangoutKind) {
        return "msg".equals(hangoutKind) || "got".equals(hangoutKind) || FRIEND_INVITE.equals(hangoutKind);
    }

    /** A game invite from an outside friend as the rest of the app hears it (Kinds): it carries a link, not a game of
     *  this server. */
    static final String FRIEND_INVITE = "friend-invite";
}
