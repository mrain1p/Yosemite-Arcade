package com.yosemite.arcade;

/**
 * By finger a control that starts a game (Resume, Play, a save, a game to host) takes a touch only once it has stood
 * still in its place on the page for Hands.GRACE_MS; and late data moves a page only while no finger is on it and
 * Hands.QUIET_MS after the last lift (Hands.quietIn).
 * Incident (0.27.17, 2026-12-06): off the home network, taps meant for "All games" or a cover started Super Mario
 * Sunshine: the console page's Resume and Home's Continue playing arrived late and moved under the finger.
 */
public final class AStartButtonTakesNoTapItWasNotThereFor {

    /** Resume on Home for game 42 (Hands.guard's who: the control and what it starts). */
    private static final String R = "Resume on Home|42";

    public static void testATouchRightAfterItAppearsIsIgnored() {
        Hands.Still s = new Hands.Still();
        T.yes(s.at(R, 0, 500, 300, 88, 1000), "first drawn: new");
        T.no(s.takes(1000 + 200), "a touch 200 ms after it appeared");
        T.no(s.takes(1000 + Hands.GRACE_MS - 1), "a touch just before the grace is over");
        T.yes(s.takes(1000 + Hands.GRACE_MS), "a touch once it stood still for the grace");
    }

    public static void testNothingIsTakenBeforeItWasEverDrawn() {
        T.no(new Hands.Still().takes(1_000_000), "never drawn: no touch counts");
    }

    public static void testStandingStillKeepsItsTime() {
        Hands.Still s = new Hands.Still();
        s.at(R, 0, 500, 300, 88, 1000);
        T.no(s.at(R, 0, 500, 300, 88, 1300), "the same place again is not new");
        T.no(s.at(R, 0, 500, 300, 88, 1700), "nor later");
        T.yes(s.takes(1000 + Hands.GRACE_MS), "counted from when it first stood there");
    }

    public static void testMovingStartsTheGraceAgain() {
        Hands.Still s = new Hands.Still();
        s.at(R, 0, 500, 300, 88, 1000);
        T.yes(s.at(R, 0, 600, 300, 88, 5000), "pushed down by a row that came in above it");
        T.no(s.takes(5000 + 300), "a touch 300 ms after it moved");
        T.yes(s.takes(5000 + Hands.GRACE_MS), "once it stood still again");
        T.yes(s.at(R, 0, 600, 320, 88, 9000), "a new width (its game's name changed) counts as moving");
    }

    public static void testHiddenAndShownAgainIsNew() {
        Hands.Still s = new Hands.Still();
        s.at(R, 0, 500, 300, 88, 1000);
        s.gone();
        T.no(s.takes(9000), "hidden: no touch counts");
        T.yes(s.at(R, 0, 500, 300, 88, 9000), "shown again in the same place: new");
        T.no(s.takes(9100), "a touch right after it showed again");
    }

    /** A page drawn again with late data puts a new Resume in the old one's place: it keeps the old one's time. */
    public static void testTheSameControlDrawnAgainInItsPlaceKeepsItsTime() {
        Hands.Still old = new Hands.Still();
        old.at(R, 0, 500, 300, 88, 1000);
        Hands.Left l = old.left(5000);
        Hands.Still now = new Hands.Still();
        T.yes(now.carriesOn(l, R, 0, 500, 300, 88, 5016), "drawn in its place a frame later");
        T.yes(now.takes(5016 + 100), "a touch 100 ms after the page was drawn again counts");
        T.no(now.at(R, 0, 500, 300, 88, 5100), "and it is not new on the next frame");
    }

