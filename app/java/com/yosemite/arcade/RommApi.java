package com.yosemite.arcade;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;

/**
 * The one way Yosemite Arcade talks to RomM's API (and the stream server's small session API): every request gets
 * this TV's sign-in ({@link Auth}: cookies, CSRF header, code sign-in token), the same timeouts and the same
 * handling of answers. Screens and helpers (Library, HomeData, StreamSession, sign-in) all call through here,
 * so a RomM change is fixed in one place. Never on the main thread.
 */
final class RommApi {

    private RommApi() { }

    /** An answer: code 0 means no answer at all (no network, timed out). */
    static final class Reply {
        final int code;
        final String body;
        Reply(int code, String body) { this.code = code; this.body = body == null ? "" : body; }
        boolean ok() { return code >= 200 && code < 300; }
        /** The body as an object ({} when it isn't one). */
        JSONObject json() { try { return new JSONObject(body); } catch (Exception e) { return new JSONObject(); } }
        /** The body as a list: a JSON array, or a paged answer's "items" (null when it's neither). */
        JSONArray array() { return items(body); }
    }

    static Reply get(String url) { return call("GET", url, null, 15_000); }

    static Reply call(String method, String url, String json) { return call(method, url, json, 10_000); }

    static Reply call(String method, String url, String json, int readTimeoutMs) {
        HttpURLConnection c = null;
        try {
            c = open(url, 5000, readTimeoutMs);
            c.setRequestMethod(method);
            c.setRequestProperty("Accept", "application/json");
            if (json != null) {
                c.setDoOutput(true);
                c.setRequestProperty("Content-Type", "application/json");
                try (OutputStream o = c.getOutputStream()) { o.write(json.getBytes(StandardCharsets.UTF_8)); }
            }
            int code = c.getResponseCode();
            InputStream in = code >= 400 ? c.getErrorStream() : c.getInputStream();
            return new Reply(code, in == null ? "" : Romm.read(in));
        } catch (Exception e) {
            return new Reply(0, e.getMessage());
        } finally {
            if (c != null) c.disconnect();
        }
    }

    /** POST of plain form fields as multipart/form-data (RomM endpoints that take a form, like a new collection). */
    static Reply form(String url, java.util.Map<String, String> fields) {
        HttpURLConnection c = null;
        try {
            String b = "arcadetv" + Long.toHexString(System.nanoTime());
            StringBuilder sb = new StringBuilder();
            for (java.util.Map.Entry<String, String> e : fields.entrySet()) {
                sb.append("--").append(b).append("\r\nContent-Disposition: form-data; name=\"").append(e.getKey())
                        .append("\"\r\n\r\n").append(e.getValue()).append("\r\n");
            }
            sb.append("--").append(b).append("--\r\n");
            c = open(url, 5000, 15_000);
            c.setRequestMethod("POST");
            c.setRequestProperty("Accept", "application/json");
            c.setDoOutput(true);
            c.setRequestProperty("Content-Type", "multipart/form-data; boundary=" + b);
            try (OutputStream o = c.getOutputStream()) { o.write(sb.toString().getBytes(StandardCharsets.UTF_8)); }
            int code = c.getResponseCode();
            InputStream in = code >= 400 ? c.getErrorStream() : c.getInputStream();
            return new Reply(code, in == null ? "" : Romm.read(in));
        } catch (Exception e) {
            return new Reply(0, e.getMessage());
        } finally {
            if (c != null) c.disconnect();
        }
    }

    /** Downloads url into a file; true on a 200 with the whole body written. */
    static boolean download(String url, java.io.File to, int readMs) {
        HttpURLConnection c = null;
        try {
            c = open(url, 5000, readMs);
            if (c.getResponseCode() != 200) return false;
            try (InputStream in = c.getInputStream(); OutputStream o = new java.io.FileOutputStream(to)) {
                byte[] buf = new byte[64 * 1024];
                for (int n; (n = in.read(buf)) > 0; ) o.write(buf, 0, n);
            }
            return true;
        } catch (Exception e) {
            return false;
        } finally {
            if (c != null) c.disconnect();
        }
    }

    /**
     * A part of a download: range "bytes=-65536" (the last 64 KB) or "bytes=100-199". Returns
     * Object[]{byte[] bytes, Long total size, Boolean partial}, or null. A server that sends the whole file instead is accepted up to maxBytes.
     */
    static Object[] range(String url, String range, int maxBytes) {
        HttpURLConnection c = null;
        try {
            c = open(url, 5000, 15_000);
            c.setRequestProperty("Range", range);
            int code = c.getResponseCode();
            long total;
            if (code == 206) {
                String cr = c.getHeaderField("Content-Range"); // bytes a-b/total
                int slash = cr == null ? -1 : cr.lastIndexOf('/');
                total = slash < 0 ? -1 : Long.parseLong(cr.substring(slash + 1).trim());
            } else if (code == 200) {
                total = c.getContentLengthLong();
                if (total < 0 || total > maxBytes) return null;
            } else return null;
            if (total < 0) return null;
            java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
            try (InputStream in = c.getInputStream()) {
                byte[] buf = new byte[16 * 1024];
                for (int n; (n = in.read(buf)) > 0; ) {
                    out.write(buf, 0, n);
                    if (out.size() > maxBytes) return null;
                }
            }
            return new Object[]{out.toByteArray(), total, code == 206};
        } catch (Exception e) {
            return null;
        } finally {
            if (c != null) c.disconnect();
        }
    }

