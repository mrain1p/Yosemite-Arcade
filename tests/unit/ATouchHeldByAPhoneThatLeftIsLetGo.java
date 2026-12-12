package com.yosemite.arcade;

import java.util.Arrays;
import java.util.HashSet;

/**
 * 2026-12-12 review: a phone by the TV with Touch on that dropped mid-touch (its Wi-Fi, its app killed, its page closed)
 * left the TV's mouse button down, and the game's touch screen pressed, for good: the TV kept one mask for every phone
 * and nothing cleared it. Now the hold is the phone's (StreamParty.HeldTouch): it lets go when that phone leaves the
 * room or goes quiet, and another phone's release never lets go of it.
 */
public final class ATouchHeldByAPhoneThatLeftIsLetGo {
    private static final String A = "phone-aa", B = "phone-bb";

    public static void testAPressAndItsReleaseGoOut() {
        StreamParty.HeldTouch t = new StreamParty.HeldTouch();
        T.eq(1, t.said(A, 1, 0), "the press");
        T.eq(-1, t.said(A, 1, 100), "a move while held: no change");
        T.eq(0, t.said(A, 0, 200), "the release");
        T.eq(-1, t.said(A, 0, 300), "a move with nothing held: no change");
    }

    public static void testAPhoneThatLeftTheRoomLetsGo() {
        StreamParty.HeldTouch t = new StreamParty.HeldTouch();
        t.said(A, 1, 0);
        T.eq(-1, t.left(new HashSet<>(Arrays.asList(A, B))), "still in the room");
        T.eq(0, t.left(new HashSet<>(Arrays.asList(B))), "gone: let go");
        T.no(t.held(), "nothing held");
        T.eq(-1, t.left(new HashSet<String>()), "let go once");
    }

    public static void testAPhoneThatWentQuietLetsGoAndOneThatSaysItAgainDoesNot() {
        long q = StreamParty.HeldTouch.QUIET_MS, again = StreamParty.HeldTouch.AGAIN_MS;
        T.yes(again * 3 <= q, "three of a phone's words fit before the TV lets go: " + again + " / " + q);
        StreamParty.HeldTouch t = new StreamParty.HeldTouch();
        t.said(A, 1, 0);
        for (long now = again; now <= 10 * again; now += again) {
            t.said(A, 1, now); // (PadSeat's beat, phone.html's interval)
            T.eq(-1, t.quiet(now + again - 1), "said again: still held at " + now);
        }
        T.eq(0, t.quiet(10 * again + q), "then quiet for " + q + " ms: let go");
        T.no(t.held(), "nothing held");
    }

    public static void testAnotherPhoneNeitherPressesNorLetsGoOfTheHold() {
        StreamParty.HeldTouch t = new StreamParty.HeldTouch();
        t.said(A, 1, 0);
        T.eq(-1, t.said(B, 1, 10), "another's press waits");
        T.eq(-1, t.said(B, 0, 20), "another's release changes nothing");
        T.yes(t.held(), "still A's");
        T.eq(0, t.said(A, 0, 30), "A's own release lets go");
        T.eq(1, t.said(B, 1, 40), "then B may press");
    }
}
