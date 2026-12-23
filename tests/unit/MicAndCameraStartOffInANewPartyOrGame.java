package com.yosemite.arcade;

/**
 * MediaStart: the mic and camera start off in every new party and every new game, on every device, until the person
 * turns one on there (the owner's rule, 2026-12-23); what was switched carries only between a party and a game; a
 * start that failed is no choice. One notice says they are on and how to turn them off, once.
 */
public final class MicAndCameraStartOffInANewPartyOrGame {

    public static void testOnlyAChosenOnStartsOn() {
        T.no(MediaStart.on(MediaStart.UNSET), "never chosen: off, on a phone too");
        T.no(MediaStart.on(MediaStart.OFF), "turned off: off");
        T.yes(MediaStart.on(MediaStart.ON), "turned on in this party or game: on");
    }

    public static void testANewPartyForgetsWhatWasSwitchedUnlessItFollowsAGame() {
        T.yes(MediaStart.newParty(false), "made from the library, Play together, a notification: off");
        T.no(MediaStart.newParty(true), "made from a game (its end card, an invite taken while playing): as the game had them");
    }

    public static void testANewGameForgetsWhatWasSwitchedUnlessAPartyIsOn() {
        T.yes(MediaStart.newGame(false, false), "a game of your own, or a friend's joined by a link: off");
        T.no(MediaStart.newGame(true, false), "in a party (its game, or one played beside it): as the party had them");
        T.no(MediaStart.newGame(false, true), "the same game's screen again (opened to others, tried again): as they were");
    }

    public static void testAGameScreenUpIsCountedUpAndDown() {
        T.no(MediaStart.gameUp(), "none up");
        MediaStart.game(true);
        MediaStart.game(true); // (the same game started again: the new screen comes before the old one goes)
        MediaStart.game(false);
        T.yes(MediaStart.gameUp(), "one still up");
        MediaStart.game(false);
        T.no(MediaStart.gameUp(), "gone");
        MediaStart.game(false);
        T.no(MediaStart.gameUp(), "never below none");
    }

    public static void testAPhoneRemembersTheChoiceNotAFailure() {
        T.eq(MediaStart.OFF, MediaStart.remember(true, false, true), "turned off");
        T.eq(MediaStart.ON, MediaStart.remember(true, true, true), "turned on");
        T.eq(MediaStart.KEEP, MediaStart.remember(true, true, false), "the start failed: nothing remembered");
    }

    public static void testATvRemembersOnOnlyWhenItStarted() {
        T.eq(MediaStart.ON, MediaStart.remember(false, true, true), "started");
        T.eq(MediaStart.OFF, MediaStart.remember(false, true, false), "failed: off, as before");
        T.eq(MediaStart.OFF, MediaStart.remember(false, false, true), "turned off");
    }

    public static void testTheNoticeSaysWhatIsOnAndWhereItGoesOff() {
        T.eq("Your mic and camera are on: tap Mic or Camera to turn them off", MediaStart.notice(true, true, MediaStart.BAR), "both, the bar");
        T.eq("Your mic is on: tap Mic to turn it off", MediaStart.notice(true, false, MediaStart.BAR), "the mic");
        T.eq("Your camera is on: tap Camera to turn it off", MediaStart.notice(false, true, MediaStart.BAR), "the camera");
        T.eq("Your mic and camera are on: tap your tile to turn them off", MediaStart.notice(true, true, MediaStart.TILE), "the party screen");
        T.eq("Your mic is on: the game menu's Party tab turns it off", MediaStart.notice(true, false, MediaStart.MENU), "the bar hidden");
        T.eq(null, MediaStart.notice(false, false, MediaStart.BAR), "neither on: no notice");
    }

    public static void testTheNoticeComesOnceAGameAndOnceAParty() {
        String game = "game:test-" + System.nanoTime(), party = "party:test-" + System.nanoTime();
        T.yes(MediaStart.first(game), "a game's first");
        T.no(MediaStart.first(game), "the same game again");
        T.yes(MediaStart.first(party), "a party's first");
        T.no(MediaStart.first(party), "the party's next game");
        T.no(MediaStart.first(null), "no key");
    }
}
