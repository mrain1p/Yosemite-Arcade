package com.yosemite.arcade;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;

/**
 * Lan: the pieces the app's three little web pages share (phone controllers, phone sign-in, "join a friend"):
 * reading a request's head, finding a header, answering.
 */
public final class LanPagesReadARequestHead {

    private static final String HEAD = "POST /c0ffee/join HTTP/1.1\r\nHost: 192.168.0.20:41234\r\nContent-Length: 11\r\nUpgrade: WebSocket\r\n\r\n";

    public static void testTheHeadEndsAtTheEmptyLineAndTheBodyIsLeft() throws Exception {
        ByteArrayInputStream in = new ByteArrayInputStream((HEAD + "invite=abcd").getBytes(StandardCharsets.US_ASCII));
        T.eq(HEAD, Lan.readHead(in, 16384), "the head");
        byte[] body = new byte[11];
        T.eq(11, in.read(body), "the body is still there to read");
        T.eq("invite=abcd", new String(body, StandardCharsets.US_ASCII), "untouched");
    }

    /** A sender that never ends its head can't fill the TV's memory. */
    public static void testAHeadLongerThanAllowedIsRefused() throws Exception {
        StringBuilder junk = new StringBuilder("GET / HTTP/1.1\r\n");
        while (junk.length() < 5000) junk.append("X-Filler: aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa\r\n");
        T.eq(null, Lan.readHead(new ByteArrayInputStream(junk.toString().getBytes(StandardCharsets.US_ASCII)), 4096), "refused");
    }

    public static void testAConnectionThatClosesEarlyGivesWhatCame() throws Exception {
        T.eq("GET / HT", Lan.readHead(new ByteArrayInputStream("GET / HT".getBytes(StandardCharsets.US_ASCII)), 4096), "no empty line ever came");
    }

    public static void testHeadersAreFoundInAnyCase() {
        T.eq("WebSocket", Lan.header(HEAD, "upgrade"), "asked in lower case");
        T.eq("11", Lan.header(HEAD, "CONTENT-LENGTH"), "asked in capitals");
        T.eq("192.168.0.20:41234", Lan.header(HEAD, "Host"), "a value with a colon in it");
        T.eq("", Lan.header(HEAD, "Sec-WebSocket-Key"), "a header that isn't there");
    }

    public static void testContentLength() {
        T.eq(11, Lan.contentLength(HEAD), "given");
        T.eq(-1, Lan.contentLength("GET / HTTP/1.1\r\n\r\n"), "not given");
        T.eq(-1, Lan.contentLength("POST / HTTP/1.1\r\nContent-Length: lots\r\n\r\n"), "not a number");
    }

    /** Each answer is complete, closes the connection, and is never cached or framed by another page. */
    public static void testAnAnswerIsCompleteAndNeverCached() throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        Lan.respond(out, 200, "text/html; charset=utf-8", "<p>Grüße</p>");
        String all = new String(out.toByteArray(), StandardCharsets.UTF_8);
        int split = all.indexOf("\r\n\r\n");
        String head = all.substring(0, split + 4);
        T.yes(head.startsWith("HTTP/1.1 200 OK\r\n"), "status line");
        T.eq("text/html; charset=utf-8", Lan.header(head, "Content-Type"), "type");
        T.eq("<p>Grüße</p>".getBytes(StandardCharsets.UTF_8).length, Lan.contentLength(head), "length in bytes, not letters");
        T.eq("no-store", Lan.header(head, "Cache-Control"), "not cached");
        T.eq("DENY", Lan.header(head, "X-Frame-Options"), "not framed");
        T.eq("close", Lan.header(head, "Connection"), "one answer per connection");
        T.eq("<p>Grüße</p>", all.substring(split + 4), "the body");
    }

    public static void testAWrongSecretReads404() throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        Lan.respond(out, 404, "text/plain", "Not found");
        T.yes(new String(out.toByteArray(), StandardCharsets.US_ASCII).startsWith("HTTP/1.1 404 Not Found\r\n"), "status line");
    }

    /** The page's secret path: as many random bytes as asked for, in hex, new every time. */
    public static void testSecretsAreHexAndDiffer() {
        String a = Lan.secret(12), b = Lan.secret(12);
        T.yes(a.matches("[0-9a-f]{24}"), "12 bytes as 24 hex digits, was " + a);
        T.no(a.equals(b), "two secrets differ");
    }
}
