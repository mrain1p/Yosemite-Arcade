package com.yosemite.arcade;

import java.util.ArrayList;
import java.util.List;

/**
 * A party chat line is sent once, to whoever is connected that moment. A member between connections for a few
 * seconds never got it and nothing said so. The host's party-state now carries the last lines said, and a member
 * takes the ones its chat doesn't have. Review 2026-12-26 (15).
 */
public class APartyLineMissedInADropIsReadFromTheHost {
    private static List<String[]> lines(String... pairs) {
        List<String[]> l = new ArrayList<>();
        for (int i = 0; i + 1 < pairs.length; i += 2) l.add(new String[]{pairs[i], pairs[i + 1], "0"});
        return l;
    }

    public static void testWhatWasSaidWhileAwayIsMissed() {
        List<String[]> m = Party.missed(lines("ann", "hi"), lines("ann", "hi", "bob", "ready?", "ann", "yes"));
        T.eq(2, m.size(), "two lines came while this device was between connections");
        T.eq("ready?", m.get(0)[1], "in the host's order");
        T.eq("yes", m.get(1)[1], "in the host's order");
    }

    public static void testNothingIsShownTwice() {
        T.eq(0, Party.missed(lines("Ann", "hi", "bob", "GG"), lines("ann", "hi", "Bob", "GG")).size(), "all here already, names in any case");
    }

    public static void testALineSaidTwiceIsMissedOnlyAsOftenAsItIsShort() {
        T.eq(1, Party.missed(lines("ann", "GG"), lines("ann", "GG", "ann", "GG")).size(), "one of the two GGs was missed");
    }

    public static void testThePartysOwnNotesAreNotCarried() {
        List<String[]> said = Party.lastSaid(lines("", "ann joined the party", "ann", "hi", "", "bob left the party", "bob", "bye"), 8);
        T.eq(2, said.size(), "only what people said");
        T.eq("hi", said.get(0)[1], "oldest first");
    }

    public static void testOnlyTheLastFewAreCarried() {
        T.eq(2, Party.lastSaid(lines("a", "1", "a", "2", "a", "3"), 2).size(), "the last two");
        T.eq("2", Party.lastSaid(lines("a", "1", "a", "2", "a", "3"), 2).get(0)[1], "the last two, oldest first");
    }
}
