package com.yosemite.arcade;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

/**
 * Review 2026-12-24 (finding 32, the room's part): a phone left home Wi-Fi for mobile data with a plain-http away
 * address; the stream's next connect went to the away address, but the game's room (who is here, voices, cameras,
 * seats) kept joining at the home one, which no longer answered. The room's next join goes where the stream's does.
 */
public final class TheGamesRoomFollowsTheStreamToItsNewAddress {

    private static RoomLink room(String origin) {
        return new RoomLink(origin, "/streaming", null, "a token", new RoomLink.Events() {
            @Override public void onPeople(String text) { }
            @Override public void onChat(String from, String text) { }
        });
    }

    private static boolean asked(Web w) throws Exception {
        for (int i = 0; i < 100 && w.asked.isEmpty(); i++) Thread.sleep(50);
        return !w.asked.isEmpty();
    }

    public static void testTheNextJoinGoesToTheNewAddress() throws Exception {
        try (Web home = new Web(x -> Web.send(x, 404, null, new byte[0]));
             Web away = new Web(x -> Web.send(x, 404, null, new byte[0]))) {
            RoomLink r = room(home.base);
            r.moveTo(away.base);
            r.start();
            T.yes(asked(away), "the room joins at the new address");
            T.eq("GET /streaming/ws/room?token=a%20token", away.asked.get(0), "on its seat's own path");
            T.eq(0, home.asked.size(), "and not at the old one");
            r.stop();
        }
    }

    public static void testWithoutAMoveItJoinsWhereItWasMade() throws Exception {
        try (Web home = new Web(x -> Web.send(x, 404, null, new byte[0]))) {
            RoomLink r = room(home.base);
            r.moveTo(home.base); // (the same address: nothing changes)
            r.moveTo(null);
            r.start();
            T.yes(asked(home), "the room joins at its address");
            r.stop();
        }
    }

    public static void testTheGameScreenTellsItsRoomWhenTheStreamsAddressMoves() throws Exception {
        String s = new String(Files.readAllBytes(new java.io.File(T.repo(), "app/java/com/yosemite/arcade/StreamActivity.java").toPath()),
                StandardCharsets.UTF_8);
        int at = s.indexOf("boolean apiElsewhere() {");
        String body = s.substring(at, s.indexOf("\n    }", at));
        int stream = body.indexOf("streamOrigin = so;"), told = body.indexOf("r.moveTo(so)");
        T.yes(stream >= 0 && told > stream, "where the stream's address follows, the room's does");
    }
}
