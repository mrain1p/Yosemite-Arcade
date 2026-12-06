package com.yosemite.arcade;

/**
 * TouchDelay: the phone's own controller measures each press in two parts (Android's delivery, our page's cost)
 * and reports the median and where the slowest tenth starts, every 50 presses and for the session.
 */
public final class TouchDelayIsReadAsMedianAndSlowestTenth {

    public static void testNothingPressedSaysNothing() {
        T.eq("", new TouchDelay().summary(), "no presses, no summary part");
    }

    public static void testABatchIsFiftyPresses() {
        TouchDelay d = new TouchDelay();
        for (int i = 1; i < TouchDelay.BATCH; i++) T.no(d.add(2, 5), "press " + i + " is not a batch yet");
        T.yes(d.add(2, 5), "the 50th press completes a batch");
        T.no(d.add(2, 5), "the 51st starts the next one");
        T.yes(d.batchLine().startsWith("Touch delay (50 presses): "), "the line names the batch: " + d.batchLine());
    }

    public static void testMedianAndSlowestTenth() {
        TouchDelay d = new TouchDelay();
        // pad part 1..50 ms: median 25.5 -> 26, slowest tenth starts at 45 (the 45th of 50)
        for (int i = 1; i <= 50; i++) d.add(3, i);
        String line = d.batchLine();
        T.yes(line.contains("Android to the pad 3 ms median"), line);
        T.yes(line.contains("pad to the game's message 26 ms median / 45 ms for the slowest tenth"), line);
    }

    public static void testTheBatchLooksOnlyAtTheLatestFifty() {
        TouchDelay d = new TouchDelay();
        for (int i = 0; i < 50; i++) d.add(1, 100);
        for (int i = 0; i < 50; i++) d.add(1, 4);
        T.yes(d.batchLine().contains("message 4 ms median / 4 ms"), "the slow first batch is gone: " + d.batchLine());
        T.yes(d.summary().startsWith("touch delay over 100 presses: "), "the session counts all: " + d.summary());
    }

    public static void testOddAndEmptyLists() {
        T.eq(0, TouchDelay.median(new int[0]), "empty");
        T.eq(7, TouchDelay.median(new int[]{7}), "one");
        T.eq(2, TouchDelay.median(new int[]{1, 2, 9}), "odd count: the middle one");
        T.eq(9, TouchDelay.slowestTenth(new int[]{1, 2, 9}), "three values: the slowest tenth is the slowest one");
    }

    public static void testWildValuesAreHeldInBounds() {
        TouchDelay d = new TouchDelay();
        d.add(-5, 99_999);
        T.yes(d.summary().contains("Android to the pad 0 ms"), "a clock step back is not a negative delay: " + d.summary());
        T.yes(d.summary().contains("10000 ms median"), "a stall is capped: " + d.summary());
    }
}
