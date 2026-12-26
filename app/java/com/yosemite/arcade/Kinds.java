package com.yosemite.arcade;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Every kind of message Yosemite Arcade devices send each other through the hangout, one row each: how it travels,
 * whether it waits for a screen to show it, and who may send it. Read in one place each: Hangout.incoming (an unknown
 * kind is dropped; a kind that names its host gets the sender as its host), Hangout.deliver (what waits), and
 * Party.message (who may send each party kind). Before this table each receiver decided these by itself, and two
 * forgot the sender rule (review 2026-12-08: anyone could chat in a party; an invite's host came from the message).
 * Architecture rule 11: who sent a message is the connection RomM names, never a name written in it.
 * Plain Java (unit tests: tests/unit/EachMessageKindHasOneRule.java).
 */
final class Kinds {

    private Kinds() { }

    /** Who may send a kind, judged by the receiver. */
    enum Sender {
        /** Anyone on the server with Yosemite Arcade open (what it then does is the receiver's own business). */
        ANYONE,
        /** Someone in the party the message names, which is ours. */
        MEMBER,
        /** The host of the party the message names, which is ours (and, for the host's own checks, its connection). */
        HOST,
        /** Someone asking into our party: it is open, they were invited, or they are already in it. */
        JOINER
    }

    static final class Kind {
        final String name;
        /** Sent to the whole room (RomM names no sender for it, only the connection key it carries). Else privately. */
        final boolean room;
        /** Waits for one of our screens to show it (a card, the inbox) when nothing takes it at once. */
        final boolean keeps;
        final Sender sender;
        /** Its "host" field is always the sender's own name: anything else written there is replaced. */
        final boolean hostIsSender;

        Kind(String name, boolean room, boolean keeps, Sender sender, boolean hostIsSender) {
            this.name = name;
            this.room = room;
            this.keeps = keeps;
            this.sender = sender;
            this.hostIsSender = hostIsSender;
        }
    }

    private static final boolean ROOM = true, PRIVATE = false, KEEPS = true, AT_ONCE = false;
    private static final Map<String, Kind> ALL;

    static {
        Map<String, Kind> k = new LinkedHashMap<>();
        // presence: a beacon, to everyone (the one room kind; its name is still the one RomM lists for that key)
        put(k, "here", ROOM, AT_ONCE, Sender.ANYONE, false);
        // between two people
        put(k, "msg", PRIVATE, KEEPS, Sender.ANYONE, false);
        put(k, "got", PRIVATE, AT_ONCE, Sender.ANYONE, false);         // a msg arrived (its wid): Outbox stops waiting
        put(k, "ask", PRIVATE, KEEPS, Sender.ANYONE, false);           // may I join your game?
        put(k, "answer", PRIVATE, KEEPS, Sender.ANYONE, false);        // yes / no to an ask
        put(k, "invite", PRIVATE, KEEPS, Sender.ANYONE, true);         // into my game: only a game's host invites to it
        // from a friend on another server, by its invite link (never through this server's room: Friends hands it on,
        // from a connection that proved to be that friend). Its host is that friend.
        put(k, "friend-invite", PRIVATE, KEEPS, Sender.ANYONE, true);
        // a game's end, said by its host to each guest (the game screen checks it is its host)
        put(k, "game-over", PRIVATE, AT_ONCE, Sender.ANYONE, false);
        put(k, "game-moved", PRIVATE, AT_ONCE, Sender.ANYONE, false);  // to my own other devices: I went on there
        put(k, "game-ended", PRIVATE, AT_ONCE, Sender.ANYONE, false);
        // parties: listings
        put(k, "party-open", PRIVATE, AT_ONCE, Sender.ANYONE, true);   // "my open party": its host is who says so
        put(k, "party-closed", PRIVATE, AT_ONCE, Sender.ANYONE, false);
        // parties: getting in. Any member may invite (so the named host may be someone else); the host decides at the
        // join, by its invited list, which the inviting member keeps up to date with party-invited.
        put(k, "party-invite", PRIVATE, KEEPS, Sender.ANYONE, false);
        put(k, "party-invited", PRIVATE, AT_ONCE, Sender.MEMBER, false);
        put(k, "party-join", PRIVATE, AT_ONCE, Sender.JOINER, false);
        put(k, "party-refused", PRIVATE, AT_ONCE, Sender.HOST, false); // the host's no to a join
        // parties: inside
        put(k, "party-leave", PRIVATE, AT_ONCE, Sender.MEMBER, false);
        put(k, "party-suggest", PRIVATE, AT_ONCE, Sender.MEMBER, false);
        put(k, "party-ready", PRIVATE, AT_ONCE, Sender.MEMBER, false);
        put(k, "party-phones", PRIVATE, AT_ONCE, Sender.MEMBER, false);
        put(k, "party-chat", PRIVATE, AT_ONCE, Sender.MEMBER, false);
        put(k, "party-call", PRIVATE, AT_ONCE, Sender.MEMBER, false);
        put(k, "party-state", PRIVATE, AT_ONCE, Sender.HOST, false);
        put(k, "party-end", PRIVATE, AT_ONCE, Sender.HOST, false);
        ALL = Collections.unmodifiableMap(k);
    }

    private static void put(Map<String, Kind> k, String name, boolean room, boolean keeps, Sender sender, boolean hostIsSender) {
        k.put(name, new Kind(name, room, keeps, sender, hostIsSender));
    }

    /** The row for a kind; null: not one of ours (dropped on arrival). */
    static Kind of(String type) { return type == null ? null : ALL.get(type); }

    static Map<String, Kind> all() { return ALL; }

    /** May it come through the room (else only privately, where RomM names the sending connection)? */
    static boolean room(String type) {
        Kind k = of(type);
        return k != null && k.room;
    }

    /** Does it wait for a screen when nothing takes it at once? */
    static boolean keeps(String type) {
        Kind k = of(type);
        return k != null && k.keeps;
    }

    /**
     * Party.message's one gate, for a message about our own party: may this sender send this kind?
     * member: the sender is in our party. isHost: the sender is our party's host (and we are not). mayJoin: our party
     * is open to them (open, or they were invited); only asked for a join.
     */
    static boolean partySenderOk(String type, boolean member, boolean isHost, boolean mayJoin) {
        Kind k = of(type);
        if (k == null) return false;
        switch (k.sender) {
            case MEMBER: return member;
            case HOST: return isHost;
            case JOINER: return member || mayJoin;
            default: return true;
        }
    }
}