    /** PUT of one file as multipart/form-data field `field`, streamed from disk (big save archives). */
    static Reply putFile(String url, String field, String fileName, java.io.File file, int readMs) {
        HttpURLConnection c = null;
        try {
            String b = "arcadetv" + Long.toHexString(System.nanoTime());
            byte[] head = ("--" + b + "\r\nContent-Disposition: form-data; name=\"" + field + "\"; filename=\""
                    + fileName.replace("\"", "") + "\"\r\nContent-Type: application/octet-stream\r\n\r\n").getBytes(StandardCharsets.UTF_8);
            byte[] tail = ("\r\n--" + b + "--\r\n").getBytes(StandardCharsets.UTF_8);
            c = open(url, 5000, readMs);
            c.setRequestMethod("PUT");
            c.setRequestProperty("Accept", "application/json");
            c.setDoOutput(true);
            c.setRequestProperty("Content-Type", "multipart/form-data; boundary=" + b);
            c.setFixedLengthStreamingMode((long) head.length + file.length() + tail.length);
            try (OutputStream o = c.getOutputStream(); InputStream in = new java.io.FileInputStream(file)) {
                o.write(head);
                byte[] buf = new byte[64 * 1024];
                for (int n; (n = in.read(buf)) > 0; ) o.write(buf, 0, n);
                o.write(tail);
            }
            int code = c.getResponseCode();
            InputStream in = code >= 400 ? c.getErrorStream() : c.getInputStream();
            return new Reply(code, in == null ? "" : Romm.read(in));
        } catch (Exception e) {
            return new Reply(0, e.getMessage());
        } finally {
            if (c != null) c.disconnect();
        }
    }

    /**
     * A connection with this TV's sign-in on it (for downloads: pictures, manuals). Spaces go out encoded: RomM's
     * cover addresses carry a date with a space (?ts=2026-09-21 23:11:12), some devices send it as it is, and RomM
     * answers 400.
     */
    static HttpURLConnection open(String url, int connectMs, int readMs) throws java.io.IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(url.replace(" ", "%20")).openConnection();
        c.setConnectTimeout(connectMs);
        c.setReadTimeout(readMs);
        Auth.apply(c, url);
        return c;
    }

    /** Who a code sign-in belongs to: asked with that token alone, without the website sign-in this TV may also
     *  hold (RomM goes by the website sign-in first). null when RomM doesn't say.
     *  Opens its own connection on purpose: open() would add the cookies, and those would answer instead. */
    static String userOf(String base, String token) {
        HttpURLConnection c = null;
        try {
            c = (HttpURLConnection) new URL(base + "/api/users/me").openConnection();
            c.setConnectTimeout(5000);
            c.setReadTimeout(10_000);
            c.setRequestProperty("Accept", "application/json");
            c.setRequestProperty("Authorization", "Bearer " + token);
            if (c.getResponseCode() != 200) return null;
            String n = str(new JSONObject(Romm.read(c.getInputStream())), "username");
            return n.isEmpty() ? null : n;
        } catch (Exception e) {
            return null;
        } finally {
            if (c != null) c.disconnect();
        }
    }

    /** The body of a 200 answer, else null. */
    static String text(String url) {
        Reply r = get(url);
        return r.code == 200 ? r.body : null;
    }

    static JSONObject json(String url) {
        try { String s = text(url); return s == null ? null : new JSONObject(s); } catch (Exception e) { return null; }
    }

    /** A JSON array, or a paged answer's "items"; null when the request failed. */
    static JSONArray array(String url) {
        String s = text(url);
        return s == null ? null : items(s);
    }

    static JSONArray items(String body) {
        try {
            Object v = new org.json.JSONTokener(body).nextValue();
            if (v instanceof JSONArray) return (JSONArray) v;
            if (v instanceof JSONObject) return ((JSONObject) v).optJSONArray("items");
        } catch (Exception ignored) { }
        return null;
    }

    /** A text field; "" when missing or JSON null (org.json's optString would say "null"). */
    static String str(JSONObject o, String key) {
        return o == null || o.isNull(key) ? "" : o.optString(key, "");
    }

    /** A text field, or fallback when it is missing, JSON null or empty (Android's optString(key, fallback)
     *  answers "null" for a JSON null and never uses the fallback). Server text is read through str. */
    static String str(JSONObject o, String key, String fallback) {
        String v = str(o, key);
        return v.isEmpty() ? fallback : v;
    }

    /** One cookie's value out of a Cookie header, or null. */
    static String cookie(String header, String name) {
        if (header == null) return null;
        for (String part : header.split(";")) {
            String p = part.trim();
            if (p.startsWith(name + "=")) return p.substring(name.length() + 1);
        }
        return null;
    }
}