    public static void testADifferentPlaceSizeOrNameOrALongGapIsNew() {
        Hands.Still old = new Hands.Still();
        old.at(R, 0, 500, 300, 88, 1000);
        Hands.Left l = old.left(5000);
        T.no(new Hands.Still().carriesOn(l, R, 0, 600, 300, 88, 5016), "pushed down by a row above it");
        T.no(new Hands.Still().carriesOn(l, R, 0, 500, 320, 88, 5016), "another width");
        T.no(new Hands.Still().carriesOn(l, "a save state|7", 0, 500, 300, 88, 5016), "another control");
        T.no(new Hands.Still().carriesOn(l, "Resume on Home|43", 0, 500, 300, 88, 5016), "the same control for another game");
        T.no(new Hands.Still().carriesOn(l, R, 0, 500, 300, 88, 5000 + Hands.HANDOVER_MS + 1), "shown again later");
        T.no(new Hands.Still().carriesOn(null, R, 0, 500, 300, 88, 5016), "nothing left there");
        Hands.Still hidden = new Hands.Still();
        hidden.at(R, 0, 500, 300, 88, 1000);
        hidden.gone();
        T.eq(null, hidden.left(5000), "one that wasn't showing leaves nothing to carry on");
    }

    /**
     * Save tiles, person cards and Resume upright are one size whatever they start: a newer save drawn in the first
     * tile's place, or another person's card in a slot, is new though it stands exactly where the old one stood.
     */
    public static void testAnotherSaveOrPersonInTheSamePlaceIsNew() {
        Hands.Still a = new Hands.Still();
        a.at("a save state|10", 0, 900, 326, 184, 1000);
        Hands.Left l = a.left(5000);
        Hands.Still b = new Hands.Still();
        T.no(b.carriesOn(l, "a save state|11", 0, 900, 326, 184, 5016), "a newer save in the first tile's place");
        T.yes(b.at("a save state|11", 0, 900, 326, 184, 5016), "so it is drawn as new");
        T.no(b.takes(5016 + 100), "a touch aimed at the old save is not taken by the new one");
        T.yes(b.takes(5016 + Hands.GRACE_MS), "once the new one stood still for the grace");
        Hands.Still c = new Hands.Still();
        c.at("Resume on Home|42", 0, 500, 740, 88, 1000);
        T.yes(c.at("Resume on Home|43", 0, 500, 740, 88, 5000), "the same button now for another game: new");
        T.no(c.takes(5000 + 100), "a touch right after its game changed");
    }

    /** The end-of-game card (Dlg.Builder.setSettle): thumbs still on the game's pad as it ended never press or close it. */
    public static void testACardTakesNoPressThatBeganAsItCameUp() {
        long shown = 10_000;
        T.no(Hands.settled(shown - 50, shown), "a thumb already down as it came up");
        T.no(Hands.settled(shown + Hands.ARRIVE_MS + Hands.GRACE_MS - 1, shown), "just before it settled");
        T.yes(Hands.settled(shown + Hands.ARRIVE_MS + Hands.GRACE_MS, shown), "once it settled");
    }

    public static void testHeldUpdatesWaitForTheHand() {
        T.eq(-1L, Hands.quietIn(true, 1000, 0, 1200), "a finger is down: wait for the lift");
        T.eq(Hands.QUIET_MS, Hands.quietIn(false, 1000, 2000, 2000), "just lifted: the whole quiet time");
        T.eq(Hands.QUIET_MS - 100, Hands.quietIn(false, 1000, 2000, 2100), "lifted 100 ms ago");
        T.eq(0L, Hands.quietIn(false, 1000, 2000, 2000 + Hands.QUIET_MS), "quiet long enough: now");
        T.eq(0L, Hands.quietIn(false, 0, 0, 50_000), "never touched: now");
    }

    public static void testAFingerThatNeverLiftsStopsHoldingUpdates() {
        T.eq(-1L, Hands.quietIn(true, 1000, 0, 1000 + Hands.STUCK_MS - 1), "still down within the limit");
        T.eq(0L, Hands.quietIn(true, 1000, 0, 1000 + Hands.STUCK_MS), "a lift that never came: run them");
    }
}
