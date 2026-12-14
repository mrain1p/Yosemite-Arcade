package com.yosemite.arcade;

import java.util.ArrayList;
import java.util.List;

/**
 * Decoders: the low-latency keys each open attempt asks for (Moonlight's ladder), and a decoder that took them and
 * then broke before its first frame opening with fewer from then on.
 * Review (2026-12-13): the chip makers' keys went to Qualcomm, Amlogic, Exynos and HiSilicon decoders; a key that is
 * accepted at configure but breaks decoding would otherwise be asked for again after every restart.
 */
public final class ADecoderThatBreaksOnItsKeysOpensWithFewer {

    private static List<String> names(int attempt, String codec, int sdk) {
        List<String> out = new ArrayList<>();
        for (String[] k : Decoders.keys(attempt, codec, sdk)) out.add(k[0]);
        return out;
    }

    public static void testAttemptZeroAsksForEverything() {
        List<String> q = names(0, "c2.qti.avc.decoder.low_latency", 34);
        T.yes(q.contains("low-latency"), "Android's own key");
        T.yes(q.contains("vdec-lowlatency"), "MediaTek's key goes to every decoder");
        T.yes(q.contains("priority"), "real-time priority");
        T.yes(q.contains("vendor.qti-ext-dec-picture-order.enable"), "Qualcomm picture order");
        T.yes(q.contains("vendor.qti-ext-dec-low-latency.enable"), "Qualcomm low latency");
    }

    public static void testEachAttemptDropsTheRiskiestKeyFirst() {
        String q = "c2.qti.avc.decoder";
        T.no(names(1, q, 34).contains("low-latency"), "1 drops Android's key");
        T.yes(names(1, q, 34).contains("vdec-lowlatency"), "1 keeps vdec-lowlatency");
        T.no(names(2, q, 34).contains("vdec-lowlatency"), "2 drops vdec-lowlatency");
        T.yes(names(2, q, 34).contains("priority"), "2 keeps priority");
        T.no(names(3, q, 34).contains("priority"), "3 drops priority");
        T.yes(names(3, q, 34).contains("vendor.qti-ext-dec-picture-order.enable"), "3 keeps the vendor keys");
        T.eq(1, names(4, q, 34).size(), "4: Qualcomm's low-latency key alone");
        T.eq("vendor.qti-ext-dec-low-latency.enable", names(4, q, 34).get(0), "4: without picture order");
        T.eq(0, names(5, q, 34).size(), "5 asks nothing");
        T.eq(6, Decoders.ATTEMPTS, "six ways in all");
    }

    public static void testOldAndroidGetsNoVendorKeysOrAndroidsOwn() {
        List<String> fire = names(0, "OMX.MTK.VIDEO.DECODER.AVC", 25); // Fire TV Stick 4K, Android 7.1
        T.eq(2, fire.size(), "vdec-lowlatency and priority only: " + fire);
        T.yes(fire.contains("vdec-lowlatency"), "the Fire TV's own key");
        T.eq(0L, names(0, "OMX.qcom.video.decoder.avc", 25).stream().filter(n -> n.startsWith("vendor.")).count(), "no vendor keys before Android 8");
    }

    public static void testOnlyKnownChipsGetVendorKeys() {
        T.eq(1, Decoders.vendorKeys("c2.amlogic.avc.decoder", 30).length, "Amlogic");
        T.eq(1, Decoders.vendorKeys("c2.exynos.h264.decoder", 30).length, "Exynos");
        T.eq(2, Decoders.vendorKeys("OMX.hisi.video.decoder.avc", 30).length, "HiSilicon");
        T.eq(0, Decoders.vendorKeys("c2.mtk.avc.decoder.lowlatency", 34).length, "MediaTek uses vdec-lowlatency, not a vendor key");
        T.eq(0, Decoders.vendorKeys("c2.android.avc.decoder", 34).length, "Android's software decoder");
        T.eq(0, Decoders.vendorKeys(null, 34).length, "no name");
    }

    public static void testADecoderThatBrokeBeforeItsFirstFrameOpensWithTheNextAttempt() {
        String name = "c2.test.broke." + System.nanoTime();
        T.eq(0, Decoders.firstAttempt(name), "a new decoder starts at 0");
        T.eq(1, Decoders.brokeAt(name, 0), "broke on attempt 0: next time 1");
        T.eq(1, Decoders.firstAttempt(name), "remembered");
        T.eq(-1, Decoders.brokeAt(name, 0), "a second report about attempt 0 changes nothing");
        T.eq(2, Decoders.brokeAt(name, 1), "broke on 1 too: 2");
        T.eq(-1, Decoders.brokeAt(name, Decoders.ATTEMPTS - 1), "the last attempt has nowhere to go");
        T.eq(-1, Decoders.brokeAt(null, 0), "no name: nothing");
        T.eq(0, Decoders.firstAttempt("c2.someone.else"), "other decoders untouched");
    }
}
