package com.yosemite.arcade;

import java.lang.reflect.Field;
import java.util.Arrays;
import java.util.Collections;

/**
 * Signing in again as the same person forgets what was kept (Who.person, PlayingWatch.forget) but never leaves the
 * hangout's room (Hangout.whoChanged), so the room's own news must stay as it was (rule 12). Until 0.27.86 that forget
 * silenced every "Sam is online" card until the hangout dropped, and told an open party's "Sam opened a party" again.
 */
public final class SigningInAgainAsTheSamePersonKeepsTheRoomsNews {

    private static Arrivals arrivals() {
        try {
            Field f = PlayingWatch.class.getDeclaredField("arrivals");
            f.setAccessible(true);
            return (Arrivals) f.get(null);
        } catch (Exception e) { throw new RuntimeException(e); }
    }

    public static void testSomeoneComingOnlineIsStillTold() {
        android.os.Handler.forget();
        PlayingWatch.room(true);
        android.os.Handler.runPosted();
        long t = System.currentTimeMillis();
        Arrivals a = arrivals();
        a.arrived(Collections.singletonList("Alex"), t + 1_000);
        PlayingWatch.forget(); // signed in again, the same person: still in the room
        T.eq(Collections.singletonList("Sam"), a.arrived(Arrays.asList("Alex", "Sam"), t + 2 * 60_000), "Sam came on after the sign-in");
        PlayingWatch.room(false); // the room is left (another person, another server)
        android.os.Handler.runPosted();
        T.eq(Collections.emptyList(), a.arrived(Arrays.asList("Alex", "Sam", "Jo"), t + 3 * 60_000), "nothing is news out of the room");
    }

    public static void testAnOpenPartyIsToldOnce() {
        android.os.Handler.forget();
        T.yes(PlayingWatch.firstTold("Kim", "sign-again-p1"), "the first time");
        T.no(PlayingWatch.firstTold("Kim", "sign-again-p1"), "its next listing, a minute later");
        PlayingWatch.forget();
        T.no(PlayingWatch.firstTold("kim", "sign-again-p1"), "signed in again as Kim");
        PlayingWatch.room(false);
        android.os.Handler.runPosted();
        T.no(PlayingWatch.firstTold("Kim", "sign-again-p1"), "the hangout left and come back to");
        T.yes(PlayingWatch.firstTold("Alex", "sign-again-p1"), "another person here hears of it once");
    }
}
