package com.yosemite.arcade;

/**
 * A phone or tablet hosting on mobile data: a carrier can hand out a private 10.x address that no phone beside it can
 * reach. The address for the phone page never comes from mobile data; the device's own hotspot is taken instead, and
 * with none there is no code (the screens say so). Before 2026-12-06 the QR pointed at the carrier's address.
 */
public class APhoneOnMobileDataOffersNoCodeNobodyCanReach {

    public static void testMobileDataIsNeverTheHomeNetwork() {
        for (String n : new String[]{"rmnet_data0", "rmnet0", "ccmni0", "v4-rmnet_data0", "wwan0", "pdp0"})
            T.yes(Lan.notOnTheHomeNetwork(n), n + " is mobile data");
    }

    public static void testWifiAndAHotspotAreTakenFirst() {
        for (String n : new String[]{"wlan0", "wlan1", "eth0", "swlan0", "ap0"}) {
            T.no(Lan.notOnTheHomeNetwork(n), n + " can be reached");
            T.yes(Lan.homeLike(n), n + " is taken first");
        }
    }

    public static void testWhatWasSkippedBeforeStillIs() {
        for (String n : new String[]{"p2p0", "tun0", "docker0", "br-1a2b", "veth9", "dummy0"})
            T.yes(Lan.notOnTheHomeNetwork(n), n);
    }
}
