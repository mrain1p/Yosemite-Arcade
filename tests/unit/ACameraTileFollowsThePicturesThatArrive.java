package com.yosemite.arcade;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

/**
 * 0.27.51 (2026-12-09): back in the party room after a game, a phone showed the host TV's call tile as a grey
 * picture with a play sign, and its card said "Camera on". The TV has no camera; its video line was empty, but the
 * phone's WebView called the remote track unmuted and call.html put a tile up on that alone. A tile now comes with
 * frames decoded (call.html pictures(): the receiver's framesDecoded) and goes when they stop.
 */
public class ACameraTileFollowsThePicturesThatArrive {

    private static String page() throws Exception {
        return new String(Files.readAllBytes(new java.io.File(T.repo(), "app/assets/call.html").toPath()), StandardCharsets.UTF_8);
    }

    public static void testAFriendsTileIsPutUpOnlyByTheFramesWatch() throws Exception {
        String s = page();
        int track = s.indexOf("pc.ontrack");
        int end = s.indexOf("pc.onconnectionstatechange", track);
        String onTrack = s.substring(track, end);
        T.yes(onTrack.contains("pictures(o, e.track)"), "the video track is watched for frames");
        T.no(onTrack.contains("show("), "no tile on the track alone");
        T.no(s.contains("onunmute"), "unmuted is not a picture");
        T.yes(s.contains("framesDecoded"), "frames decoded decide");
    }

    public static void testTheWatchStopsWithItsCall() throws Exception {
        String s = page();
        int hang = s.indexOf("function hang(");
        T.yes(s.substring(hang, s.indexOf("\n}", hang)).contains("clearInterval(o.fr)"), "hanging up stops the watch");
    }
}
