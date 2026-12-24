package com.yosemite.arcade;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

/**
 * Review 2026-12-24 (finding 12): right after the server in use was edited or switched, its address is not known for
 * a moment. A start in that moment dropped the picked save state, in-game save or disc and opened RomM's page for
 * the game instead of the stream. Every start goes one way (Library.start), which asks for the address on a worker
 * and then starts with the same pick.
 */
public final class APickedSaveSurvivesAStartBeforeTheAddressIsKnown {

    private static String source() throws Exception {
        return new String(Files.readAllBytes(new java.io.File(T.repo(), "app/java/com/yosemite/arcade/Library.java").toPath()),
                StandardCharsets.UTF_8);
    }

    private static String body(String s, String head) {
        int at = s.indexOf(head);
        T.yes(at >= 0, head + " is there");
        return s.substring(at, s.indexOf("\n    }", at));
    }

    public static void testEveryStartPutsItsPickInThroughTheOneWay() throws Exception {
        String s = source();
        String[][] starts = {
                { "static void playStream(", "EXTRA_STATE" }, { "static void playStreamSave(", "EXTRA_SAVE" },
                { "static void pickStream(", "EXTRA_PICK" }, { "static void playStreamDisc(", "EXTRA_DISC" } };
        for (String[] st : starts) {
            String b = body(s, st[0]);
            T.yes(b.contains("start(a, store, romId, i -> {"), st[0] + " starts the one way");
            T.yes(b.contains("i.putExtra(StreamActivity." + st[1]), st[0] + " hands its pick to it");
            T.no(b.contains("startIntent(") || b.contains("openRoute("), st[0] + " decides nothing itself about a missing address");
        }
    }

    public static void testAnUnknownAddressIsAskedForOnAWorkerThenStartsWithTheSamePick() throws Exception {
        String b = body(source(), "private static void start(");
        int first = b.indexOf("startIntent(a, store, romId)"), work = b.indexOf("Work.NET.execute("), ask = b.indexOf("base(s);"),
                late = b.indexOf("Intent late = startIntent(a, store, romId)"), go = b.indexOf("go(a, late, picked)");
        T.yes(first >= 0 && work > first && ask > work, "the address is asked for off the main thread");
        T.yes(late > ask && go > late, "and the start that follows carries the same pick");
        T.yes(b.contains("Ui.alive(a)") && b.contains("now.id.equals(s.id)"), "only on the screen that asked, for the server still in use");
        T.yes(b.indexOf("startWaits = false") > ask, "a second press meanwhile starts nothing more; the wait ends with the answer");
    }

    public static void testTheAddressIsReadInOnePlace() throws Exception {
        String s = source();
        String rest = s.replace(body(s, "private static void start("), "");
        int n = 0;
        for (int at = rest.indexOf("startIntent("); at >= 0; at = rest.indexOf("startIntent(", at + 1)) n++;
        T.eq(1, n, "only start asks startIntent (the one left is its own declaration)");
    }
}
