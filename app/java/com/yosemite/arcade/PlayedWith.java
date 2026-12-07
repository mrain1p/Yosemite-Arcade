package com.yosemite.arcade;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Locale;

/**
 * The card at the end of a game other People were in (plain Java): who you played with and what it offers.
 * A guest sees it when the game it joined is over ("Sam ended the game", or "The game has ended" when only the
 * server said so), the host after Save and quit or Quit without
 * saving. Back is always there, first and focused (the primary only when it is alone); "Stay together" (a party with
 * them) unless you are in a party with all of them already, or "Join the party" instead for someone in a party's game
 * who isn't in that party; "Message Sam" for one person, "Message the group" for more. Someone in the party whose game
 * it was gets no card: everyone goes back to the party screen together. Only People (on this server, on Yosemite
 * Arcade now) are named or offered; a friend from another server is not.
 */
final class PlayedWith {

    private PlayedWith() { }

    /** What the party button does: none, "Stay together", "Join the party". */
    static final int NO_PARTY = 0, STAY = 1, JOIN = 2;
    /** How "Stay together" gets everyone into one party. */
    static final int INVITE_TO_MINE = 1, JOIN_HOSTS = 2, NEW_PARTY = 3;

    static final class Card {
        final String title, line;     // line: "Played with Sam and Alex" under a guest's title, or null
        final List<String> people;    // the People it offers a party or a message with
        final int party;              // NO_PARTY, STAY, JOIN
        final String message;         // "Message Sam", "Message the group", or null

        Card(String title, String line, List<String> people, int party, String message) {
            this.title = title;
            this.line = line;
            this.people = people;
            this.party = party;
            this.message = message;
        }

        String partyLabel() { return party == JOIN ? "Join the party" : party == STAY ? "Stay together" : null; }

        /** Back is the card's one button: then it is the primary. */
        boolean backAlone() { return party == NO_PARTY && message == null; }
    }

    /** Is this name one of the People (someone on this server with Yosemite Arcade open now, not hidden)? */
    interface IsPerson { boolean is(String name); }

    /** The People among these names, each once (as first written), never me. */
    static List<String> people(Collection<String> names, String me, IsPerson person) {
        List<String> out = new ArrayList<>();
        if (names == null) return out;
        for (String n : names) {
            if (n == null || n.trim().isEmpty() || n.equalsIgnoreCase(me) || has(out, n)) continue;
            if (person == null || person.is(n)) out.add(n);
        }
        return out;
    }

    /**
     * Who played with this device, from what the room said over the game: everyone it saw hold a player seat
     * (publicId -> name, as first seen), never a phone it ever said was by this device's own TV (it plays here, even
     * when it said so only after it took its seat), each name once.
     */
    static List<String> seated(java.util.Map<String, String> met, Collection<String> byTv) {
        List<String> out = new ArrayList<>();
        if (met == null) return out;
        for (java.util.Map.Entry<String, String> e : met.entrySet()) {
            if (byTv != null && byTv.contains(e.getKey())) continue;
            String n = e.getValue();
            if (n != null && !has(out, n)) out.add(n);
        }
        return out;
    }

    /**
     * The card, or null for none.
     * guest: I joined someone else's game and it is over (host: their name; hostSaid: their app said it ended it, see
     * {@link #ended}); else I hosted it and quit it.
     * partyMember: I'm in the party whose game it was (everyone meets in the party screen again: no card).
     * people: the People who played (a guest's list has the host in it). myParty: the members of the party I'm in
     * (empty: none). hostPartyGame / hostPartyKnown: a guest heard from the host that the game was its party's, and
     * which party that is. gotIn: the game's picture showed here (a guest whose join was still loading played with
     * nobody: no card, just the toast).
     */
    static Card decide(boolean guest, String host, boolean hostSaid, boolean partyMember, List<String> people, List<String> myParty,
                       boolean hostPartyGame, boolean hostPartyKnown, boolean gotIn) {
        if (partyMember || !gotIn) return null;
        if (people == null) people = new ArrayList<>();
        if (!guest && people.isEmpty()) return null; // played alone (or only with friends from elsewhere): nothing to offer
        String title = guest ? ended(host, hostSaid) : "Played with " + names(people);
        String line = guest && !people.isEmpty() ? "Played with " + names(people) : null;
        int party = NO_PARTY;
        if (!people.isEmpty() && !allIn(myParty, people)) party = guest && hostPartyGame && hostPartyKnown ? JOIN : STAY;
        String message = people.isEmpty() ? null : people.size() == 1 ? "Message " + people.get(0) : "Message the group";
        return new Card(title, line, people, party, message);
    }

