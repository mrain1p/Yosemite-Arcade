package com.yosemite.arcade;

/**
 * A game that can't start because RomM wasn't reached says which of two things it is (Reach): this device has no
 * network at all, or it is online and the server doesn't answer. Each says what to do; neither blames the other side.
 */
public class AServerThatCantBeReachedSaysWhichSideIsDown {
    public static void testADeviceWithoutNetworkSaysSo() {
        T.eq("This TV is offline", Reach.heading(true, "This TV"), "the heading names the device");
        String m = Reach.message(true, "this TV", "This TV");
        T.yes(m.contains("this TV's network"), "and what to check: " + m);
        T.no(m.contains("connection test"), "no connection test without a network");
    }

    public static void testAServerThatDoesNotAnswerSaysSo() {
        T.eq("Your server isn't answering", Reach.heading(false, "This phone"), "the heading names the server");
        String m = Reach.message(false, "this phone", "This phone");
        T.yes(m.startsWith("This phone is online"), "the device is fine: " + m);
        T.yes(m.contains("connection test"), "and where to look");
    }

    public static void testTheLibrarysLineSaysTheSame() {
        T.eq("This tablet is offline · trying again", Reach.line(true, "This tablet"), "offline");
        T.eq("Your server isn't answering · trying again", Reach.line(false, "This tablet"), "no answer");
    }
}
