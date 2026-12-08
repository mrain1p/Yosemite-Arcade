package com.yosemite.arcade;

/**
 * "Are you still playing?" (IdleWatch): after the chosen time without a press the game asks; no answer for two
 * minutes saves and closes it; a press or "Keep playing" starts the wait afresh. Time counts only for a game it applies
 * to (the player's own, in front, nobody else in it), and never across a pause of the screen. "Never" never asks.
 */
public class AGameNobodyTouchesIsAskedAboutThenSavedAndClosed {
    private static final long MIN = 60_000, HALF_HOUR = 30 * MIN;

    /** Ticks every second from from to to (exclusive of from); the last answer that wasn't NOTHING, else NOTHING. */
    private static int run(IdleWatch w, long from, long to, boolean counts) {
        int last = IdleWatch.NOTHING;
        for (long t = from + 1000; t <= to; t += 1000) {
            int r = w.tick(t, counts);
            if (r != IdleWatch.NOTHING) last = r;
        }
        return last;
    }

    public static void testAsksAfterTheTimeAndClosesTwoMinutesLater() {
        IdleWatch w = new IdleWatch(HALF_HOUR, 0);
        T.eq(IdleWatch.NOTHING, run(w, 0, HALF_HOUR - 1000, true), "nothing before the time is up");
        T.eq(IdleWatch.ASK, w.tick(HALF_HOUR, true), "the question at 30 minutes");
        T.yes(w.asking(), "the question is up");
        T.eq("2:00", IdleWatch.clock(w.left(HALF_HOUR)), "two minutes to answer");
        T.eq(IdleWatch.NOTHING, run(w, HALF_HOUR, HALF_HOUR + IdleWatch.ANSWER_MS - 1000, true), "it waits for the answer");
        T.eq(IdleWatch.CLOSE, w.tick(HALF_HOUR + IdleWatch.ANSWER_MS, true), "no answer: save and close");
    }

    public static void testAPressStartsTheWaitAfresh() {
        IdleWatch w = new IdleWatch(HALF_HOUR, 0);
        run(w, 0, 29 * MIN, true);
        w.used(29 * MIN);
        T.eq(IdleWatch.NOTHING, run(w, 29 * MIN, 58 * MIN, true), "29 minutes after the press: not yet");
        T.eq(IdleWatch.ASK, run(w, 58 * MIN, 59 * MIN, true), "30 minutes after the press");
    }

    public static void testKeepPlayingAndAPressBothAnswer() {
        IdleWatch w = new IdleWatch(HALF_HOUR, 0);
        run(w, 0, HALF_HOUR, true);
        w.keep(HALF_HOUR + 5000);
        T.no(w.asking(), "Keep playing takes the question away");
        T.eq(IdleWatch.NOTHING, run(w, HALF_HOUR + 5000, HALF_HOUR + 10 * MIN, true), "and nothing closes");
        T.eq(IdleWatch.ASK, run(w, HALF_HOUR + 10 * MIN, 2 * HALF_HOUR + 5000, true), "asked again a full wait later");
        w.used(2 * HALF_HOUR + 20_000); // a phone player pressed a button while the question was up
        T.eq(IdleWatch.WITHDRAW, w.tick(2 * HALF_HOUR + 21_000, true), "a press in the game answers too");
        T.no(w.asking(), "the question is gone");
    }

    public static void testTimeCountsOnlyForAGameItAppliesTo() {
        IdleWatch w = new IdleWatch(HALF_HOUR, 0);
        T.eq(IdleWatch.NOTHING, run(w, 0, 3 * HALF_HOUR, false), "a friend is in the game: never asked");
        T.eq(IdleWatch.NOTHING, run(w, 3 * HALF_HOUR, 4 * HALF_HOUR - 1000, true), "the friend left: a full wait from then");
        T.eq(IdleWatch.ASK, w.tick(4 * HALF_HOUR, true), "then the question");
        T.eq(IdleWatch.WITHDRAW, w.tick(4 * HALF_HOUR + 1000, false), "someone joined while it was up: taken away");
    }

    public static void testAPauseOfTheScreenNeverCountsAsIdle() {
        IdleWatch w = new IdleWatch(HALF_HOUR, 0);
        run(w, 0, 20 * MIN, true);
        // the phone's player left the app for four minutes: nothing ticked meanwhile
        T.eq(IdleWatch.NOTHING, w.tick(24 * MIN, true), "back: no question");
        T.eq(IdleWatch.NOTHING, run(w, 24 * MIN, 53 * MIN, true), "and a full wait from coming back");
        T.eq(IdleWatch.ASK, run(w, 53 * MIN, 54 * MIN, true), "the question 30 minutes after coming back");
    }

    public static void testNeverNeverAsks() {
        IdleWatch w = new IdleWatch(0, 0);
        T.eq(IdleWatch.NOTHING, run(w, 0, 10 * HALF_HOUR, true), "Never: nothing, however long");
    }

    public static void testOnlyARealPressCountsAsPlaying() {
        T.eq(true, IdleWatch.played("js,b,0,1,1"), "a button down");
        T.eq(true, IdleWatch.played("js,b,1,7,0.6250"), "a trigger squeezed");
        T.eq(false, IdleWatch.played("js,b,0,1,0"), "a button let go (the question's own release of held keys)");
        T.eq(true, IdleWatch.played("js,a,0,0,-1"), "a stick pushed over");
        T.eq(false, IdleWatch.played("js,a,0,0,0.1672"), "a worn stick's wobble: a controller left lying");
        T.eq(false, IdleWatch.played("js,a,0,0,0"), "a stick back in the middle");
        T.eq(false, IdleWatch.played("js,h,0"), "the keep-alive");
        T.eq(false, IdleWatch.played("js,c,0,Xbox,4,17"), "a controller announced (again after every reconnect)");
        T.eq(false, IdleWatch.played("js,d,0"), "a controller gone (it fell asleep)");
        T.eq(true, IdleWatch.played("kd,65293"), "a key down");
        T.eq(false, IdleWatch.played("ku,65293"), "a key up");
        T.eq(true, IdleWatch.played("m2,4,-2,0,0"), "the mouse moved");
        T.eq(false, IdleWatch.played("m2,0,0,0,0"), "the mouse let go");
        T.eq(true, IdleWatch.played("m,120,300,1,0"), "a finger on the lower screen");
    }

    public static void testTheWordsItShows() {
        T.eq("0:07", IdleWatch.clock(6_100), "seconds count down whole");
        T.eq("30 minutes", IdleWatch.words(30), "half an hour");
        T.eq("1 hour", IdleWatch.words(60), "an hour");
        T.eq("2 hours", IdleWatch.words(120), "two hours");
        T.eq(IdleWatch.MINUTES.length, IdleWatch.NAMES.length, "a name for every choice");
        T.eq(10, IdleWatch.MINUTES[0], "on by default, at 10 minutes");
        T.eq("10 minutes", IdleWatch.words(10), "ten minutes");
    }
}
