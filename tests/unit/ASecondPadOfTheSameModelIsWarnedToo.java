package com.yosemite.arcade;

/**
 * The low-battery note in a game (LowBattery, StreamActivity.batteryWatch): once a game for each controller, not
 * each model (review 2026-12-12 S3). Keyed by the controller's name, two "Xbox Wireless Controller"s were one: the
 * second player was never told.
 */
public final class ASecondPadOfTheSameModelIsWarnedToo {

    static final String XBOX = "Xbox Wireless Controller";

    public static void testTwoOfTheSameModelAreToldEach() {
        LowBattery low = new LowBattery();
        T.yes(low.tell("desc-a", 0, XBOX, 12), "player 1's controller");
        T.yes(low.tell("desc-b", 1, XBOX, 9), "player 2's, the same model: told too");
    }

    public static void testEachIsToldOnceAGame() {
        LowBattery low = new LowBattery();
        T.yes(low.tell("desc-a", 0, XBOX, 12), "the first time");
        T.no(low.tell("desc-a", 0, XBOX, 10), "the same controller a minute later: not again");
        T.no(low.tell("desc-a", 2, XBOX, 8), "nor after it took another seat");
    }

    public static void testOnlyAtFifteenPercentOrLess() {
        LowBattery low = new LowBattery();
        T.no(low.tell("desc-a", 0, XBOX, LowBattery.AT + 1), "16%: not yet");
        T.no(low.tell("desc-a", 0, XBOX, -1), "charge not known");
        T.no(low.tell("desc-a", 0, null, 5), "no controller there");
        T.yes(low.tell("desc-a", 0, XBOX, LowBattery.AT), "15%");
    }

    public static void testWithNoDescriptorItsSlotTellsThemApart() {
        LowBattery low = new LowBattery();
        T.yes(low.tell(null, 0, XBOX, 12), "slot 1");
        T.yes(low.tell(null, 1, XBOX, 12), "slot 2, the same name");
        T.no(low.tell("", 0, XBOX, 12), "slot 1 again");
    }
}
