package com.yosemite.arcade;

/**
 * Settings' Connection card, the connection test and the setup tip after a stream read the network through NetState
 * and name a Wi-Fi signal and band with one ladder. Before, the tip called 2.4 GHz "under 3000 MHz" and the test
 * "under 4900 MHz", and the signal words were written out twice.
 */
public final class WifiSignalAndBandHaveOneLadder {

    public static void testTheSignalLadder() {
        T.eq("excellent", NetState.signal(-40), "-40 dBm");
        T.eq("excellent", NetState.signal(-55), "-55 dBm, the edge");
        T.eq("good", NetState.signal(-56), "-56 dBm");
        T.eq("good", NetState.signal(-67), "-67 dBm, the edge");
        T.eq("fair", NetState.signal(-68), "-68 dBm");
        T.eq("fair", NetState.signal(-75), "-75 dBm, the edge");
        T.eq("weak", NetState.signal(-76), "-76 dBm");
    }

    /** The connection test's advice about a weak signal starts exactly where "good" ends. */
    public static void testAdviceStartsBelowGood() {
        for (int rssi = -90; rssi <= -30; rssi++) {
            String w = NetState.signal(rssi);
            boolean good = w.equals("good") || w.equals("excellent");
            T.eq(good, NetState.steady(rssi), rssi + " dBm is " + w);
        }
    }

    public static void testBands() {
        T.eq("2.4 GHz", NetState.band(2412), "channel 1");
        T.eq("2.4 GHz", NetState.band(2484), "channel 14");
        T.eq("5 GHz", NetState.band(5180), "channel 36");
        T.eq("5 GHz", NetState.band(5825), "channel 165");
        T.eq("6 GHz", NetState.band(5955), "6 GHz channel 1");
        T.eq("", NetState.band(0), "unknown");
        T.eq("", NetState.band(-1), "unknown, as some devices say it");
    }

    /** Only 2.4 GHz is the slow band, so the tip and the test agree on every real channel. */
    public static void testOnlyTwoPointFourIsSlow() {
        for (int mhz : new int[]{2412, 2437, 2462, 2484}) T.yes(NetState.slowBand(mhz), mhz + " MHz is 2.4 GHz");
        for (int mhz : new int[]{5180, 5500, 5825, 5955, 7115}) T.no(NetState.slowBand(mhz), mhz + " MHz is not");
        T.no(NetState.slowBand(0), "an unknown band is not called slow");
        for (int mhz = 1; mhz < 8000; mhz += 7) T.eq(NetState.band(mhz).equals("2.4 GHz"), NetState.slowBand(mhz), mhz + " MHz");
    }

    private static NetState net(boolean connected, boolean wired, boolean wifi, boolean cellular) {
        NetState n = new NetState();
        n.connected = connected;
        n.wired = wired;
        n.wifi = wifi;
        n.cellular = cellular;
        return n;
    }

    public static void testTheCardsWord() {
        T.eq("offline", net(false, false, false, false).word(), "no network");
        T.eq("wired", net(true, true, false, false).word(), "a cable");
        T.eq("on", net(true, false, true, false).word(), "Wi-Fi whose details can't be read");
        NetState w = net(true, false, true, false);
        w.wifiKnown = true;
        w.rssi = -70;
        T.eq("fair", w.word(), "Wi-Fi at -70 dBm");
        T.eq("mobile data", net(true, false, false, true).word(), "mobile data (ST-D8: not \"Wi-Fi: on\")");
        T.eq("on", net(true, false, false, false).word(), "something else");
        NetState f = net(false, false, false, false);
        f.failed = true;
        T.eq("?", f.word(), "the system couldn't be asked");
    }

    public static void testTheTipSeesOnlyWifiOnTwoPointFour() {
        NetState w = net(true, false, true, false);
        w.wifiKnown = true;
        w.mhz = 2437;
        T.yes(w.slowWifi(), "Wi-Fi on 2.4 GHz");
        w.mhz = 5180;
        T.no(w.slowWifi(), "Wi-Fi on 5 GHz");
        NetState c = net(true, true, false, false);
        c.mhz = 2437;
        T.no(c.slowWifi(), "not on Wi-Fi");
    }
}
