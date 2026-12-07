package com.yosemite.arcade;

/**
 * A heartbeat answered 404 (no game of yours by this claim: saved and quit on another device, or ended by RomM) was
 * taken for no answer: the game screen kept beating for a game long gone and tried the server's other address. Now
 * a 404 asks RomM's status, and only its "over" ends the game here.
 */
public class AHeartbeatsNotFoundAsksWhetherTheGameIsOver {

    public static void testA404EndsOnlyWhatTheStatusCallsOver() {
        T.yes(StreamSession.overAfterBeat(404, Lockout.ENDED), "404, and the status says over: the game ended");
        T.no(StreamSession.overAfterBeat(404, Lockout.MINE), "404, but still yours (a game gone back into, its container named wrong): go on");
        T.no(StreamSession.overAfterBeat(404, Lockout.NO_ANSWER), "404, and no answer about it: nothing known, go on");
        T.no(StreamSession.overAfterBeat(404, Lockout.STARTING), "still yours: go on");
        T.no(StreamSession.overAfterBeat(0, Lockout.ENDED), "only a 404 asks");
    }

    public static void testA404IsAnAnswerNotSilence() {
        T.no(StreamSession.silent(404), "RomM answered: no other address is tried for it");
        T.no(StreamSession.silent(200), "a heartbeat that went through");
        T.yes(StreamSession.silent(0), "no answer: the other address may answer");
        T.yes(StreamSession.silent(502), "the server in trouble");
        T.yes(StreamSession.silent(401), "refused: as before, the other address is tried");
    }
}
