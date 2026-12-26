package com.yosemite.arcade;

import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;

/**
 * Architecture rule 2 for friends on other servers: a friend's key is a sign-in to someone else's server. It goes
 * out through RommApi.friend alone, to the one address it was kept for, with nothing of this device's own sign-in
 * beside it, and a server that answers "go there instead" is not followed with it.
 */
public class AFriendsKeyGoesOnlyToThatFriendsServer {
    private static final String KEY = "rmm_examplekeyexamplekeyexamplekey";

    public static void testOnlyAnApiPathOfThatOrigin() {
        String o = "https://arcade.example.org";
        T.eq(o + "/api/users/me", RommApi.friendUrl(o, "/api/users/me"), "the profile");
        T.eq(o + "/api/client-tokens/12", RommApi.friendUrl(o, "/api/client-tokens/12"), "its own key");
        for (String p : new String[]{"/other", "api/users/me", "/api/../x", "/api//evil.example/x", "/api/x@evil.example", "/api/x#y",
                "/api/x\\y", "/api/x y", "//evil.example/api/x", "@evil.example/api/x", ".evil.example/api/x", ":81/api/x", null})
            T.eq(null, RommApi.friendUrl(o, p), "path " + p);
    }

    public static void testOnlyAnOriginAsKept() {
        for (String o : new String[]{"https://arcade.example.org/", "https://arcade.example.org/sub", "https://user@arcade.example.org",
                "http://arcade.example.org", "ftp://arcade.example.org", "arcade.example.org", "https://arcade.example.org?x", "", null})
            T.eq(null, RommApi.friendUrl(o, "/api/users/me"), "origin " + o);
        T.yes(RommApi.friendUrl("http://192.168.0.20:8080", "/api/users/me") != null, "plain http for a home address");
    }

    public static void testAKeyThatCouldBreakAHeaderIsNotSent() {
        for (String k : new String[]{"short", "has space in it", "line\r\nX-Evil: 1", "quote\"quote"})
            T.eq((Object) 0, (Object) RommApi.friend("https://arcade.example.org", k, "GET", "/api/users/me", null).code, k);
    }

    /** Two real listeners on this machine: the friend's server answers "go to the other one"; the other must hear nothing. */
    public static void testAForwardToAnotherServerIsNotFollowedAndNothingOfOursGoesAlong() throws Exception {
        final List<String> friendHeard = new ArrayList<>(), otherHeard = new ArrayList<>();
        try (ServerSocket other = new ServerSocket(0, 4, InetAddress.getByName("127.0.0.1"));
             ServerSocket friend = new ServerSocket(0, 4, InetAddress.getByName("127.0.0.1"))) {
            serve(other, otherHeard, "HTTP/1.1 200 OK\r\nContent-Length: 2\r\nConnection: close\r\n\r\n{}");
            serve(friend, friendHeard, "HTTP/1.1 302 Found\r\nLocation: http://127.0.0.1:" + other.getLocalPort() + "/api/users/me\r\nContent-Length: 0\r\nConnection: close\r\n\r\n");
            RommApi.Reply r = RommApi.friend("http://127.0.0.1:" + friend.getLocalPort(), KEY, "GET", "/api/users/me", null);
            T.eq((Object) 302, (Object) r.code, "the forward is the answer, not followed");
            Thread.sleep(150);
            T.eq((Object) 1, (Object) friendHeard.size(), "the friend's server heard it once");
            T.eq((Object) 0, (Object) otherHeard.size(), "the other server heard nothing");
            String q = friendHeard.get(0).toLowerCase(java.util.Locale.ROOT);
            T.yes(q.contains("authorization: bearer " + KEY.toLowerCase(java.util.Locale.ROOT)), "with the friend's key");
            T.no(q.contains("cookie:"), "no cookie of ours");
            T.no(q.contains("x-csrftoken"), "no CSRF pair of ours");
        }
    }

    public static void testCollectingAPairingSendsNoKeyAtAll() throws Exception {
        final List<String> heard = new ArrayList<>();
        try (ServerSocket friend = new ServerSocket(0, 4, InetAddress.getByName("127.0.0.1"))) {
            serve(friend, heard, "HTTP/1.1 200 OK\r\nContent-Length: 2\r\nConnection: close\r\n\r\n{}");
            RommApi.Reply r = RommApi.friend("http://127.0.0.1:" + friend.getLocalPort(), null, "POST", "/api/auth/device/token", "{\"device_code\":\"x\"}");
            T.eq((Object) 200, (Object) r.code, "answered");
            Thread.sleep(100);
            T.no(heard.get(0).toLowerCase(java.util.Locale.ROOT).contains("authorization:"), "no sign-in of any kind");
        }
    }

    /** In the source: a friend's key is handed to RommApi.friend only, and Friends never reaches into Auth's sign-in. */
    public static void testFriendsSendsKeysThroughTheOneDoor() throws Exception {
        String src = new String(Files.readAllBytes(new java.io.File(T.repo(), "app/java/com/yosemite/arcade/Friends.java").toPath()), StandardCharsets.UTF_8);
        for (String line : src.split("\n")) {
            String l = line.trim();
            if (l.startsWith("//") || l.startsWith("*") || l.startsWith("/*")) continue;
            boolean ownCall = l.contains("RommApi.call(") || l.contains("RommApi.json(") || l.contains("RommApi.array(") || l.contains("RommApi.form(");
            if (ownCall) {
                T.no(l.contains(".key") || l.contains(", key"), "a key beside this device's own sign-in: " + l);
                T.yes(l.contains("base + \"/api/") && !l.contains("f.base") && !l.contains("link.base") && !l.contains("old.base"),
                        "this device's own sign-in goes to its own server only: " + l);
            }
            T.no(l.contains("Auth.SignIn") || l.contains("Auth.replace") || l.contains("Auth.apply") || l.contains("Store(c).token") || l.contains("setToken"),
                    "Friends never touches this device's sign-in: " + l);
        }
        T.yes(src.contains("RommApi.friend(f.base, f.key"), "a friend's key goes to that friend's own address");
    }

    private static void serve(final ServerSocket s, final List<String> heard, final String answer) {
        Thread t = new Thread(() -> {
            try {
                while (true) {
                    try (Socket c = s.accept()) {
                        c.setSoTimeout(2000);
                        InputStream in = c.getInputStream();
                        StringBuilder sb = new StringBuilder();
                        int b;
                        while ((b = in.read()) >= 0) { sb.append((char) b); if (sb.length() > 4 && sb.substring(sb.length() - 4).equals("\r\n\r\n")) break; }
                        synchronized (heard) { heard.add(sb.toString()); }
                        OutputStream out = c.getOutputStream();
                        out.write(answer.getBytes(StandardCharsets.US_ASCII));
                        out.flush();
                    }
                }
            } catch (Exception closed) { }
        });
        t.setDaemon(true);
        t.start();
    }
}
