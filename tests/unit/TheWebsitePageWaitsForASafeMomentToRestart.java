package com.yosemite.arcade;

/**
 * The website view's page has one life (PageLife): connecting, live, restarted after an in-browser game, parked while
 * a stream plays. Review 2026-12-08 (WL-C3): it was ten loose fields, each place checking its own few, and a page
 * parked for a stream could come back on a server no longer in use (WL-D7). What must hold: nothing is restarted or
 * rebuilt under a menu or a game; a restart also applies waiting settings; a parked page comes back once, where it was.
 */
public final class TheWebsitePageWaitsForASafeMomentToRestart {

    public static void testNothingHappensUnderAMenuOrAGame() {
        PageLife l = new PageLife();
        l.gameEnded();
        l.settingChanged();
        T.eq(PageLife.Next.NOTHING, l.settle(false), "a menu is up, or a game is on");
        T.eq(PageLife.Next.RECYCLE, l.settle(true), "once it is safe: the restart");
    }

    public static void testARestartAppliesWaitingSettingsToo() {
        PageLife l = new PageLife();
        l.settingChanged();
        l.gameEnded();
        T.eq(PageLife.Next.RECYCLE, l.settle(true), "the restart comes first (the new view has the new settings)");
        T.yes(l.takeRecycle(), "it was due");
        T.no(l.recycleDue(), "and is no longer");
        T.eq(PageLife.Next.REBUILD, l.settle(true), "a restart that didn't happen (no game ran): the settings still wait");
        l.built(7);
        T.eq(PageLife.Next.NOTHING, l.settle(true), "a view built with the settings: nothing waits");
    }

    public static void testSettingsChangedWhileAwayRebuildOnlyWhenNoConnectionIsUnderWay() {
        PageLife l = new PageLife();
        l.connecting();
        T.no(l.stale(3), "connecting: the answer builds the view with what is set now");
        l.built(3);
        T.eq(PageLife.Phase.LIVE, l.phase(), "built: live");
        T.no(l.stale(3), "built with these settings");
        T.yes(l.stale(4), "settings changed since");
        l.forget();
        T.yes(l.stale(3), "forgotten (another server came into use): built again");
    }

    public static void testAParkedPageComesBackOnceWhereItWas() {
        PageLife l = new PageLife();
        l.built(1);
        l.parking(null, "https://romm.example.com/rom/12");
        T.no(l.isParked(), "the process is still ending");
        T.eq(PageLife.Gone.PARKED, l.processGone(), "its end was the park");
        T.yes(l.isParked(), "parked");
        T.eq("https://romm.example.com/rom/12", l.parkedUrl(), "where it was");
        T.eq("https://romm.example.com/rom/12", l.unpark(), "it comes back there");
        T.no(l.isParked(), "once");
        T.eq(null, l.parkedUrl(), "and not again");
        T.eq(PageLife.Gone.CRASHED, l.processGone(), "a later end of the process is a crash, not the park");
    }

    public static void testAParkedPageOfAnotherServerIsDropped() {
        PageLife l = new PageLife();
        l.parking(null, "https://old.example.com/");
        l.processGone();
        l.dropParked();
        T.no(l.isParked(), "dropped");
        T.eq(null, l.parkedUrl(), "nothing to come back to");
        T.eq(null, l.takeKept(), "no history either");
    }

    public static void testARestartedProcessIsNotACrash() {
        PageLife l = new PageLife();
        l.recycling(null);
        T.eq(PageLife.Phase.RECYCLING, l.phase(), "restarting");
        T.eq(PageLife.Gone.RECYCLED, l.processGone(), "the end was ours");
        T.eq(PageLife.Phase.LIVE, l.phase(), "live again");
        T.eq(PageLife.Gone.CRASHED, l.processGone(), "an end nobody asked for is a crash");
    }

    public static void testTheLibrarysRouteIsTakenOnce() {
        PageLife l = new PageLife();
        l.routeLater("/rom/12/ejs?arcadeplay=1");
        T.eq("/rom/12/ejs?arcadeplay=1", l.takeRoute(), "the first page");
        T.eq(null, l.takeRoute(), "only once");
        l.asked("/search");
        T.eq("/search", l.takeAsked(), "the resume after it");
        T.eq(null, l.takeAsked(), "forgotten after");
    }
}
