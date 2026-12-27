package com.yosemite.arcade;

/**
 * A host that ends its party while off the hangout (a slow or broken server) says so once it is back, for ten
 * minutes: members waited out the grace otherwise, and the invited kept an invite to nothing. Review 2026-12-26 (15).
 */
public class APartyEndedOffTheHangoutIsSaidWhenBack {
    public static void testOnlyAHostOffTheHangoutOwesTheWord() {
        T.yes(Party.owesEnd(true, false), "hosting, off the hangout");
        T.no(Party.owesEnd(true, true), "in the hangout: said at once");
        T.no(Party.owesEnd(false, false), "a member's leave is the host's to notice");
    }

    public static void testItIsOwedForTenMinutes() {
        T.yes(Party.owedStill(0, 9 * 60_000L), "nine minutes on");
        T.no(Party.owedStill(0, 10 * 60_000L), "by then everyone's own wait has ended it");
    }
}
