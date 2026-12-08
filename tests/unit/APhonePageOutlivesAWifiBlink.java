package com.yosemite.arcade;

/**
 * The pages a TV serves to phones (controller, sign-in, join) listen on every interface and turn away what did not
 * arrive on the home network. 0.27.28 first bound the listener to the Wi-Fi address alone: on the first device run
 * (2026-12-08) a six second Wi-Fi drop closed it, and the code on the TV led nowhere until the app restarted.
 */
public class APhonePageOutlivesAWifiBlink {

    public static void testTheListenerIsNotTiedToOneAddress() throws Exception {
        java.net.ServerSocket s = Lan.listen();
        try { T.yes(s.getInetAddress().isAnyLocalAddress(), "listens on every interface"); } finally { s.close(); }
    }

    public static void testAPhoneOnTheHomeNetworkIsLetIn() {
        for (String n : new String[]{"wlan0", "eth0", "swlan0", "ap0"}) T.yes(Lan.arrivedAtHome(false, true, n), n);
    }

    public static void testMobileDataAndAVpnAreTurnedAway() {
        for (String n : new String[]{"rmnet_data0", "ccmni0", "tun0", "p2p0", "wwan0"}) T.no(Lan.arrivedAtHome(false, true, n), n);
    }

    public static void testAPublicAddressIsTurnedAway() {
        T.no(Lan.arrivedAtHome(false, false, "wlan0"), "not a private address");
    }

    public static void testThisDeviceItselfIsLetIn() {
        T.yes(Lan.arrivedAtHome(true, false, ""), "a test through adb");
    }
}
