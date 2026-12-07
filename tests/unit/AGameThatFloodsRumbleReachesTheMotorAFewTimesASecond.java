package com.yosemite.arcade;

/**
 * RumbleGate: a game's rumble on its way to a controller's motor. PS2 and GameCube emulators send it many times a
 * frame, and a flood of calls into Android's input system has crashed Android 14's system process on other apps
 * (seen in rommulus, 2026-12-07). The motor is told at most once every RumbleGate.EVERY_MS; a stop goes at once.
 */
public class AGameThatFloodsRumbleReachesTheMotorAFewTimesASecond {
    /** A game sending a new strength every 4 ms for a second: how many starts reach the motor. */
    public static void testAFloodIsCutToAFewASecond() {
        RumbleGate g = new RumbleGate();
        int sent = 0;
        long due = -1;
        for (long now = 0; now < 1000; now += 4) {
            if (due >= 0 && now >= due) { g.sent(100, 200, now); sent++; due = -1; } // the newest one that waited
            long a = g.ask(1 + (int) (now % 200), 200, now);
            if (a == RumbleGate.NOW) { g.sent(1 + (int) (now % 200), 200, now); sent++; }
            else if (a != RumbleGate.DROP && due < 0) due = now + a;
        }
        T.yes(sent <= 1000 / RumbleGate.EVERY_MS + 1, "250 rumbles in a second reach the motor at most 13 times, got " + sent);
        T.yes(sent >= 10, "and it still rumbles all through, got " + sent);
    }

    public static void testTheFirstRumbleGoesAtOnce() {
        T.eq(RumbleGate.NOW, new RumbleGate().ask(200, 300, 5), "nothing sent before: no wait");
    }

    public static void testAChangeSoonAfterWaitsItsTurn() {
        RumbleGate g = new RumbleGate();
        g.sent(200, 300, 1000);
        T.eq(50L, g.ask(90, 300, 1030), "30 ms after a start, a new strength waits the other 50");
        T.eq(RumbleGate.NOW, g.ask(90, 300, 1080), "80 ms after: at once");
    }

    public static void testAStopGoesAtOnce() {
        RumbleGate g = new RumbleGate();
        g.sent(200, 300, 1000);
        T.eq(RumbleGate.NOW, g.ask(0, 0, 1004), "a stop 4 ms after the start is not held back");
    }

    public static void testAStopWhileNothingRunsIsLeftOut() {
        RumbleGate g = new RumbleGate();
        T.eq(RumbleGate.DROP, g.ask(0, 0, 10), "never started");
        g.sent(200, 300, 1000);
        g.sent(0, 0, 1010);
        T.eq(RumbleGate.DROP, g.ask(0, 0, 1014), "stopped already");
        g.sent(200, 100, 2000);
        T.eq(RumbleGate.DROP, g.ask(0, 0, 2200), "it ran out by itself");
    }

    public static void testTheSameStrengthAgainIsLeftOutUnlessItRunsLonger() {
        RumbleGate g = new RumbleGate();
        g.sent(200, 300, 1000);
        T.eq(RumbleGate.DROP, g.ask(200, 100, 1100), "same strength, ends sooner than what runs");
        T.eq(RumbleGate.NOW, g.ask(200, 300, 1100), "same strength, runs longer: it keeps the motor going");
    }

    public static void testAStartRightAfterAStopStillWaitsItsTurn() {
        RumbleGate g = new RumbleGate();
        g.sent(200, 300, 1000);
        g.sent(0, 0, 1010);
        T.eq(60L, g.ask(200, 300, 1020), "start, stop, start in 20 ms: the second start waits");
    }
}
