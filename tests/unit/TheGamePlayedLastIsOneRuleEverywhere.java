package com.yosemite.arcade;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

/**
 * "The game you played last" is one question, LibraryFeed.playedFirst, asked as single files. 0.27.51 (2026-12-09): the
 * DOS page asked a grouped list; RomM sorted the Rise of the Triad group by the copy played last but headed it with
 * the unplayed main copy, the page dropped it as never played, and said "Resume · Azalta" while the Consoles card
 * said "last: Rise of the Triad".
 */
public class TheGamePlayedLastIsOneRuleEverywhere {

    public static void testTheQueryIsSingleFilesPlayedLastFirst() {
        String q = LibraryFeed.playedFirst("platform_ids=5");
        T.yes(q.startsWith("platform_ids=5&"), "the console's filter comes first: " + q);
        T.yes(q.contains("last_played=true"), "only games you played");
        T.yes(q.contains("order_by=last_played&order_dir=desc"), "last played first");
        T.no(q.contains(Library.GROUPED), "never grouped: a group's head may be a copy never played");
        T.no(Versions.swaps("http://romm.test/api/roms?" + q), "no tile is swapped for another copy");
        T.eq("last_played=true&order_by=last_played&order_dir=desc", LibraryFeed.playedFirst(""), "no filter");
    }

    public static void testEveryLastPlayedAsksIt() throws Exception {
        for (String f : new String[]{"LibraryFeed", "LibraryFetch", "GamesActivity"}) {
            String src = new String(Files.readAllBytes(new java.io.File(T.repo(), "app/java/com/yosemite/arcade/" + f + ".java").toPath()),
                    StandardCharsets.UTF_8);
            T.yes(src.contains("playedFirst("), f + " asks LibraryFeed.playedFirst");
            T.no(src.contains("order_by=last_played&order_dir=desc&limit"), f + " has no last-played query of its own");
        }
    }
}
