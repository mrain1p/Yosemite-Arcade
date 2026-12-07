package com.yosemite.arcade;

/**
 * MediaStart: a phone's mic and camera start on until the person turns one off, and what they chose wins next time;
 * a TV starts them off as it always did; a phone's mic by the TV stays off until chosen (it would carry the TV's
 * sound); a start that failed is no choice. One notice says they are on and how to turn them off, once.
 */
public final class APhonesMicAndCameraStartOnUntilTurnedOff {

    public static void testAPhoneStartsOnUntilItsPersonChooses() {
        T.yes(MediaStart.on(MediaStart.UNSET, true, false), "never chosen: on");
        T.no(MediaStart.on(MediaStart.OFF, true, false), "turned off: off next time");
        T.yes(MediaStart.on(MediaStart.ON, true, false), "turned on: on");
    }

    public static void testAnEarlierVersionsChoiceStillWins() {
        T.eq(MediaStart.OFF, MediaStart.earlier(true, false), "turned off before the update: stays off");
        T.eq(MediaStart.ON, MediaStart.earlier(true, true), "turned on before the update: on");
        T.eq(MediaStart.UNSET, MediaStart.earlier(false, false), "never switched: never chosen, so on");
        T.no(MediaStart.on(MediaStart.earlier(true, false), true, false), "an Off from before starts off");
    }

    public static void testATvStartsOffAsItAlwaysDid() {
        T.no(MediaStart.on(MediaStart.UNSET, false, false), "never turned on");
    }

    public static void testAMicByTheTvStaysOffUntilChosen() {
        T.no(MediaStart.on(MediaStart.UNSET, true, true), "never chosen: off, it would carry the TV's sound");
        T.yes(MediaStart.on(MediaStart.ON, true, true), "the person turned it on: on");
    }

    public static void testAndroidIsAskedOnlyForWhatWouldStartOn() {
        T.yes(MediaStart.ask(MediaStart.UNSET, true, false, false), "a phone, never chosen, not allowed yet");
        T.no(MediaStart.ask(MediaStart.UNSET, true, false, true), "already allowed");
        T.no(MediaStart.ask(MediaStart.OFF, true, false, false), "turned off, or refused before");
        T.no(MediaStart.ask(MediaStart.ON, true, false, false), "chosen on and then taken away in Android: quietly off");
        T.no(MediaStart.ask(MediaStart.UNSET, false, false, false), "a TV never asks at the start");
        T.no(MediaStart.ask(MediaStart.UNSET, true, true, false), "a mic by the TV starts off: nothing to ask");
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