    /**
     * What a guest is told when the game it joined is over. "<host> ended the game" only when the host's app said so
     * (its word in the room, FRAME_END, or in the hangout, "game-over"); when only the server says the game is over
     * (the room's session_ended, RomM's list and the seat after a drop: the server or an admin ended it, the host's
     * app went away without a word) it is "The game has ended": nobody is named for what they may not have done.
     */
    static String ended(String host, boolean hostSaid) {
        if (!hostSaid) return "The game has ended";
        return host == null || host.trim().isEmpty() ? "The host ended the game" : host + " ended the game";
    }

    /**
     * Did the host end it? Only its app's word says so (fromHost), and not when that word itself says RomM had ended
     * the host's game first (serverFirst: the host's app only passes on the server's end, "server" in its word).
     */
    static boolean hostEnded(boolean fromHost, boolean serverFirst) {
        return fromHost && !serverFirst;
    }

    /**
     * "Stay together": already in a party, the others are invited into it (nobody leaves a party for it); else the
     * host's party, when the host said it has one; else a new party of mine with everyone invited.
     */
    static int stayHow(boolean inParty, boolean hostPartyKnown) {
        return inParty ? INVITE_TO_MINE : hostPartyKnown ? JOIN_HOSTS : NEW_PARTY;
    }

    /**
     * "Stay together" about to make a new party: a party invite already waiting from one of the people who played
     * (they pressed it first, so both pressing it never makes two parties) is the one to join instead. The waiting
     * messages' kinds and senders, oldest first: the index of the invite to take (the host's first, else the oldest),
     * or -1 for none. host: a guest's host, else null.
     */
    static int inviteToTake(List<String> types, List<String> froms, List<String> people, String host) {
        int pick = -1;
        for (int i = 0; i < types.size() && i < froms.size(); i++) {
            String from = froms.get(i);
            if (!"party-invite".equals(types.get(i)) || from == null || people == null || !has(people, from)) continue;
            if (host != null && from.equalsIgnoreCase(host)) return i;
            if (pick < 0) pick = i;
        }
        return pick;
    }

    /** "Sam", "Sam and Alex", "Sam, Alex and Jo", "Sam, Alex and 3 others". */
    static String names(List<String> n) {
        if (n == null || n.isEmpty()) return "";
        if (n.size() == 1) return n.get(0);
        if (n.size() <= 3) {
            StringBuilder b = new StringBuilder();
            for (int i = 0; i < n.size() - 1; i++) b.append(i > 0 ? ", " : "").append(n.get(i));
            return b.append(" and ").append(n.get(n.size() - 1)).toString();
        }
        return n.get(0) + ", " + n.get(1) + " and " + (n.size() - 2) + " others";
    }

    private static boolean allIn(List<String> party, List<String> people) {
        if (party == null || party.isEmpty()) return false;
        for (String p : people) if (!has(party, p)) return false;
        return true;
    }

    private static boolean has(List<String> l, String n) {
        String k = n.toLowerCase(Locale.ROOT);
        for (String s : l) if (s != null && s.toLowerCase(Locale.ROOT).equals(k)) return true;
        return false;
    }
}
