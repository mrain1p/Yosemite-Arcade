package com.yosemite.arcade;

/**
 * Save and quit files a new save state; RomM lists it a moment after it answers. Resume pressed in that moment
 * started the OLDER state (0.27.73). Lockout.justEnded says an end on that console is under way or was just
 * answered, and GameStart then asks RomM for the newest state instead of trusting its list.
 */
public final class ResumeRightAfterASaveAndQuitWaitsForTheNewState {

    private static final String AT = "2026-12-10T10:00:00.000000";

    public static void testAnEndUnderWayCountsForItsConsoleOnly() {
        Lockout.ending(AT, "n64");
        try {
            T.yes(Lockout.justEnded("n64", 0, 10_000), "the save is still on its way");
            T.no(Lockout.justEnded("snes", 0, 10_000), "another console is not held up");
        } finally {
            Lockout.ended(AT);
        }
        T.no(Lockout.justEnded("n64", 0, 10_000), "over, and RomM never answered an end: nothing to wait for");
    }

    public static void testAnAnsweredEndCountsForTenSeconds() {
        String at = "2026-12-10T11:00:00.000000";
        Lockout.over(at, "gba", "A game", 1_000_000);
        T.yes(Lockout.justEnded("gba", 1_000_500, 10_000), "half a second after");
        T.yes(Lockout.justEnded("gba", 1_010_000, 10_000), "ten seconds after");
        T.no(Lockout.justEnded("gba", 1_010_001, 10_000), "later: the list is trusted again");
        T.no(Lockout.justEnded("nes", 1_000_500, 10_000), "another console never waited");
    }

    public static void testTheResumeChoiceAsksIt() throws Exception {
        String src = new String(java.nio.file.Files.readAllBytes(new java.io.File(T.repo(), "app/java/com/yosemite/arcade/GameStart.java").toPath()), "UTF-8");
        T.yes(src.contains("Lockout.justEnded("), "GameStart asks Lockout.justEnded before it picks the state to resume");
    }
}
