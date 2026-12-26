package com.yosemite.arcade;

/**
 * A friend's server refusing my key means they took me off their list, and I take them off mine. But a proxy in front
 * of their server, or the server starting up, answers 401 or 403 too, and one such answer used to end the friendship
 * for good on both sides (review 2026-12-26, finding 6). Now it takes RomM's own refusal, three times, over ten
 * minutes or more, with no good answer in between.
 */
public class AFriendIsNotLostToOneRefusal {
    private static final String ROMM = "{\"detail\":\"Invalid or expired token\"}";
    private static final long T0 = 1_800_000_000_000L, MIN = 60_000L;

    public static void testOnceIsNotTheEnd() {
        FriendBook.Refusals r = new FriendBook.Refusals();
        T.no(r.gone(401, ROMM, T0), "the first");
        T.no(r.gone(401, ROMM, T0 + 5 * MIN), "the second");
        T.yes(r.gone(401, ROMM, T0 + 10 * MIN), "the third, ten minutes on");
    }

    public static void testThreeInAMomentAreNotEnough() {
        FriendBook.Refusals r = new FriendBook.Refusals();
        r.gone(403, ROMM, T0);
        r.gone(403, ROMM, T0 + MIN);
        T.no(r.gone(403, ROMM, T0 + 2 * MIN), "a bad two minutes");
        T.yes(r.gone(403, ROMM, T0 + 11 * MIN), "still refused later");
    }

    public static void testAGoodAnswerStartsTheCountAgain() {
        FriendBook.Refusals r = new FriendBook.Refusals();
        r.gone(401, ROMM, T0);
        r.gone(401, ROMM, T0 + 6 * MIN);
        T.no(r.gone(200, "{}", T0 + 8 * MIN), "it works again");
        T.no(r.gone(401, ROMM, T0 + 12 * MIN), "one again");
    }

    public static void testAProxysPageSaysNothing() {
        FriendBook.Refusals r = new FriendBook.Refusals();
        for (int i = 0; i < 10; i++) {
            T.no(r.gone(403, "<html><body>403 Forbidden</body></html>", T0 + i * 5 * MIN), "a web page");
            T.no(r.gone(401, "", T0 + i * 5 * MIN), "nothing at all");
            T.no(r.gone(0, "timeout", T0 + i * 5 * MIN), "no answer");
            T.no(r.gone(502, "{\"detail\":\"Bad gateway\"}", T0 + i * 5 * MIN), "another failure");
        }
        T.yes(FriendBook.Refusals.rommSays(ROMM), "RomM's own");
        T.no(FriendBook.Refusals.rommSays(null), "none");
    }

    /** Whether a key someone shows me is a friend's is decided the same way: only on a real answer of my own server. */
    public static void testAKeyIsCalledWrongOnlyOnARealAnswer() throws Exception {
        String f = new String(java.nio.file.Files.readAllBytes(new java.io.File(T.repo(), "app/java/com/yosemite/arcade/Friends.java").toPath()), "UTF-8");
        T.yes(f.contains("boolean answered = me.code == 200 || (me.code == 401 || me.code == 403) && FriendBook.Refusals.rommSays(me.body);"), "answered");
        T.yes(f.contains("else k.checked.remove(from);"), "else the connection may show its key again");
    }
}
