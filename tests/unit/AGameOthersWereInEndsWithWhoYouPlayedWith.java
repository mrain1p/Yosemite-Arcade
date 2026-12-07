package com.yosemite.arcade;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Michael (2026-12-07): "the game close should have an option to message or invite to party". When a game other
 * People were in ends, a short card says who you played with and offers Back (first), a party with them and a
 * message. A guest sees it after "<host> ended the game", the host after Save and quit / Quit without saving. In the
 * party's own game nobody in that party gets one (everyone goes back to the party screen together); a guest who isn't
 * in that party is offered "Join the party" instead. Which card, and which buttons, for each kind of player.
 */
public class AGameOthersWereInEndsWithWhoYouPlayedWith {

    private static List<String> l(String... s) { return new ArrayList<>(Arrays.asList(s)); }

    private static final List<String> NO_PARTY = l();

    public static void testSomeoneInThePartysGameGetsNoCard() {
        T.eq(null, PlayedWith.decide(false, null, true, true, l("Sam", "Alex"), l("Michael", "Sam", "Alex"), false, false, true),
                "the party's host: everyone goes back to the party screen together");
        T.eq(null, PlayedWith.decide(true, "Michael", true, true, l("Michael", "Alex"), l("Michael", "Sam", "Alex"), true, true, true),
                "a member who joined the party's game: back to the party, no card");
    }

    public static void testAHostWhoPlayedAloneGetsNoCard() {
        T.eq(null, PlayedWith.decide(false, null, true, false, l(), NO_PARTY, false, false, true), "nobody else was in it");
    }

    public static void testAHostWithGuestsIsOfferedAPartyAndAMessage() {
        PlayedWith.Card c = PlayedWith.decide(false, null, true, false, l("Sam", "Alex"), NO_PARTY, false, false, true);
        T.eq("Played with Sam and Alex", c.title, "the host's card names who played");
        T.eq(null, c.line, "no second line");
        T.eq("Stay together", c.partyLabel(), "a party of mine with them");
        T.eq("Message the group", c.message, "two people: the group");
        T.no(c.backAlone(), "Back is there, but not the only button");
    }

    public static void testOnePersonIsMessagedByName() {
        PlayedWith.Card c = PlayedWith.decide(false, null, true, false, l("Sam"), NO_PARTY, false, false, true);
        T.eq("Message Sam", c.message, "one person: their name");
    }

    public static void testNoPartyButtonWhenAlreadyInAPartyWithAllOfThem() {
        PlayedWith.Card c = PlayedWith.decide(false, null, true, false, l("sam", "Alex"), l("Michael", "Sam", "Alex"), false, false, true);
        T.eq(PlayedWith.NO_PARTY, c.party, "already together (names compared without case)");
        T.eq("Message the group", c.message, "a message still");
        PlayedWith.Card some = PlayedWith.decide(false, null, true, false, l("Sam", "Jo"), l("Michael", "Sam"), false, false, true);
        T.eq(PlayedWith.STAY, some.party, "Jo isn't in it: Stay together invites them");
    }

    public static void testAGuestHearsTheHostEndedTheGame() {
        PlayedWith.Card c = PlayedWith.decide(true, "Sam", true, false, l("Sam", "Alex"), NO_PARTY, false, false, true);
        T.eq("Sam ended the game", c.title, "who ended it");
        T.eq("Played with Sam and Alex", c.line, "and who played, under it");
        T.eq("Stay together", c.partyLabel(), "a party with them");
    }

    public static void testAGuestFromAnotherServerOrAloneGetsBackOnly() {
        PlayedWith.Card c = PlayedWith.decide(true, "Robin", true, false, l(), NO_PARTY, false, false, true);
        T.eq("Robin ended the game", c.title, "the host still says it ended");
        T.eq(null, c.line, "nobody to name: a friend from another server is no one of your People");
        T.yes(c.backAlone(), "only Back: no retries, no Reconnect, nothing to save");
        T.eq("The host ended the game", PlayedWith.decide(true, "", true, false, l(), NO_PARTY, false, false, true).title, "no host name known");
    }

    /**
     * 2026-12-07: "<host> ended the game" only when the host's app said so. The server's end alone (the room's
     * session_ended, RomM's list and the seat after a drop: the server or an admin ended it) names nobody.
     */
    public static void testOnlyTheHostsOwnWordNamesTheHost() {
        PlayedWith.Card c = PlayedWith.decide(true, "Sam", false, false, l("Sam", "Alex"), NO_PARTY, false, false, true);
        T.eq("The game has ended", c.title, "the server said so, not Sam's app");
        T.eq("Played with Sam and Alex", c.line, "the rest of the card is the same");
        T.eq("Stay together", c.partyLabel(), "the same offers");
        T.yes(PlayedWith.decide(true, "Robin", false, false, l(), NO_PARTY, false, false, true).backAlone(), "Back only, as when the host said it");
        T.eq("The game has ended", PlayedWith.ended("Sam", false), "the toast's words too");
        T.eq("Sam ended the game", PlayedWith.ended("Sam", true), "the host's word");
    }

