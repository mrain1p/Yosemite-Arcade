package com.yosemite.arcade;

/**
 * A save and quit from the busy screen named a container RomM found nothing in: save and release both got 404. That
 * was taken for an end: the device showing the game closed it ("saved and quit on another device", which was false),
 * and the next start here waited about a minute for a game that never stopped. Now a 404 ends nothing unless RomM's
 * status calls the game over too; a game still yours (or no word about it) is still running.
 */
public class AnEndRomMFoundNothingForClosesNothingElsewhere {

    public static void testOnlyAnAnsweredEndOrAConfirmed404IsOver() {
        T.yes(StreamSession.endedBy(200, Lockout.NO_ANSWER), "RomM answered the end");
        T.yes(StreamSession.endedBy(404, Lockout.ENDED), "404, and the status calls it over: RomM had ended it");
        T.no(StreamSession.endedBy(404, Lockout.MINE), "404, but the status still calls it yours: nothing ended");
        T.no(StreamSession.endedBy(404, Lockout.STARTING), "still yours");
        T.no(StreamSession.endedBy(404, Lockout.NO_ANSWER), "no word about it: nothing known");
        T.no(StreamSession.endedBy(0, Lockout.NO_ANSWER), "no answer");
        T.no(StreamSession.endedBy(502, Lockout.NO_ANSWER), "the server in trouble");
        T.no(StreamSession.endedBy(403, Lockout.NO_ANSWER), "refused");
    }

    public static void testA404TheStatusDoesntCallOverLeavesTheGameRunning() {
        T.yes(StreamSession.heldAfter(404, Lockout.MINE), "still yours: its note stays, the busy screen says it still runs");
        T.yes(StreamSession.heldAfter(404, Lockout.NO_ANSWER), "no word about it: the note stays");
        T.no(StreamSession.heldAfter(404, Lockout.ENDED), "over");
        T.yes(StreamSession.heldAfter(0, Lockout.NO_ANSWER), "no answer, as before");
        T.yes(StreamSession.heldAfter(503, Lockout.NO_ANSWER), "the server in trouble, as before");
        T.no(StreamSession.heldAfter(200, Lockout.NO_ANSWER), "answered");
        T.no(StreamSession.heldAfter(403, Lockout.NO_ANSWER), "refused, as before: not held");
    }
}
