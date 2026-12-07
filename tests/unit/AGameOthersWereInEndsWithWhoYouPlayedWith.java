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
        T.eq(null, PlayedWith.decide(false, null, true, l("Sam", "Alex"), l("Michael", "Sam", "Alex"), false, false),
                "the party's host: everyone goes back to the party screen together");
        T.eq(null, PlayedWith.decide(true, "Michael", true, l("Michael", "Alex"), l("Michael", "Sam", "Alex"), true, true),
                "a member who joined the party's game: back to the party, no card");
    }

    public static void testAHostWhoPlayedAloneGetsNoCard() {
        T.eq(null, PlayedWith.decide(false, null, false, l(), NO_PARTY, false, false), "nobody else was in it");
    }

    public static void testAHostWithGuestsIsOfferedAPartyAndAMessage() {
        PlayedWith.Card c = PlayedWith.decide(false, null, false, l("Sam", "Alex"), NO_PARTY, false, false);
        T.eq("Played with Sam and Alex", c.title, "the host's card names who played");
        T.eq(null, c.line, "no second line");
        T.eq("Stay together", c.partyLabel(), "a party of mine with them");
        T.eq("Message the group", c.message, "two people: the group");
        T.no(c.backAlone(), "Back is there, but not the only button");
    }

    public static void testOnePersonIsMessagedByName() {
        PlayedWith.Card c = PlayedWith.decide(false, null, false, l("Sam"), NO_PARTY, false, false);
        T.eq("Message Sam", c.message, "one person: their name");
    }

    public static void testNoPartyButtonWhenAlreadyInAPartyWithAllOfThem() {
        PlayedWith.Card c = PlayedWith.decide(false, null, false, l("sam", "Alex"), l("Michael", "Sam", "Alex"), false, false);
        T.eq(PlayedWith.NO_PARTY, c.party, "already together (names compared without case)");
        T.eq("Message the group", c.message, "a message still");
        PlayedWith.Card some = PlayedWith.decide(false, null, false, l("Sam", "Jo"), l("Michael", "Sam"), false, false);
        T.eq(PlayedWith.STAY, some.party, "Jo isn't in it: Stay together invites them");
    }

    public static void testAGuestHearsTheHostEndedTheGame() {
        PlayedWith.Card c = PlayedWith.decide(true, "Sam", false, l("Sam", "Alex"), NO_PARTY, false, false);
        T.eq("Sam ended the game", c.title, "who ended it");
        T.eq("Played with Sam and Alex", c.line, "and who played, under it");
        T.eq("Stay together", c.partyLabel(), "a party with them");
    }

    public static void testAGuestFromAnotherServerOrAloneGetsBackOnly() {
        PlayedWith.Card c = PlayedWith.decide(true, "Robin", false, l(), NO_PARTY, false, false);
        T.eq("Robin ended the game", c.title, "the host still says it ended");
        T.eq(null, c.line, "nobody to name: a friend from another server is no one of your People");
        T.yes(c.backAlone(), "only Back: no retries, no Reconnect, nothing to save");
        T.eq("The game ended", PlayedWith.decide(true, "", false, l(), NO_PARTY, false, false).title, "no host name known");
    }

    public static void testAGuestOutsideThePartyIsOfferedToJoinIt() {
        PlayedWith.Card c = PlayedWith.decide(true, "Sam", false, l("Sam", "Alex"), NO_PARTY, true, true);
        T.eq("Join the party", c.partyLabel(), "the host's party game, and the host said which party");
        T.eq(PlayedWith.STAY, PlayedWith.decide(true, "Sam", false, l("Sam"), NO_PARTY, true, false).party,
                "the party not known (an older host): a party of your own with them instead");
        T.eq(PlayedWith.STAY, PlayedWith.decide(true, "Sam", false, l("Sam"), NO_PARTY, false, true).party,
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
}
