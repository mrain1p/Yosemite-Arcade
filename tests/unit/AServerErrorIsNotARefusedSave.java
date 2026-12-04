package com.yosemite.arcade;

/**
 * Save and quit: which answers mean "ask again" and which mean "RomM said no".
 * Review 2026-12-04 (S3): a 502 from the proxy while RomM restarted was read as a refusal, and the release that
 * followed threw the save away.
 */
public class AServerErrorIsNotARefusedSave {
    public static void testNoAnswerIsAskedAgain() {
        T.yes(StreamSession.again(0), "no answer at all: the save may still be running");
    }

    public static void testServerTroubleIsAskedAgain() {
        T.yes(StreamSession.again(500), "500");
        T.yes(StreamSession.again(502), "502: the proxy answers while RomM restarts");
        T.yes(StreamSession.again(503), "503");
        T.yes(StreamSession.again(504), "504");
    }

    public static void testARealNoIsNotAskedAgain() {
        T.no(StreamSession.again(400), "400");
        T.no(StreamSession.again(404), "404: the session is gone");
        T.no(StreamSession.again(409), "409");
    }

    public static void testAGoodAnswerIsNotAskedAgain() {
        T.no(StreamSession.again(200), "200");
        T.no(StreamSession.again(204), "204");
    }
}
