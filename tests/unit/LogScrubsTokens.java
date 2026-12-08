package com.yosemite.arcade;

/**
 * The event log never holds a secret from an address. Review 2026-12-06: a console error from a stream page logged
 * its address with the room token ("/streaming/?token=T"), and the log is copied to a folder other apps can read.
 */
public class LogScrubsTokens {
    public static void testAStreamPagesTokenIsCut() {
        String s = DebugLog.scrub("Can't load http://192.168.0.10:8080/streaming/?token=abc123&x=1: net error");
        T.no(s.contains("abc123"), "the token is gone: " + s);
        T.yes(s.contains("token=…&x=1"), "the rest of the address stays: " + s);
    }

    public static void testARoomSocketsTokenIsCut() {
        String s = DebugLog.scrub("wss://romm.example.com/streaming/ws/room?token=abc.def-123");
        T.eq("wss://romm.example.com/streaming/ws/room?token=…", s, "the room socket's token");
    }

    public static void testSignInSecretsAreCut() {
        T.eq("access_token=… refresh_token=…", DebugLog.scrub("access_token=xyz refresh_token=pqr"), "sign-in tokens");
        T.eq("/auth?code=…#top", DebugLog.scrub("/auth?code=s3cr3t#top"), "a sign-in code stops at #");
        T.eq("Ticket=…", DebugLog.scrub("Ticket=t1"), "any letter case");
    }

    public static void testAnInviteAndASignInRoundTripAreCut() {
        T.eq("https://a.example/streaming/?invite=…&console=n64", DebugLog.scrub("https://a.example/streaming/?invite=Zm9v&console=n64"), "an invite is a seat in someone's game");
        T.eq("/api/oauth/openid?state=…&code=…", DebugLog.scrub("/api/oauth/openid?state=abc&code=def"), "single sign-on's way back");
    }

    public static void testOrdinaryLinesStayAsTheyAre() {
        String line = "Server error 502 for /api/roms/12 (status code 401 expected)";
        T.eq(line, DebugLog.scrub(line), "nothing to cut");
        T.eq("", DebugLog.scrub(null), "no line");
    }
}
