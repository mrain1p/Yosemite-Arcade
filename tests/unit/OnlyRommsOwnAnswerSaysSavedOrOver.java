package com.yosemite.arcade;

import org.json.JSONObject;

/**
 * Something between the app and RomM can answer for it: a proxy's sign-in wall, a hotel Wi-Fi's page, another
 * program at the address. Its 200 was read as "saved and freed", its 404 as "your game is over", and its page as "no
 * save states" (review 2026-12-26, 11). Only an answer that is RomM's says any of those.
 */
public class OnlyRommsOwnAnswerSaysSavedOrOver {
    public static void testRommsSaveAnswerNamesItsFields() throws Exception {
        T.yes(StreamSession.rommsAnswer(new JSONObject("{\"status\":\"ok\",\"saved\":true,\"released\":true}")), "RomM 5.5");
        T.yes(StreamSession.rommsAnswer(new JSONObject("{\"status\":\"ok\"}")), "a RomM that names less");
        T.no(StreamSession.rommsAnswer(new JSONObject()), "a page that isn't JSON (Reply.json gives an empty object)");
        T.no(StreamSession.rommsAnswer(new JSONObject("{\"login\":\"required\"}")), "someone else's JSON");
        T.no(StreamSession.rommsAnswer(null), "nothing");
    }

    public static void testAnAnswerThatIsNotRommsWarnsOnEveryConsole() {
        StreamSession.End e = new StreamSession.End();
        e.reply = new RommApi.Reply(200, "<html>Sign in</html>");
        e.notRomm = true;
        T.eq("The answer to the save didn't come from RomM.", StreamSession.notSaved(true, e), "a console with save states");
        e.noStates = true;
        T.eq("The answer to the save didn't come from RomM.", StreamSession.notSaved(true, e), "and one without");
        T.eq(null, StreamSession.notSaved(false, e), "nothing was to be saved");
    }

    public static void testNothingIsReleasedOnSuchAnAnswer() {
        String end = Src.part(Src.read("StreamSession.java"), "    End end(boolean save) {", "\n    }\n");
        T.yes(Src.before(end, "if (e.notRomm) e.kept = true;", "last = insist(false, null);"), "no release follows it");
    }

    public static void testOnlyRommsOwn404SaysTheGameIsOver() {
        T.eq(Lockout.ENDED, Lockout.ownState(404, null, false, true), "RomM's 404 (its error names a detail)");
        T.eq(Lockout.NO_ANSWER, Lockout.ownState(404, null, false, false), "anyone else's 404: nothing known, the note stays");
        T.yes(Src.read("StreamSession.java").contains("Lockout.ownState(r.code, status, ready, r.code == 404 && r.json().has(\"detail\"))"), "the status call says which it was");
    }

    public static void testAPageIsNotAnEmptyListOfSaveStates() {
        String states = Src.part(Src.read("StreamSession.java"), "int[] resumableStates() {", "\n    }\n");
        T.yes(Src.before(states, "if (!o.has(\"pickable\")) return null;", "return new int[0];"), "not known, never 'none'");
    }
}
