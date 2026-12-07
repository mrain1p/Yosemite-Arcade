package com.yosemite.arcade;

/**
 * MediaStart.where: the "your mic is on" notice on a phone names the controller's bar (Mic, Camera) when that bar is on
 * screen or about to be, not by whether it was up at the very moment the room opened (it usually wasn't yet: the
 * room opens before the game runs, so it used to send people to the game menu while the bar was coming).
 */
public final class TheMicNoticeNamesTheBarThatIsComing {

    public static void testBeforeTheGameRunsTheBarIsComing() {
        T.eq(MediaStart.BAR, MediaStart.where(false, false, false), "no controller here: the touch controller comes up");
        T.eq(MediaStart.MENU, MediaStart.where(false, false, true), "a real controller here: the touch controller stays away");
    }

    public static void testOnceStartedWhatIsShownCounts() {
        T.eq(MediaStart.BAR, MediaStart.where(true, true, false), "shown");
        T.eq(MediaStart.MENU, MediaStart.where(true, false, false), "hidden (Hide, or a controller took over)");
        T.eq(MediaStart.BAR, MediaStart.where(true, true, true), "shown again by a tap though a controller is here");
    }

    public static void testTheWordsFollow() {
        T.eq("Your mic is on: tap Mic to turn it off", MediaStart.notice(true, false, MediaStart.where(false, false, false)), "the bar's words");
        T.eq("Your mic is on: the game menu's Party tab turns it off", MediaStart.notice(true, false, MediaStart.where(false, false, true)), "the menu's words");
    }
}
