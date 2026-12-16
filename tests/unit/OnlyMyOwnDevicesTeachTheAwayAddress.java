package com.yosemite.arcade;

/**
 * A device that knows its server by the home address only learns the away (https) address from another app on the
 * same server saying it in the hangout. Phase 5 X1 (2026-12-16): any account's private word was taken, and the check
 * after it (Library.learnAway) compares a mark anyone can read from the server's public status, so another person
 * on the server could plant an address and collect this device's sign-in. Now only my own devices teach it.
 */
public final class OnlyMyOwnDevicesTeachTheAwayAddress {

    public static void testMyOwnDeviceInPrivate() {
        T.yes(Hangout.learnsAwayFrom(true, "alex", "alex"), "my own device, privately");
        T.yes(Hangout.learnsAwayFrom(true, "Alex", "alex"), "RomM names in another case");
    }

    public static void testAnyoneElseOrInTheOpen() {
        T.no(Hangout.learnsAwayFrom(true, "sam", "alex"), "another account on the server");
        T.no(Hangout.learnsAwayFrom(false, "alex", "alex"), "said to everyone, not to me");
        T.no(Hangout.learnsAwayFrom(true, "alex", null), "before I know who I am");
        T.no(Hangout.learnsAwayFrom(true, "", ""), "nobody");
        T.no(Hangout.learnsAwayFrom(true, null, "alex"), "no sender");
    }
}
