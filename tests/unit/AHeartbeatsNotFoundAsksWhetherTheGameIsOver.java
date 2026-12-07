package com.yosemite.arcade;

/**
 * A heartbeat answered 404 (no game of yours by this claim: saved and quit on another device, or ended by RomM) was
 * taken for no answer: the game screen kept beating for a game long gone and tried the server's other address. Now
 * a 404 asks RomM's status, and only its "over" ends the game here.
 */
public class AHeartbeatsNotFoundAsksWhetherTheGameIsOver {

    public static void testA404EndsOnlyWhatTheStatusCallsOver() {
        T.yes(StreamSession.overAfterBeat(404, Lockout.ENDED), "404, and the status says over: the game ended");
        T.no(StreamSession.overAfterBeat(404, Lockout.MINE), "404, but still yours: go on");
        T.no(StreamSession.overAfterBeat(404, Lockout.NO_ANSWER), "404, and no answer about it: nothing known, go on");
        T.no(StreamSession.overAfterBeat(404, Lockout.STARTING), "still yours: go on");
        T.no(StreamSession.overAfterBeat(0, Lockout.ENDED), "only a 404 asks");
    }

    /**
     * A phone that left home Wi-Fi can find another device's web server at RomM's home address, answering 404: taken
     * at its word, that ended the game here without a save. A 404 tries RomM's other address first, as before.
     */
    public static void testA404TriesTheOtherAddressFirst() {
        T.yes(StreamSession.elsewhereMayAnswer(404), "another server at an address left behind answers 404 too");
        T.yes(StreamSession.elsewhereMayAnswer(0), "no answer");
        T.yes(StreamSession.elsewhereMayAnswer(502), "the server in trouble");
        T.no(StreamSession.elsewhereMayAnswer(200), "a heartbeat that went through");
    }

    public static void testA404IsAnAnswerNotSilence() {
        T.no(StreamSession.silent(404), "RomM answered: not counted as no answer");
        T.no(StreamSession.silent(200), "a heartbeat that went through");
        T.yes(StreamSession.silent(0), "no answer: the other address may answer");
        T.yes(StreamSession.silent(502), "the server in trouble");
        T.yes(StreamSession.silent(401), "refused: as before, the other address is tried");
    }
}
