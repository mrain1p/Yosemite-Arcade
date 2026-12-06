package com.yosemite.arcade;

/**
 * The stats pill: the network and the sound are judged apart. A TV that re-encodes to surround or isn't in Game mode
 * puts sound far behind on a perfect network; the pill said "Connection poor" for it (seen 2026-12, backlog #40/#57).
 */
public final class SlowSoundIsNotABadConnection {

    public static void testGoodNetworkWithSlowSoundSaysSoundDelayed() {
        int net = StatsVerdict.netQuality(1.0, 0), sound = StatsVerdict.soundQuality(180);
        T.eq(0, net, "every frame shown, no late sound: the network is good");
        T.eq(2, sound, "180 ms behind is poor sound");
        T.eq("Sound delayed", StatsVerdict.verdict(net, sound), "the simple pill blames the sound, not the connection");
        T.eq("Stream running well, sound delayed", StatsVerdict.heading(net, sound), "the detailed heading too");
    }

    public static void testAllGoodSaysConnectionGood() {
        T.eq("Connection good", StatsVerdict.verdict(StatsVerdict.netQuality(0.95, 0), StatsVerdict.soundQuality(60)), "all good");
        T.eq("Stream running well", StatsVerdict.heading(0, 0), "all good, detailed");
        T.eq(0, StatsVerdict.soundQuality(-1), "sound not measured yet counts as good");
    }

    public static void testABadNetworkIsStillCalledOne() {
        T.eq(2, StatsVerdict.netQuality(0.6, 0), "few frames on screen");
        T.eq(2, StatsVerdict.netQuality(1.0, 5), "many late sound packets");
        T.eq(1, StatsVerdict.netQuality(0.85, 0), "some frames missing");
        T.eq("Connection poor", StatsVerdict.verdict(2, 2), "a poor network is named even when the sound is slow too");
        T.eq("Connection uneven", StatsVerdict.verdict(1, 0), "uneven");
        T.eq("Stream struggling", StatsVerdict.heading(2, 1), "the network decides the detailed heading");
    }

    public static void testTheEdgesStayWhereTheyWere() {
        T.eq(0, StatsVerdict.soundQuality(100), "100 ms is still good");
        T.eq(1, StatsVerdict.soundQuality(101), "over 100 ms is uneven");
        T.eq(1, StatsVerdict.soundQuality(150), "150 ms is uneven");
        T.eq(2, StatsVerdict.soundQuality(151), "over 150 ms is poor");
    }
}
