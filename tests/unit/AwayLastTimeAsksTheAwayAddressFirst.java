package com.yosemite.arcade;

/**
 * Library.awayFirst: a device away from home, on a server saved with both addresses, asked the home address first
 * once a minute and waited out its timeouts (about 4.5 s) before the away one (review 2026-12-24, 10). Away last
 * time, the away address is asked first; home is looked for beside it.
 */
public final class AwayLastTimeAsksTheAwayAddressFirst {

    public static void testOnlyWhenThisServerAnsweredAwayAndHasBoth() {
        T.yes(Library.awayFirst(true, false, true, true), "away last time, both addresses");
        T.no(Library.awayFirst(true, true, true, true), "home last time: home first, as ever");
        T.no(Library.awayFirst(false, false, true, true), "nothing known for this server: home first");
        T.no(Library.awayFirst(true, false, false, true), "no home address: nothing to put second");
        T.no(Library.awayFirst(true, false, true, false), "no away address");
    }
}
