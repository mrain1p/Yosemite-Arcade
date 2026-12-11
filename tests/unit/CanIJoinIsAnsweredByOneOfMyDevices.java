package com.yosemite.arcade;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Review 2026-12-10: "Can I join?" got no answer when the person asked had Yosemite Arcade open on two devices and
 * neither ran the game any more: each left the answer to the other. Now each device tells the person's other devices
 * which game it runs, and with none running the game asked for exactly one of them says no (Hangout.answersAsk).
 */
public final class CanIJoinIsAnsweredByOneOfMyDevices {

    private static final int GAME = 42;

    private static List<String> keys(String... k) { return new ArrayList<>(Arrays.asList(k)); }
    private static List<Integer> games(Integer... g) { return new ArrayList<>(Arrays.asList(g)); }

    public static void testADeviceAloneAnswers() {
        T.yes(Hangout.answersAsk("sam#bbb", false, keys(), games(), GAME), "nobody else of mine is here");
    }

    public static void testTheDeviceThatRunsTheGameIsLeftToAnswer() {
        T.no(Hangout.answersAsk("sam#aaa", false, keys("sam#bbb"), games(GAME), GAME), "my other device runs it: it answers");
    }

    public static void testWithNoDeviceInTheGameExactlyOneSaysNo() {
        // the TV and the phone, each seen from its own side: neither runs a game
        boolean tv = Hangout.answersAsk("sam#aaa", false, keys("sam#bbb"), games(0), GAME);
        boolean phone = Hangout.answersAsk("sam#bbb", false, keys("sam#aaa"), games(0), GAME);
        T.yes(tv, "the lowest connection key answers");
        T.no(phone, "the other one doesn't");
    }

    public static void testAnotherGameOnMyOtherDeviceIsNotTheOneAskedFor() {
        boolean tv = Hangout.answersAsk("sam#aaa", false, keys("sam#bbb"), games(7), GAME);
        boolean phone = Hangout.answersAsk("sam#bbb", false, keys("sam#aaa"), games(0), GAME);
        T.yes(tv != phone, "one answer, not two and not none");
    }

    public static void testThreeDevicesOneAnswer() {
        int n = 0;
        if (Hangout.answersAsk("sam#aaa", false, keys("sam#bbb", "sam#ccc"), games(0, 0), GAME)) n++;
        if (Hangout.answersAsk("sam#bbb", false, keys("sam#aaa", "sam#ccc"), games(0, 0), GAME)) n++;
        if (Hangout.answersAsk("sam#ccc", false, keys("sam#aaa", "sam#bbb"), games(0, 0), GAME)) n++;
        T.eq(1, n, "exactly one of three says no");
    }

    public static void testTheDeviceWithTheGamesScreenAnswersWhenItCantTakeTheAsk() {
        // its screen is that game's (loading, or already over) and took no ask: the others leave it to this device
        T.yes(Hangout.answersAsk("sam#bbb", true, keys("sam#aaa"), games(0), GAME), "it says no itself, lowest key or not");
        T.no(Hangout.answersAsk("sam#aaa", false, keys("sam#bbb"), games(GAME), GAME), "and the other stays quiet");
    }

    public static void testAnOlderAppThatNeverSaidIsLeftToAnswerAsBefore() {
        T.no(Hangout.answersAsk("sam#aaa", false, keys("sam#bbb"), games((Integer) null), GAME), "not known: it may run the game");
        T.no(Hangout.answersAsk("sam#aaa", false, keys("sam#bbb", "sam#ccc"), games(0, null), GAME), "one of two not known");
    }
}
