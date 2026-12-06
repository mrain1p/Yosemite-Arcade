package com.yosemite.arcade;

/**
 * A console still running your own game (the app closed hard, or another device started it) offered "in use" and
 * locked you out for minutes. The busy screen's choices now, and the wait for a save and quit still under way.
 */
public class YourOwnRunningGameIsOfferedBack {
    private static String words(int[] cs, boolean same) {
        StringBuilder b = new StringBuilder();
        for (int c : cs) b.append(b.length() == 0 ? "" : " | ").append(Lockout.label(c, same));
        return b.toString();
    }

    public static void testThisGameStartedHereGoesBackInFirst() {
        T.eq("Go back in | Save and quit it | Back", words(Lockout.choices(true, true, false, true), true), "safe choice first, nothing ends");
    }

    public static void testElsewhereBackComesFirst() {
        T.eq("Back | Go back in | Save and quit it", words(Lockout.choices(true, false, false, true), true),
                "going back in takes it from the other device: not the focused choice");
    }

    public static void testAnotherGameOfYours() {
        T.eq("Go back to that game | Save and quit it, then start this one | Back", words(Lockout.choices(false, true, false, true), false), "another game");
        T.eq("Save and quit it, then start this one | Back", words(Lockout.choices(false, true, false, false), false),
                "which game it is isn't known: nothing to go back to");
    }

    public static void testAPartyLaunchNeverGoesBackIn() {
        T.eq("Save and quit it | Back", words(Lockout.choices(true, true, true, true), true), "party, same game");
        T.eq("Back | Save and quit it, then start this one", words(Lockout.choices(false, false, true, true), false), "party, another game elsewhere");
    }

    public static void testNoNameInAButton() {
        for (int c = Lockout.GO_BACK; c <= Lockout.BACK; c++) {
            T.yes(Lockout.label(c, true).length() <= 40 && Lockout.label(c, false).length() <= 40, "short, fixed words: names go in the message");
        }
    }

    public static void testOnlyRommSayingSoEndsAGame() {
        T.eq(Lockout.MINE, Lockout.ownState(200, "active", true), "active with its room: yours to offer back");
        T.eq(Lockout.STARTING, Lockout.ownState(200, "active", false), "active, room not ready: still starting, not ended");
        T.eq(Lockout.ENDED, Lockout.ownState(200, "ended", false), "RomM says ended");
        T.eq(Lockout.ENDED, Lockout.ownState(404, null, false), "no game of yours with that claim");
        T.eq(Lockout.NO_ANSWER, Lockout.ownState(0, null, false), "no answer: nothing known, the note stays");
        T.eq(Lockout.NO_ANSWER, Lockout.ownState(502, null, false), "the server in trouble: nothing known");
        T.eq(Lockout.NO_ANSWER, Lockout.ownState(401, null, false), "signed out: nothing known");
        T.eq(Lockout.NO_ANSWER, Lockout.ownState(200, null, false), "an answer without a status (a proxy page): nothing known");
    }

    public static void testANewScreenWaitsForASaveStillUnderWay() throws Exception {
        Lockout.ending("2026-12-06T10:00:00", "gc");
        T.yes(Lockout.isEnding("2026-12-06T10:00:00"), "being saved: never offered back");
        T.no(Lockout.waitFor("n64", 0), "another console: no wait");
        T.yes(Lockout.waitFor("gc", 0), "this console: still saving");
        Thread t = new Thread(() -> {
            try { Thread.sleep(150); } catch (InterruptedException ignored) { }
            Lockout.ended("2026-12-06T10:00:00");
        });
        t.start();
        long t0 = System.currentTimeMillis();
        T.no(Lockout.waitFor("gc", 5000), "the end finished: the wait is over");
        T.yes(System.currentTimeMillis() - t0 < 4000, "woken when it ended, not at the limit");
        T.no(Lockout.isEnding("2026-12-06T10:00:00"), "ended");
        t.join();
    }
}
