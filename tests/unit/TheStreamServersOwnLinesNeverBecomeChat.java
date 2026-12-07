package com.yosemite.arcade;

/**
 * 2026-12-07: a phone's message strip showed a line from "Broker" just before a game ended. That is the stream
 * server writing into the room's chat as a game exits ("Session ended. Dumped 3 save file(s), 81920 bytes; saves
 * uploaded. State saved: True.", and to the host where the archive went). Nothing in it is for a player: it is never
 * a chat line, only the event log keeps it, without any address.
 */
public class TheStreamServersOwnLinesNeverBecomeChat {

    public static void testTheServersExitLinesAreKnownByTheirId() {
        T.yes(RoomLink.fromServer("Broker", "", "broker-1765100000000-summary"), "the room's summary");
        T.yes(RoomLink.fromServer("Broker", "", "broker-1765100000000-detail"), "the host's detail");
        T.yes(RoomLink.fromServer("Broker", null, ""), "no id, no seat: the server's name");
    }

    public static void testAPersonsLineIsAlwaysChat() {
        T.no(RoomLink.fromServer("Sam", "ab12cd34", "1765100000000-9f3a1c2b"), "someone in the room");
        T.no(RoomLink.fromServer("Broker", "ab12cd34", "1765100000000-9f3a1c2b"), "a person who calls themself Broker");
        T.no(RoomLink.fromServer("Sam", "", ""), "a line without a seat id from someone else is still theirs");
    }

    public static void testTheLogKeepsNoAddress() {
        T.eq("Session ended. Dumped 3 save file(s), 81920 bytes; saves uploaded. State saved: True.",
                RoomLink.serverLineForLog("Session ended. Dumped 3 save file(s), 81920 bytes; saves uploaded. State saved: True."), "the summary whole");
        T.eq("Uploaded to ...", RoomLink.serverLineForLog("Uploaded to http://romm:8080/api/streaming/callback?x=1."), "no URL");
        T.eq("Upload failed: timeout. Archive kept at ...", RoomLink.serverLineForLog("Upload failed: timeout. Archive kept at /config/archives/a.zip."), "no path");
    }
}
