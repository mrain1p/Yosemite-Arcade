package com.yosemite.arcade;

/**
 * A found server is named after what the network calls its address (StartActivity.nice). Some networks make that name
 * up from the address itself: on one of GitHub's machines (2027-01-02) the test server came out as "Ip-10-0-2-2", and
 * every UI test that signs in waited for "Sign in to RomM".
 */
public class AnAddressWrittenWithDashesIsNoName {

    public static void testAnAddressInDisguiseIsNoName() {
        T.eq(null, StartActivity.nice("ip-10-0-2-2.us-west-2.compute.internal"), "Amazon's");
        T.eq(null, StartActivity.nice("192-168-1-20.lan"), "a router's, the address alone");
        T.eq(null, StartActivity.nice("dhcp-192-168-1-20-home.lan"), "with words on both sides");
    }

    public static void testARealNameStays() {
        T.eq("Yosemite", StartActivity.nice("yosemite.lan"), "a plain name");
        T.eq("Nas-2", StartActivity.nice("nas-2.home"), "a name with a number");
        T.eq("Ds920-10-5", StartActivity.nice("ds920-10-5"), "fewer than four numbers");
        T.eq(null, StartActivity.nice("localhost"), "never localhost");
    }
}
