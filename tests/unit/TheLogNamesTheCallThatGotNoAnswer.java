package com.yosemite.arcade;

/**
 * After a save and quit that RomM never answered, no release is sent (rule 8). The event log said "no answer to the
 * release" all the same, which sent a reader looking for a release that never was (review 2026-12-26, 15).
 */
public class TheLogNamesTheCallThatGotNoAnswer {
    public static void testAnUnansweredSaveIsCalledThat() {
        T.yes(StreamSession.heldWhy(true, 0, false, false, false, false).startsWith("no answer to the save and quit (no release was sent"), "no answer at all");
        T.yes(StreamSession.heldWhy(true, 502, false, false, false, false).startsWith("no answer to the save and quit"), "server trouble to the end");
    }

    public static void testAnUnansweredReleaseIsCalledThat() {
        T.eq("no answer to the release", StreamSession.heldWhy(false, 0, false, false, false, false), "quit without saving");
        T.eq("no answer to the release", StreamSession.heldWhy(true, 200, false, false, false, false), "saved, then the release got none");
    }

    public static void testTheOtherReasonsKeepTheirWords() {
        T.yes(StreamSession.heldWhy(true, 404, false, false, false, false).startsWith("RomM found no game by this claim"), "404");
        T.yes(StreamSession.heldWhy(true, 200, true, false, false, false).startsWith("RomM answered the save with neither"), "kept");
        T.yes(StreamSession.heldWhy(true, 409, false, true, false, false).startsWith("the save was refused only after"), "unconfirmed");
        T.yes(StreamSession.heldWhy(true, 200, true, false, true, false).startsWith("the save's answer was not RomM's"), "not RomM's");
    }
}
