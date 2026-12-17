package com.yosemite.arcade;

/** Review S14: a hosted party never ended by itself; it kept a phone's service and connection going for days. */
public final class APartyNobodyElseIsInEndsByItself {
    private static final long H = 60 * 60_000L;

    public static void testAloneTwoHoursEnds() {
        long since = Party.aloneSince(0, false, 1000);
        T.eq(1000L, since, "alone from now");
        T.eq(1000L, Party.aloneSince(since, false, 1000 + H), "still alone: the same start");
        T.no(Party.endsAlone(since, 1000 + 2 * H - 1), "just under 2 hours: goes on");
        T.yes(Party.endsAlone(since, 1000 + 2 * H), "2 hours: ends");
    }

    public static void testCompanyStartsTheClockAgain() {
        long since = Party.aloneSince(5000, true, 5000 + 3 * H);
        T.eq(0L, since, "someone in it, or a game: not alone");
        T.no(Party.endsAlone(since, 10 * H), "never ends while someone is in it");
        T.eq(10 * H, Party.aloneSince(since, false, 10 * H), "alone again: counted from then");
    }
}
