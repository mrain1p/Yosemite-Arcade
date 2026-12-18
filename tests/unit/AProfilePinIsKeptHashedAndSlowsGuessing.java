package com.yosemite.arcade;

/** A profile's PIN (ProfilePin): kept as a salted hash, never the digits; the right digits match, others don't; after
 *  five wrong ones each try waits, 30 seconds doubling to 15 minutes. */
public class AProfilePinIsKeptHashedAndSlowsGuessing {

    public static void testKeptHashedAndMatched() {
        String kept = ProfilePin.make("4821");
        T.yes(!kept.contains("4821"), "the digits are not in what is kept: " + kept);
        T.yes(kept.startsWith("p1:"), "the kept form says its kind");
        T.yes(ProfilePin.matches(kept, "4821"), "the right PIN matches");
        T.yes(!ProfilePin.matches(kept, "4822"), "a wrong one doesn't");
        T.yes(!ProfilePin.make("4821").equals(kept), "a new salt each time: the same PIN is kept differently");
        T.yes(!ProfilePin.matches("junk", "4821") && !ProfilePin.matches(null, "4821"), "an unreadable kept PIN matches nothing");
    }

    public static void testWrongOnesWait() {
        for (int i = 0; i < ProfilePin.FREE_TRIES; i++) T.eq(0L, ProfilePin.waitAfter(i), "no wait after " + i + " wrong");
        T.eq(30_000L, ProfilePin.waitAfter(5), "the fifth wrong one: 30 seconds");
        T.eq(60_000L, ProfilePin.waitAfter(6), "then doubling");
        T.eq(15 * 60_000L, ProfilePin.waitAfter(40), "never more than 15 minutes");
    }
}
