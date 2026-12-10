package com.yosemite.arcade;

/**
 * Save and quit on the owner's phone, a Switch game (L.A. Noire, 2026-12-10): almost every time "The emulator didn't
 * confirm the save. Your latest progress may not be stored.", and a second later the game's page showed the save.
 * RomM's "saved" is the save state, and Eden (like Azahar, Cemu and Vita3K) makes none: the seat stopped the game,
 * exported its own save files and RomM filed them ("saves synced to library"), while it answered saved=False.
 * An end is now judged by what the player keeps: a state where the console makes them, else the game's own saves.
 */
public class ASaveAndQuitWithNoSaveStatesIsJudgedByTheGamesOwnSave {

    private static StreamSession.End end(boolean noStates, int code, boolean saved) {
        StreamSession.End e = new StreamSession.End();
        e.noStates = noStates;
        e.reply = new RommApi.Reply(code, "{}");
        e.saved = saved;
        e.over = StreamSession.endedBy(code, Lockout.NO_ANSWER);
        return e;
    }

    public static void testAStateConsoleThatSavedSaysNothing() {
        StreamSession.End e = end(false, 200, true);
        T.no(StreamSession.saveMayBeLost(true, e), "NES, state saved");
        T.eq(null, StreamSession.notSaved(true, e), "no words");
        T.no(StreamSession.checkFiled(true, e), "nothing to look for afterwards");
    }

    public static void testAStateConsoleThatDidntSaveWarnsAsBefore() {
        StreamSession.End e = end(false, 200, false);
        T.yes(StreamSession.saveMayBeLost(true, e), "answered, but no state");
        T.eq("The emulator didn't confirm the save.", StreamSession.notSaved(true, e), "today's words");
        T.no(StreamSession.checkFiled(true, e), "warned at once: no later look");
    }

    public static void testANoStateConsoleThatAnsweredSaysNothingAndLooksForTheSave() {
        StreamSession.End e = end(true, 200, false);
        T.no(StreamSession.saveMayBeLost(true, e), "Switch: RomM answered, its saved=False is about a state Eden can't make");
        T.eq(null, StreamSession.notSaved(true, e), "no warning on the spot");
        T.yes(StreamSession.checkFiled(true, e), "whether the game's own save reached RomM is looked at after the end");
        T.no(StreamSession.checkFiled(false, e), "Quit without saving: nothing is checked");
    }

    public static void testANoStateConsoleWhoseSaveAndQuitFailedWarns() {
        StreamSession.End e = end(true, 409, false);
        T.yes(StreamSession.saveMayBeLost(true, e), "RomM refused the save and quit");
        T.eq("RomM couldn't save the game (409).", StreamSession.notSaved(true, e), "the reason, as on any console");
        T.no(StreamSession.checkFiled(true, e), "warned at once: no later look");
    }

    public static void testANoStateConsoleFoundOverAlreadySaysNothing() {
        StreamSession.End e = end(true, 404, false);
        e.overBefore = true;
        T.no(StreamSession.saveMayBeLost(true, e), "saved and quit on another device first");
        T.no(StreamSession.checkFiled(true, e), "that end's own looks, not this one's");
    }

    public static void testTheLateWarningNamesTheGame() {
        T.eq("L.A. Noire's save didn't reach RomM. Your latest progress may not be stored.", StreamSession.notFiledWords("L.A. Noire"), "named");
        T.eq("The game's save didn't reach RomM. Your latest progress may not be stored.", StreamSession.notFiledWords(""), "no name");
    }
}
