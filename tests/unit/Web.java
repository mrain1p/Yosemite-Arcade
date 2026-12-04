package com.yosemite.arcade;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.net.InetSocketAddress;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Test helper (not a test): a web server on this PC only (127.0.0.1, a free port, the JDK's own), for app code
 * whose logic sits right behind an HTTP request. Remembers what was asked for.
 *
 *   try (Web web = new Web(x -> Web.file(x, bytes, "application/zip", true))) { ... web.base ... web.asked ... }
 */
final class Web implements AutoCloseable {

    interface Page { void answer(HttpExchange x) throws Exception; }

    final String base;                                                    // "http://127.0.0.1:PORT"
    /** One line per request: "GET /path?raw=query" plus " Range: ..." when the request had one. */
    final List<String> asked = Collections.synchronizedList(new ArrayList<String>());
    private final HttpServer server;

    Web(Page page) throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", x -> {
            String range = x.getRequestHeaders().getFirst("Range");
            asked.add(x.getRequestMethod() + " " + x.getRequestURI().getRawPath()
                    + (x.getRequestURI().getRawQuery() == null ? "" : "?" + x.getRequestURI().getRawQuery())
                    + (range == null ? "" : " Range: " + range));
            try { page.answer(x); } catch (Exception e) { throw new java.io.IOException(e); } finally { x.close(); }
        });
        server.start();
        base = "http://127.0.0.1:" + server.getAddress().getPort();
    }

    @Override public void close() { server.stop(0); }

    static void send(HttpExchange x, int code, String type, byte[] body) throws Exception {
        if (type != null) x.getResponseHeaders().set("Content-Type", type);
        x.sendResponseHeaders(code, body.length == 0 ? -1 : body.length);
        if (body.length > 0) x.getResponseBody().write(body);
    }

    /** A file download. ranges: answers "Range: bytes=-N" and "bytes=A-B" with 206 like RomM; else always the whole file. */
    static void file(HttpExchange x, byte[] all, String type, boolean ranges) throws Exception {
        String r = x.getRequestHeaders().getFirst("Range");
        if (!ranges || r == null || !r.startsWith("bytes=")) { send(x, 200, type, all); return; }
        String[] p = r.substring(6).split("-", 2);
        int from, to;
        if (p[0].isEmpty()) { from = Math.max(0, all.length - Integer.parseInt(p[1])); to = all.length - 1; }
        else { from = Integer.parseInt(p[0]); to = p[1].isEmpty() ? all.length - 1 : Math.min(all.length - 1, Integer.parseInt(p[1])); }
        x.getResponseHeaders().set("Content-Range", "bytes " + from + "-" + to + "/" + all.length);
        send(x, 206, type, java.util.Arrays.copyOfRange(all, from, to + 1));
    }
}
