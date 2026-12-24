package com.yosemite.arcade;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

/**
 * Review 2026-12-24 (finding 41): stepping away, leaving a game or a change of who is in the room stopped and
 * released friends' Opus decoders and sound outputs on the caller's thread (the main thread, the room socket's
 * reader), which also waited there for the bit being decoded. A voice is let go in one place, RoomMedia.retire, on
 * the decoding thread.
 */
public final class AFriendsVoiceIsLetGoOnTheDecodingThread {

    private static String source() throws Exception {
        return new String(Files.readAllBytes(new java.io.File(T.repo(), "app/java/com/yosemite/arcade/RoomMedia.java").toPath()),
                StandardCharsets.UTF_8);
    }

    private static String body(String s, String head) {
        int at = s.indexOf(head);
        T.yes(at >= 0, head + " is there");
        return s.substring(at, s.indexOf("\n    }", at));
    }

    public static void testOnlyTheDecodingThreadsHandOverCallsRetire() throws Exception {
        String s = source();
        String hand = body(s, "private void retire(final Voice v) {");
        T.yes(hand.contains("decode.postAtFrontOfQueue(v::retire)"), "it goes to the decoding thread, ahead of waiting frames");
        String rest = s.replace(hand, "");
        T.no(rest.contains("v::retire") || rest.contains(".retire()"), "nothing else stops a voice on its own thread");
    }

    public static void testEveryWayAVoiceLeavesTheMapGoesThroughIt() throws Exception {
        String s = source();
        T.yes(body(s, "private void letVoicesGo() {").contains("retire(v);"), "stop, stepping away, People without voices");
        T.yes(body(s, "void setPeople(").contains("retire(voices.remove(id))"), "someone left or is not heard any more");
    }

    public static void testStoppingHandsTheVoicesOverBeforeTheDecodingThreadEnds() throws Exception {
        String stop = body(source(), "void stop() {");
        int go = stop.indexOf("letVoicesGo();"), quit = stop.indexOf("decoding.quitSafely();");
        T.yes(go >= 0 && quit > go, "the voices are handed over first: a thread asked to end takes what is already due");
    }
}
