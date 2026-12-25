package com.yosemite.arcade;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

/**
 * Review 2026-12-24 (finding 30, cases b and c): on a console without a save picker (GameCube, Wii, PS2), RomM not
 * answering the read of a game's in-game saves passed as "no saves". A save picked on the game page was then not
 * found and the game started with whatever RomM restores, without a word; and the start screen offered no newer
 * memory card and Resume went to the older save state. Not read is asked about before anything is claimed
 * (StreamStart.cardFailed: Try again, Start anyway, Back).
 */
public final class InGameSavesNotReadAreAskedAboutNotTakenForNone {

    private static final String AT = "2026-12-24T10:00:00.000000";

    /** A console that cannot boot a chosen save: the picked one has to be made the one RomM restores. */
    private static StartRig noPicker() throws Exception {
        StartRig r = new StartRig();
        r.a.session.savePicker = false;
        r.answer("POST /api/streaming/sessions", 202, StartRig.claimed(AT));
        r.answer("GET /api/streaming/sessions/n64/status", 200, StartRig.active("tok"));
        return r;
    }

    /** The screen's main thread; the question itself is a dialog, which the PC cannot draw. */
    private static void main(StartRig r) {
        try { r.main(); } catch (RuntimeException | Error dialog) { /* (asked: "page: asking" is on the timeline) */ }
    }

    public static void testNoAnswerAsksBeforeAnythingIsClaimed() throws Exception {
        try (StartRig r = noPicker()) {
            r.answer("GET /api/saves", 0, "");
            r.a.start.startWithSave(7);
            main(r);
            T.eq(1, r.count("page: asking"), "the player is asked");
            T.eq(0, r.claims.size(), "and no console is claimed meanwhile");
            T.yes(StartRig.logged("the in-game saves couldn't be read"), "the event log says why");
        }
    }

    public static void testAServerErrorAsksToo() throws Exception {
        try (StartRig r = noPicker()) {
            r.answer("GET /api/saves", 500, "{}");
            r.a.start.startWithSave(7);
            main(r);
            T.eq(1, r.count("page: asking"), "an error is no list either");
            T.eq(0, r.claims.size(), "nothing claimed");
        }
    }

    public static void testAListThatWasReadStartsAsBefore() throws Exception {
        try (StartRig r = noPicker()) {
            r.answer("GET /api/saves", 200, "[]");
            r.a.start.startWithSave(7);
            main(r);
            T.eq(0, r.count("page: asking"), "read, and the save is not in it: no question");
            T.eq(1, r.claims.size(), "the game starts");
            T.no(r.claims.get(0).has("save_id"), "with what RomM restores (such a console takes no save_id)");
        }
    }

    public static void testStartAnywayGoesOnWithoutAskingAgain() throws Exception {
        try (StartRig r = noPicker()) {
            r.answer("GET /api/saves", 0, "");
            r.a.cardAnyway = true; // (what the question's Start anyway sets)
            r.a.start.startWithSave(7);
            main(r);
            T.eq(0, r.count("page: asking"), "not asked a second time");
            T.eq(1, r.claims.size(), "the game starts with the card RomM restores");
        }
    }

    public static void testAConsoleWithASavePickerNeedsNoList() throws Exception {
        try (StartRig r = new StartRig()) {
            r.answer("POST /api/streaming/sessions", 202, StartRig.claimed(AT));
            r.answer("GET /api/streaming/sessions/n64/status", 200, StartRig.active("tok"));
            r.answer("GET /api/saves", 0, "");
            r.a.start.startWithSave(7);
            main(r);
            T.eq(1, r.claims.size(), "RomM boots the save itself");
            T.eq(7, r.claims.get(0).optInt("save_id"), "named in the claim");
        }
    }

    public static void testTheStartScreenAsksWhenANewerCardCouldNotBeLookedFor() throws Exception {
        String s = new String(Files.readAllBytes(new java.io.File(T.repo(), "app/java/com/yosemite/arcade/StreamActivity.java").toPath()),
                StandardCharsets.UTF_8);
        int at = s.indexOf("private void prepare() {");
        String body = s.substring(at, s.indexOf("\n    }", at));
        T.yes(body.contains("cardMatters = !session.savePicker && cont != null && !cardAnyway"),
                "only where a save state starts with a memory card of its own, and not after Start anyway");
        int read = body.indexOf("cardMatters || (session.savePicker && !start.savesAnyway) ? session.savesRead() : session.savesList()"), ask = body.indexOf("start.cardFailed(this::prepare, this::prepare)"),
                straight = body.indexOf("start.claim(cont.stateId, null, null)");
        T.yes(read >= 0 && ask > read, "not read asks (Try again reads once more)");
        T.yes(straight > ask, "before Resume goes straight to the save state");
    }
}
