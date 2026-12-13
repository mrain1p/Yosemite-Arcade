package com.yosemite.arcade;

/**
 * A phone or tablet's game follows Android's default network (StreamNet, NetSwitch): a Fold walking out of the house
 * froze for 15 s, its stream still waiting on a Wi-Fi Android had already left for mobile data. The stream moves onto
 * Wi-Fi once it settled, onto mobile data only once the old network stops delivering (no bytes for 1 s, or no picture
 * for 3 s: sound alone keeps a fading Wi-Fi's bytes coming), and at most once per 10 s.
 */
public final class AStreamMovesToANewNetworkOnlyWhenItMust {

    public static void testASecondMoveWaitsForTheRestOfTheGap() {
        NetSwitch s = new NetSwitch();
        T.eq(0L, s.waitBeforeMove(5_000), "no move yet: one may go now");
        s.moved(10_000);
        T.eq(6_000L, s.waitBeforeMove(14_000), "4 s after a move: 6 s more");
        T.eq(1L, s.waitBeforeMove(19_999), "just inside the gap");
        T.eq(0L, s.waitBeforeMove(20_000), "10 s after it: now");
        T.eq(0L, s.waitBeforeMove(60_000), "long after it: now");
    }

    public static void testNotStalledWhileBytesGrow() {
        NetSwitch s = new NetSwitch();
        s.watchFrom(1000, 0);
        for (long t = 250, b = 1500; t <= 5000; t += 250, b += 500)
            T.no(s.stalled(b, t, 100, true), "bytes still coming at " + t + " ms");
    }

    public static void testStalledAfterOneSecondWithNothing() {
        NetSwitch s = new NetSwitch();
        s.watchFrom(1000, 0);
        T.no(s.stalled(1000, 250, 250, true), "250 ms of nothing");
        T.no(s.stalled(1000, 750, 750, true), "750 ms of nothing");
        T.yes(s.stalled(1000, 1000, 1000, true), "1 s of nothing: stalled");
        NetSwitch away = new NetSwitch();
        away.watchFrom(1000, 0);
        T.yes(away.stalled(1000, 1250, 0, false), "nothing at all for 1 s counts with no picture expected too");
    }

    public static void testWatchFromStartsTheClockAgain() {
        NetSwitch s = new NetSwitch();
        s.watchFrom(1000, 0);
        T.no(s.stalled(1000, 900, 0, true), "900 ms of nothing");
        T.no(s.stalled(1200, 950, 0, true), "a few bytes came: watched from here");
        T.no(s.stalled(1200, 1900, 0, true), "950 ms of nothing since those");
        T.yes(s.stalled(1200, 1950, 0, true), "1 s since those");
        s.watchFrom(1200, 2000);
        T.no(s.stalled(1200, 2500, 0, true), "watched again from 2000 ms");
    }

    public static void testSoundAloneIsStalledAfterThreeSecondsWithoutAPicture() {
        NetSwitch s = new NetSwitch();
        s.watchFrom(0, 0);
        long b = 0;
        for (long t = 250; t < 3000; t += 250) { b += 4000; T.no(s.stalled(b, t, t, true), "sound only, " + t + " ms with no picture"); }
        T.yes(s.stalled(b + 4000, 3000, 3000, true), "3 s with no picture while one is expected: stalled, even though sound comes");
        NetSwitch away = new NetSwitch();
        away.watchFrom(0, 0);
        T.no(away.stalled(4000, 250, 60_000, false), "no picture expected (stepped away, not watching): sound counts as delivering");
    }

    public static void testOnlyAMoveOntoMobileDataSkipsSettling() {
        T.eq(0L, NetSwitch.settle(true), "onto mobile data: decided by stalled, not by waiting");
        T.eq(2000L, NetSwitch.settle(false), "onto Wi-Fi or a cable: 2 s of settling");
    }

    private static NetState net(boolean connected, boolean wired, boolean wifi, boolean cellular, boolean vpn) {
        NetState n = new NetState();
        n.connected = connected;
        n.wired = wired;
        n.wifi = wifi;
        n.cellular = cellular;
        n.vpn = vpn;
        return n;
    }

    /** The words of the log lines and of the phone's "Switched to" notice. */
    public static void testTheKindOfNetworkInWords() {
        T.eq("Ethernet", net(true, true, false, false, false).kind(), "a cable");
        T.eq("Wi-Fi", net(true, false, true, false, false).kind(), "Wi-Fi");
        T.eq("mobile data", net(true, false, false, true, false).kind(), "mobile data");
        T.eq("VPN", net(true, false, false, false, true).kind(), "a VPN that names no transport under it");
        T.eq("Wi-Fi", net(true, false, true, false, true).kind(), "a VPN over Wi-Fi is Wi-Fi");
        T.eq("another network", net(true, false, false, false, false).kind(), "something else");
        T.eq("no network", net(false, false, false, false, false).kind(), "offline");
        T.eq("no network", NetState.on(null, null).kind(), "no network given");
    }
}
