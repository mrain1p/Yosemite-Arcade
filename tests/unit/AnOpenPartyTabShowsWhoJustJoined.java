package com.yosemite.arcade;

/**
 * StreamParty.shownAs: the game menu's Party tab, open while people come and go in the game's room, is drawn again
 * when what it shows changed (StreamActivity.peopleChanged), and only then: not on every room update.
 * 0.27.20 self-view check (2026-12-07): a TV's Party tab said "Just you" with a phone in the game until it was opened
 * again.
 */
public final class AnOpenPartyTabShowsWhoJustJoined {

    private static StreamParty.Person p(String name, int seat, String value, boolean you) {
        StreamParty.Person x = new StreamParty.Person();
        x.name = name;
        x.seat = seat;
        x.value = value;
        x.you = you;
        return x;
    }

    private static java.util.List<StreamParty.Person> l(StreamParty.Person... ps) { return java.util.Arrays.asList(ps); }

    private static java.util.List<String> o(String... names) { return java.util.Arrays.asList(names); }

    public static void testAPhoneJoiningChangesWhatTheTabShows() {
        String alone = StreamParty.shownAs(l(p("You", 1, "player 1 · controller", true)), o());
        String withPhone = StreamParty.shownAs(l(p("You", 1, "player 1 · controller", true), p("Sam", 2, "player 2", false)), o("Sam"));
        T.no(alone.equals(withPhone), "Sam's phone joined: drawn again (no more \"Just you\")");
    }

    public static void testTheSamePeopleAreNotDrawnAgain() {
        String a = StreamParty.shownAs(l(p("You", 1, "player 1 · controller", true), p("Sam", 2, "player 2", false)), o("Sam"));
        String b = StreamParty.shownAs(l(p("You", 1, "player 1 · controller", true), p("Sam", 2, "player 2", false)), o("Sam"));
        T.eq(a, b, "a room update with nobody new: the open tab stays as it is (the focus doesn't move)");
    }

    public static void testASeatOrWhatSomeoneDoesCountsToo() {
        String talking = StreamParty.shownAs(l(p("You", 1, "", true), p("Sam", 0, "talking", false)), o("Sam"));
        String playing = StreamParty.shownAs(l(p("You", 1, "", true), p("Sam", 2, null, false)), o("Sam"));
        T.no(talking.equals(playing), "Sam went from talking to player 2: the seat lines change");
    }

    public static void testThePartysPeopleCount() {
        String one = StreamParty.shownAs(l(p("You", 1, "", true)), o("Sam"));
        String two = StreamParty.shownAs(l(p("You", 1, "", true)), o("Sam", "Alex"));
        T.no(one.equals(two), "Alex joined the party: the header changes");
    }
}
