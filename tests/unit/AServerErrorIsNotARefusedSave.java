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

    public static void testARefusalAfterNoAnswerIsNotFollowedByARelease() {
        T.no(StreamSession.releaseAfter(false, false, true), "try 1 unanswered, try 2 a 409 or 404: try 1 may be saving still");
        T.yes(StreamSession.releaseAfter(false, false, false), "refused at the first try: at least free the console");
    }

    public static void testSavedButNotFreedIsReleased() {
        T.yes(StreamSession.releaseAfter(true, false, false), "saved, console still held");
        T.yes(StreamSession.releaseAfter(true, false, true), "the same after a try with no answer: the save is in");
        T.no(StreamSession.releaseAfter(true, true, false), "saved and freed: nothing more to ask");
        T.yes(StreamSession.keptUnsaved(true, false, false, false), "neither saved nor freed: no release, the game stays");
        T.no(StreamSession.keptUnsaved(true, false, false, true), "a console without states always says saved false: released as before");
        T.no(StreamSession.keptUnsaved(true, true, false, false), "saved, console still held: released");
        T.no(StreamSession.keptUnsaved(true, false, true, false), "freed already");
        T.no(StreamSession.keptUnsaved(false, false, false, false), "a refusal has its own rule");
    }

    public static void testThePlayerHearsWhyItWasNotSaved() {
        T.eq("The emulator didn't confirm the save.", StreamSession.notSavedWords(true, 200, false), "answered, not saved");
        T.eq("The server didn't answer the save.", StreamSession.notSavedWords(false, 0, false), "no answer");
        T.eq("The server didn't answer the save.", StreamSession.notSavedWords(false, 502, true), "server trouble to the end");
        T.eq("The server didn't confirm the save.", StreamSession.notSavedWords(false, 409, true), "refused only after a try with no answer");
        T.eq("RomM couldn't save the game (409).", StreamSession.notSavedWords(false, 409, false), "refused at once");
    }

    public static void testAGoodAnswerIsNotAskedAgain() {
        T.no(StreamSession.again(200), "200");
        T.no(StreamSession.again(204), "204");
    }
}
