package com.yosemite.arcade;

/**
 * The claim gets no answer, or its answer comes after Back (StreamStart.claim, StartRig). No answer: RomM may not have
 * the claim, the screen holds none, and the page says which side is down (StreamActivity.unreachable). An answer that
 * comes after Back shows nothing if it was "busy"; one that granted a console is given back at once
 * (BackDuringAStartGivesTheConsoleBackUnsaved.testBackWhileTheClaimIsOnItsWayReleasesItWhenItComes).
 */
public class AClaimTheServerDoesntAnswerHoldsNothing {

    static final String AT = "2026-12-11T10:00:00.000000";

    public static void testNoAnswerSaysTheServerWasntReached() throws Exception {
        try (StartRig r = new StartRig()) {
            r.answer("POST /api/streaming/sessions", 0, "");
            r.a.start.claim(null, null, null);
            r.main();
            T.eq(1, r.count("screen: unreachable"), "the page that says which side is down");
            T.eq(null, r.a.session.claimedAt, "the screen holds no claim");
            T.eq(0, r.count("server: release") + r.count("server: status"), "nothing more asked");
            T.eq(0, r.count("screen: connect"), "never connected");
        }
    }

    public static void testALateBusyAnswerAfterBackShowsNothing() throws Exception {
        try (StartRig r = new StartRig()) {
            r.answer("POST /api/streaming/sessions", 409, StartRig.busy("All consoles are in use", "", false), (Runnable) r::back);
            r.a.start.claim(null, null, null);
            r.main();
            T.eq(null, r.page.heading, "no busy page for a screen that is leaving");
            T.eq(0, r.count("server: release"), "nothing to give back");
        }
    }
}
