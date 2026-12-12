package com.yosemite.arcade;

import java.util.Arrays;
import java.util.Collections;

/**
 * Arrivals: the "Sam is online" card must never nag. Nobody is news while the list fills after this device entered
 * the room, nobody who was gone for under five minutes, and each arrival is told once.
 */
public final class SomeoneComingOnlineIsToldOnceAndQuietly {
    private static final long MIN = 60_000;

    public static void testEveryoneAlreadyThereIsNotNews() {
        Arrivals a = new Arrivals();
        a.entered(0);
        T.eq(Collections.emptyList(), a.arrived(Arrays.asList("Sam", "Alex"), 2_000), "the list filling at the start");
        T.eq(Collections.emptyList(), a.arrived(Arrays.asList("Sam", "Alex"), 2 * MIN), "nobody new later");
    }

    public static void testSomeoneWhoComesLaterIsToldOnce() {
        Arrivals a = new Arrivals();
        a.entered(0);
        a.arrived(Collections.singletonList("Alex"), 1_000);
        T.eq(Collections.singletonList("Sam"), a.arrived(Arrays.asList("Alex", "Sam"), MIN), "Sam came on");
        T.eq(Collections.emptyList(), a.arrived(Arrays.asList("Alex", "sam"), MIN + 5_000), "the same list again, another spelling");
    }

    public static void testTheFirstPersonOnAnEmptyServerIsNews() {
        Arrivals a = new Arrivals();
        a.entered(0);
        a.arrived(Collections.<String>emptyList(), 1_000);
        T.eq(Collections.singletonList("Sam"), a.arrived(Collections.singletonList("Sam"), 10 * MIN), "alone, then Sam");
    }

    public static void testABlipIsNotNewsALongAbsenceIs() {
        Arrivals a = new Arrivals();
        a.entered(0);
        a.arrived(Collections.singletonList("Sam"), 1_000);
        a.arrived(Collections.<String>emptyList(), 10 * MIN);
        T.eq(Collections.emptyList(), a.arrived(Collections.singletonList("Sam"), 12 * MIN), "gone two minutes");
        a.arrived(Collections.<String>emptyList(), 20 * MIN);
        T.eq(Collections.singletonList("Sam"), a.arrived(Collections.singletonList("Sam"), 26 * MIN), "gone six minutes");
    }

    public static void testComingBackToTheRoomOurselvesTellsNobody() {
        Arrivals a = new Arrivals();
        a.entered(0);
        a.arrived(Arrays.asList("Sam", "Alex"), 1_000);
        a.arrived(Collections.<String>emptyList(), 30 * MIN); // our connection dropped
        a.entered(40 * MIN);
        T.eq(Collections.emptyList(), a.arrived(Arrays.asList("Sam", "Alex"), 40 * MIN + 3_000), "they were there all along");
        T.eq(Collections.singletonList("Jo"), a.arrived(Arrays.asList("Sam", "Alex", "Jo"), 45 * MIN), "Jo is new");
    }

    public static void testNothingBeforeARoomIsEntered() {
        Arrivals a = new Arrivals();
        T.eq(Collections.emptyList(), a.arrived(Collections.singletonList("Sam"), MIN), "no room yet");
        a.entered(2 * MIN);
        a.forget();
        T.eq(Collections.emptyList(), a.arrived(Collections.singletonList("Alex"), 30 * MIN), "the room was left");
    }
}
