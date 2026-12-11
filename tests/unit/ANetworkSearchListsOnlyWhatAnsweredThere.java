package com.yosemite.arcade;

/**
 * The network search (Discovery) asks every open port on the home network for RomM's heartbeat with
 * Romm.scanProbe: a redirect to another host is not followed (that host would be listed under "On this network"),
 * an answer is read only up to what a heartbeat needs, and the search has one deadline. The sign-in's own probe of a
 * typed address still follows a redirect (a server that moved). Review 2026-12-08 (SI-C9).
 */
public final class ANetworkSearchListsOnlyWhatAnsweredThere {

    /** A page that sends every request to the other server's heartbeat, on another spelling of this PC's address. */
    private static Web.Page sendsTo(final Web other) {
        final String there = other.base.replace("127.0.0.1", "localhost") + "/api/heartbeat";
        return x -> { x.getResponseHeaders().set("Location", there); Web.send(x, 302, null, new byte[0]); };
    }

    public static void testTheSearchDoesNotFollowARedirectToAnotherHost() throws Exception {
        try (Web other = new Web(x -> Web.send(x, 404, "text/plain", "no".getBytes("UTF-8")));
             Web here = new Web(sendsTo(other))) {
            Romm.Probe p = Romm.scanProbe(here.base, 2000);
            T.no(p.isRomm, "not found here");
            T.eq(1, here.asked.size(), "asked once here");
            T.eq(0, other.asked.size(), "the other host is never asked");
        }
    }

    public static void testATypedAddressNamesTheOtherHostAndStaysOffIt() throws Exception {
        try (Web other = new Web(x -> Web.send(x, 404, "text/plain", "no".getBytes("UTF-8")));
             Web here = new Web(sendsTo(other))) {
            Romm.Probe p = Romm.probe(here.base, 2000);
            T.no(p.isRomm, "not taken as RomM here");
            T.eq(0, other.asked.size(), "the other host is never asked: a password or an invite would follow");
            T.yes(p.movedTo != null && p.movedTo.startsWith("localhost"), "the other host is named, so the screen can say it");
            T.yes(p.error != null && p.error.contains("Add that address instead"), "and the player is told what to do");
        }
    }

    public static void testAHugeAnswerIsNotReadWhole() throws Exception {
        final byte[] big = new byte[2 * 1024 * 1024];
        java.util.Arrays.fill(big, (byte) ' ');
        try (Web here = new Web(x -> Web.send(x, 200, "application/json", big))) {
            T.no(Romm.scanProbe(here.base, 2000).isRomm, "not RomM");
        }
        boolean refused = false;
        try {
            Romm.read(new java.io.ByteArrayInputStream(new byte[Romm.SCAN_MAX_BYTES + 1]), Romm.SCAN_MAX_BYTES);
        } catch (java.io.IOException tooBig) {
            refused = true;
        }
        T.yes(refused, "not read past the cap");
        T.eq(10, Romm.read(new java.io.ByteArrayInputStream(new byte[10]), Romm.SCAN_MAX_BYTES).length(), "a small one whole");
    }

    public static void testTheSearchHasADeadline() throws Exception {
        T.yes(Discovery.DEADLINE_MS > 0 && Discovery.DEADLINE_MS <= 60_000, "ends within a minute");
        java.io.File f = new java.io.File(T.repo(), "app/java/com/yosemite/arcade/Discovery.java");
        String src = new String(java.nio.file.Files.readAllBytes(f.toPath()), java.nio.charset.StandardCharsets.UTF_8);
        T.yes(src.contains("Romm.scanProbe(") && !src.contains("Romm.probe("), "the search asks with the search's probe");
        T.yes(src.contains("postDelayed(finish, DEADLINE_MS)"), "the deadline is set");
    }
}