    public static void testTheHostPassingOnTheServersEndIsNotTheHostEndingIt() {
        T.yes(PlayedWith.hostEnded(true, false), "the host's app ended it");
        T.no(PlayedWith.hostEnded(true, true), "the host's app only passed on RomM's end");
        T.no(PlayedWith.hostEnded(false, false), "the server alone");
    }

    public static void testAGuestOutsideThePartyIsOfferedToJoinIt() {
        PlayedWith.Card c = PlayedWith.decide(true, "Sam", true, false, l("Sam", "Alex"), NO_PARTY, true, true, true);
        T.eq("Join the party", c.partyLabel(), "the host's party game, and the host said which party");
        T.eq(PlayedWith.STAY, PlayedWith.decide(true, "Sam", true, false, l("Sam"), NO_PARTY, true, false, true).party,
                "the party not known (an older host): a party of your own with them instead");
        T.eq(PlayedWith.STAY, PlayedWith.decide(true, "Sam", true, false, l("Sam"), NO_PARTY, false, true, true).party,
                "not the party's game: Stay together (it joins the host's party, stayHow)");
    }

    public static void testStayTogetherNeverLeavesAParty() {
        T.eq(PlayedWith.INVITE_TO_MINE, PlayedWith.stayHow(true, true), "in a party: the others are invited into it");
        T.eq(PlayedWith.INVITE_TO_MINE, PlayedWith.stayHow(true, false), "in a party: the others are invited into it");
        T.eq(PlayedWith.JOIN_HOSTS, PlayedWith.stayHow(false, true), "the host has a party: join it");
        T.eq(PlayedWith.NEW_PARTY, PlayedWith.stayHow(false, false), "else a new party of mine");
    }

    public static void testOnlyPeopleOnceAndNeverMe() {
        PlayedWith.IsPerson onServer = n -> !n.equalsIgnoreCase("Robin");
        T.eq(l("Sam", "Alex"), PlayedWith.people(l("Sam", "michael", "Robin", "sam", "Alex", " ", null), "Michael", onServer),
                "me, a friend from elsewhere, a second Sam and blanks are left out");
        T.eq(l(), PlayedWith.people(null, "Michael", onServer), "nothing seen");
    }

    public static void testNamesReadAsASentence() {
        T.eq("Sam", PlayedWith.names(l("Sam")), "one");
        T.eq("Sam and Alex", PlayedWith.names(l("Sam", "Alex")), "two");
        T.eq("Sam, Alex and Jo", PlayedWith.names(l("Sam", "Alex", "Jo")), "three");
        T.eq("Sam, Alex and 3 others", PlayedWith.names(l("Sam", "Alex", "Jo", "Kim", "Lee")), "more");
    }

    // ---- 0.27.20 review ----

    /** Sam ended the game while Alex's join was still loading: Alex never got in, so no "Played with Sam". */
    public static void testAGuestWhoNeverGotInGetsNoCard() {
        T.eq(null, PlayedWith.decide(true, "Sam", true, false, l("Sam"), NO_PARTY, false, false, false), "the toast only");
        T.yes(PlayedWith.decide(true, "Sam", true, false, l("Sam"), NO_PARTY, false, false, true) != null, "once the picture showed: the card");
    }

    /** Both pressed "Stay together" and each made a party of their own. The one who presses second joins the first's. */
    public static void testStayTogetherJoinsAPartyInviteThatWaitsFromThem() {
        java.util.List<String> types = l("msg", "party-invite", "party-invite"), froms = l("Sam", "Jo", "Sam");
        T.eq(2, PlayedWith.inviteToTake(types, froms, l("Sam", "Alex"), "sam"), "the host's invite first");
        T.eq(1, PlayedWith.inviteToTake(l("party-invite", "party-invite"), l("Jo", "Alex"), l("Sam", "Alex"), null), "else the oldest from someone who played");
        T.eq(-1, PlayedWith.inviteToTake(types, froms, l("Alex"), null), "from someone else: not this one");
        T.eq(-1, PlayedWith.inviteToTake(l("msg"), l("Sam"), l("Sam"), "Sam"), "a message is no invite");
    }

    /** A phone controller from the host's own couch said it was by the TV only after it took its seat; a watcher never played. */
    public static void testOnlyThoseWhoHeldASeatAndArentByThisTvPlayed() {
        java.util.Map<String, String> met = new java.util.LinkedHashMap<>();
        met.put("a1", "Sam");
        met.put("b2", "Jo");
        met.put("c3", "sam");
        T.eq(l("Jo"), PlayedWith.seated(met, java.util.Arrays.asList("a1", "c3")), "Sam's phone is by this TV, whenever it said so");
        T.eq(l("Sam", "Jo"), PlayedWith.seated(met, new java.util.ArrayList<>()), "each name once");
        T.eq(l(), PlayedWith.seated(null, null), "nobody");
    }
}
