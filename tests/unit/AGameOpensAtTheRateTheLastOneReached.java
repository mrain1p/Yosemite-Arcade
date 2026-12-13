package com.yosemite.arcade;

/**
 * StartRate: the seat opens every stream at 4000 kbps and climbs. The host names the rate its last game reached
 * (ccStartKbps), so the picture is sharp from the first second, and never makes a start worse than it is today.
 */
public final class AGameOpensAtTheRateTheLastOneReached {

    static final long NOW = 1_800_000_000_000L, HOUR = 60 * 60 * 1000L;

    public static void testNothingKeptNamesNothing() {
        T.eq(0, StartRate.open(0, 0, 0, NOW, 16000), "first game ever: the seat's own start");
    }

    public static void testTheKeptRateOpensTheNextGame() {
        T.eq(16000, StartRate.open(0, 16000, NOW - HOUR, NOW, 16000), "an hour ago it reached 16000");
        T.eq(11000, StartRate.open(0, 11000, NOW - HOUR, NOW, 16000), "the Wi-Fi carried 11000");
    }

    public static void testNeverOverWhatIsAskedNow() {
        T.eq(8000, StartRate.open(0, 16000, NOW - HOUR, NOW, 8000), "720p asks 8000 now");
        T.eq(10000, StartRate.open(0, 16000, NOW - HOUR, NOW, 10000), "Lighter asks 10000 now");
    }

    public static void testNeverUnderTheSeatsOwnStart() {
        T.eq(0, StartRate.open(0, 900, NOW - HOUR, NOW, 16000), "the last game ended in a bad patch: start as today");
        T.eq(0, StartRate.open(0, 4000, NOW - HOUR, NOW, 16000), "4000 is the seat's own: nothing to name");
    }

    public static void testADayOldRateIsForgotten() {
        T.eq(0, StartRate.open(0, 16000, NOW - 25 * HOUR, NOW, 16000), "yesterday's network may not be today's");
        T.eq(0, StartRate.open(0, 16000, NOW + HOUR, NOW, 16000), "a clock set back: not trusted");
    }

    public static void testAReconnectOpensAtItsOwnGamesRate() {
        T.eq(9000, StartRate.open(9000, 16000, NOW - HOUR, NOW, 16000), "this game was at 9000 when it dropped");
        T.eq(0, StartRate.open(700, 16000, NOW - HOUR, NOW, 16000), "it had been cut to 700: the seat's own start");
    }

    public static void testOnlyASettledGameIsKept() {
        T.eq(0, StartRate.keep(6000, 12), "12 s: still climbing");
        T.eq(16000, StartRate.keep(16000, 300), "five minutes: kept");
        T.eq(0, StartRate.keep(0, 300), "the seat never said a rate");
    }

    public static void testEachKindOfNetworkKeepsItsOwn() {
        T.eq("wifi-home", StartRate.kind(false, false, true), "Wi-Fi, straight to the server");
        T.eq("wifi-away", StartRate.kind(false, false, false), "Wi-Fi, through the web address");
        T.eq("ethernet-home", StartRate.kind(true, false, true), "cable");
        T.eq("mobile-away", StartRate.kind(false, true, false), "mobile data");
        T.eq("mobile-away", StartRate.kind(false, true, true), "mobile data is never the home route, whatever the last address check said");
    }
}
