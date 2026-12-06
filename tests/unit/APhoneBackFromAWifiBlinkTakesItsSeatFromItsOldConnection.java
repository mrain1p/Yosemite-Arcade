package com.yosemite.arcade;

/**
 * A phone whose Wi-Fi blinked reconnects within seconds and says "hello,<name>,<seat>", while the TV still holds its
 * old connection (it notices a dead one only after 25 s). The hello takes the seat over from that connection when it
 * is the same phone: same name, same address. Before 2026-12-06 it got another seat or "full".
 */
public class APhoneBackFromAWifiBlinkTakesItsSeatFromItsOldConnection {

    public static void testTheSamePhoneTakesItsSeatBack() {
        T.yes(PhoneHub.takesOver(3, "Sam", "192.168.1.40", 3, "Sam", "192.168.1.40"), "same name, address and seat");
    }

    public static void testAnotherPhoneIsNeverPushedOut() {
        T.no(PhoneHub.takesOver(3, "Phone", "192.168.1.41", 3, "Phone", "192.168.1.40"), "same default name, another phone");
        T.no(PhoneHub.takesOver(3, "Alex", "192.168.1.40", 3, "Sam", "192.168.1.40"), "another name");
        T.no(PhoneHub.takesOver(2, "Sam", "192.168.1.40", 3, "Sam", "192.168.1.40"), "the old connection holds another seat");
        T.no(PhoneHub.takesOver(-1, "Sam", "192.168.1.40", -1, "Sam", "192.168.1.40"), "a first hello names no seat");
        T.no(PhoneHub.takesOver(3, "Sam", "", 3, "Sam", ""), "no address known");
    }
}
