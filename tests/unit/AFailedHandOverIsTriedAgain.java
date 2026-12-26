package com.yosemite.arcade;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

/**
 * Review of 2026-12-25. Two things gave up for good after one miss: handing a friend's device this server's away
 * address (the name was marked told before the try, so an admin's device that heard the beacon before its own rights
 * were read never tried again), and asking a connection whether it is still there (the list of connections that
 * answer was emptied when this device's own connection was replaced, the case the question exists for).
 */
public class AFailedHandOverIsTriedAgain {

    private static String read(String f) throws Exception {
        return new String(Files.readAllBytes(new java.io.File(T.repo(), "app/java/com/yosemite/arcade/" + f).toPath()), StandardCharsets.UTF_8);
    }

    public static void testTheAwayAddressIsHandedOverOnceButATryThatMissedIsMadeAgain() {
        T.yes(Library.tellsAway(null, 1000), "never tried");
        T.no(Library.tellsAway(Library.AWAY_SENT, 5_000_000), "sent: once a run");
        T.no(Library.tellsAway(1000L, 31_000), "a try half a minute ago: not on every beacon");
        T.yes(Library.tellsAway(1000L, 61_000), "a try that didn't get through, a minute on");
    }

    public static void testOnlyASentAddressCountsAsTold() throws Exception {
        String s = read("Library.java");
        int i = s.indexOf("static void tellAway(");
        String body = s.substring(i, s.indexOf("\n    }", i));
        T.yes(body.contains("if (r.ok()) synchronized (AWAY_TOLD) { AWAY_TOLD.put(told, AWAY_SENT); }"), "marked when RomM took it");
        T.yes(body.indexOf("AWAY_TOLD.put(told, AWAY_SENT)") > body.indexOf("if (to <= 0) return;"), "never when there was nobody to send to yet");
    }

    public static void testALostConnectionKeepsWhoAnswersTheQuestion() throws Exception {
        String s = read("Hangout.java");
        int i = s.indexOf("private static void lost(String why)");
        String lost = s.substring(i, s.indexOf("\n    }", i));
        T.no(lost.contains("probesFrom.clear();"), "an old connection of theirs can still be asked after ours was replaced");
        T.yes(s.contains("probesFrom.retainAll(inRoom.keySet());"), "dropped when RomM stops listing it");
        int j = s.indexOf("private static void stop()");
        T.yes(j > 0 && s.substring(j, s.indexOf("\n    }", j)).contains("probesFrom.clear();"), "and when the server or the person changes");
    }
}
