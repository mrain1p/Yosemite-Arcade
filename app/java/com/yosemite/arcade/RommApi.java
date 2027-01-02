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
 * handling of answers. Screens and helpers (Library, RommPictures, StreamSession, sign-in) all call through here,
 * so a RomM change is fixed in one place. Never on the main thread.
 */
final class RommApi {

    private RommApi() { }

    /** An answer: code 0 means no answer at all (no network, timed out). */
    static final class Reply {
        final int code;
        final String body;
        /** RomM handed out a CSRF cookie with this answer, and it was kept (keepCsrf). */
        boolean csrfKept;
        Reply(int code, String body) { this.code = code; this.body = body == null ? "" : body; }
        boolean ok() { return code >= 200 && code < 300; }
        /** RomM turned a change down at its CSRF check: no sign-in token went with it, and the website sign-in's
         *  CSRF cookie was missing, stale or doubled on this address. Nothing was done. */
        boolean csrf() { return code == 403 && body.contains(CSRF_REFUSED); }
        /** Not signed in (any more). */
        boolean signedOut() { return code == 401; }
        /** Signed in, but this account (or this sign-in's scopes) may not do it. */
        boolean forbidden() { return code == 403 && !csrf(); }
        /** The body as an object ({} when it isn't one). */
        JSONObject json() { try { return new JSONObject(body); } catch (Exception e) { return new JSONObject(); } }
        /** The body as a list: a JSON array, or a paged answer's "items" (null when it's neither). */
        JSONArray array() { return items(body); }
    }

    /** The body of RomM's CSRF refusal (a 403 before the request is looked at). */
    static final String CSRF_REFUSED = "CSRF token verification failed";

    static Reply get(String url) { return call("GET", url, null, 15_000); }

    static Reply call(String method, String url, String json) { return call(method, url, json, 10_000); }

    /**
     * A list of games asked for without the extras its screen doesn't read. RomM's list call adds them unless told
     * not to: the A to Z positions (`with_char_index`) and every provider's raw data per game
     * (`with_provider_metadata`, RomM 5.5+; most of the answer's size, and an older RomM ignores the switch). A
     * caller that reads one names it in its address (`withProviders`, or `with_char_index=` itself) and is left as
     * it is. Only the list (`/api/roms?...`), never one game or another call. `with_rom_id_index` stays as RomM has
     * it: turning it off made deeper pages slower on the server (design/backlog.md, 2026-12-07).
     */
    static String lean(String url) {
        int q = url == null ? -1 : url.indexOf('?');
        if (q < 9 || !url.regionMatches(q - 9, "/api/roms", 0, 9)) return url;
        StringBuilder b = new StringBuilder(url);
        for (String name : new String[]{"with_char_index", "with_provider_metadata"}) {
            if (url.indexOf(name + "=", q) >= 0) continue;
            char last = b.charAt(b.length() - 1);
            if (last != '?' && last != '&') b.append('&');
            b.append(name).append("=false");
        }
        return b.toString();
    }

    /** The same list with each provider's raw data (LaunchBox's player count, IGDB's rating), for a screen that reads it. */
    static String withProviders(String url) {
        return url + (url.indexOf('?') < 0 ? "?" : url.endsWith("?") || url.endsWith("&") ? "" : "&") + "with_provider_metadata=true";
    }

    static Reply call(String method, String url, String json, int readTimeoutMs) { return call(method, url, json, readTimeoutMs, false); }

    /**
     * unrepeated: the body is sent with its length up front, which stops Android from sending the whole request a
     * second time by itself when the connection drops before the answer (it does that silently for a buffered body).
     * For calls RomM must never get twice without the app knowing: a second Save and quit that arrives while the first
     * is still saving is answered "not saved, freed" at once (review 2026-12-26, 3). The app's own tries stay its own.
     */
    static Reply call(String method, String url, String json, int readTimeoutMs, boolean unrepeated) {
        if ("GET".equals(method)) url = lean(url);
        Reply r = callOnce(method, url, json, readTimeoutMs, unrepeated);
        return freshCsrf(method, url, r) ? callOnce(method, url, json, readTimeoutMs, unrepeated) : r;
    }

    private static Reply callOnce(String method, String url, String json, int readTimeoutMs, boolean unrepeated) {
        HttpURLConnection c = null;
        try {
            if ("GET".equals(method) && json == null) {
                c = get(url, 5000, readTimeoutMs, x -> x.setRequestProperty("Accept", "application/json"));
                return answer(c, url);
            }
            c = open(url, 5000, readTimeoutMs);
            c.setRequestMethod(method);
            c.setRequestProperty("Accept", "application/json");
            if (json != null) {
                c.setDoOutput(true);
                c.setRequestProperty("Content-Type", "application/json");
                byte[] body = json.getBytes(StandardCharsets.UTF_8);
                if (unrepeated) c.setFixedLengthStreamingMode(body.length);
                try (OutputStream o = c.getOutputStream()) { o.write(body); }
            }
            return answer(c, url);
        } catch (Exception e) {
            noAnswer(method, url, e);
            return new Reply(0, e.getMessage());
        } finally {
            if (c != null) c.disconnect();
        }
    }

    /** The kinds of "no answer" the event log has had this run (each said once: an offline TV would fill it otherwise). */
    private static final java.util.Set<String> NO_ANSWER_KINDS = java.util.Collections.synchronizedSet(new java.util.HashSet<String>());

    /**
     * A call that got no answer becomes code 0 whatever went wrong (a certificate refused, a bad address, a timeout, a
     * network call on the main thread): the event log names the kind, the first time each comes. CL-C5
     */
    /** The kind of the latest "no answer" and when (elapsedRealtime), for the words a player reads (Reach.cause). */
    static volatile String lastNoAnswer = "";
    static volatile long lastNoAnswerAt;

    private static void noAnswer(String method, String url, Exception e) {
        String kind = e.getClass().getSimpleName();
        Throwable why = e.getCause();
        lastNoAnswer = why instanceof java.security.cert.CertificateException || why instanceof java.security.cert.CertPathValidatorException
                ? "CertificateException" : kind;
        lastNoAnswerAt = android.os.SystemClock.elapsedRealtime();
        if (NO_ANSWER_KINDS.add(kind)) Auth.note(DebugLog.EVENT, "RomM call with no answer, first " + kind + " this run ("
                + method + " " + path(url) + "): " + e.getMessage());
    }

    /** POST of plain form fields as multipart/form-data (RomM endpoints that take a form, like a new collection). */
    static Reply form(String url, java.util.Map<String, String> fields) { return form("POST", url, fields); }

    /** The same with PUT (RomM's own account settings: PUT /api/users/{id}). */
    static Reply form(String method, String url, java.util.Map<String, String> fields) {
        Reply r = formOnce(method, url, fields);
        return freshCsrf(method, url, r) ? formOnce(method, url, fields) : r;
    }

    private static Reply formOnce(String method, String url, java.util.Map<String, String> fields) {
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
            c.setRequestMethod(method);
            c.setRequestProperty("Accept", "application/json");
            c.setDoOutput(true);
            c.setRequestProperty("Content-Type", "multipart/form-data; boundary=" + b);
            try (OutputStream o = c.getOutputStream()) { o.write(sb.toString().getBytes(StandardCharsets.UTF_8)); }
            return answer(c, url);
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
            c = get(url, 5000, readMs, null);
            if (c.getResponseCode() != 200) return false;
            long want = c.getContentLengthLong(), got = 0;
            try (InputStream in = c.getInputStream(); OutputStream o = new java.io.FileOutputStream(to)) {
                byte[] buf = new byte[64 * 1024];
                for (int n; (n = in.read(buf)) > 0; ) { o.write(buf, 0, n); got += n; }
            }
            // a body cut short (the server said how long it is) is no file: a save put back from it would be broken
            // (review L24; Android usually throws on its own, but not always behind a proxy)
            return wholeBody(want, got);
        } catch (Exception e) {
            return false;
        } finally {
            if (c != null) c.disconnect();
        }
    }

    /** Whether a download got its whole body: the length the server named, or any length when it named none. */
    static boolean wholeBody(long named, long got) { return named < 0 || named == got; }

    /**
     * A part of a download: range "bytes=-65536" (the last 64 KB) or "bytes=100-199". Returns
     * Object[]{byte[] bytes, Long total size, Boolean partial}, or null. A server that sends the whole file instead is accepted up to maxBytes.
     */
    static Object[] range(String url, String range, int maxBytes) {
        HttpURLConnection c = null;
        try {
            c = get(url, 5000, 15_000, x -> x.setRequestProperty("Range", range));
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
        // the file is opened again for a second try
        Reply r = putOnce(url, field, fileName, "application/octet-stream", file.length(), () -> new java.io.FileInputStream(file), readMs);
        return freshCsrf("PUT", url, r)
                ? putOnce(url, field, fileName, "application/octet-stream", file.length(), () -> new java.io.FileInputStream(file), readMs) : r;
    }

    /** PUT of a few bytes as multipart/form-data field `field` of that type (a save's picture: "image/jpeg"). */
    static Reply putBytes(String url, String field, String fileName, String type, byte[] bytes, int readMs) {
        Reply r = putOnce(url, field, fileName, type, bytes.length, () -> new java.io.ByteArrayInputStream(bytes), readMs);
        return freshCsrf("PUT", url, r) ? putOnce(url, field, fileName, type, bytes.length, () -> new java.io.ByteArrayInputStream(bytes), readMs) : r;
    }

    private interface Body { InputStream open() throws java.io.IOException; }

    private static Reply putOnce(String url, String field, String fileName, String type, long length, Body body, int readMs) {
        HttpURLConnection c = null;
        try {
            String b = "arcadetv" + Long.toHexString(System.nanoTime());
            byte[] head = ("--" + b + "\r\nContent-Disposition: form-data; name=\"" + field + "\"; filename=\""
                    + fileName.replace("\"", "") + "\"\r\nContent-Type: " + type + "\r\n\r\n").getBytes(StandardCharsets.UTF_8);
            byte[] tail = ("\r\n--" + b + "--\r\n").getBytes(StandardCharsets.UTF_8);
            c = open(url, 5000, readMs);
            c.setRequestMethod("PUT");
            c.setRequestProperty("Accept", "application/json");
            c.setDoOutput(true);
            c.setRequestProperty("Content-Type", "multipart/form-data; boundary=" + b);
            c.setFixedLengthStreamingMode((long) head.length + length + tail.length);
            try (OutputStream o = c.getOutputStream(); InputStream in = body.open()) {
                o.write(head);
                byte[] buf = new byte[64 * 1024];
                for (int n; (n = in.read(buf)) > 0; ) o.write(buf, 0, n);
                o.write(tail);
            }
            return answer(c, url);
        } catch (Exception e) {
            return new Reply(0, e.getMessage());
        } finally {
            if (c != null) c.disconnect();
        }
    }

    /** Reads an answer, keeping a CSRF cookie RomM hands out (see keepCsrf). */
    private static Reply answer(HttpURLConnection c, String url) throws Exception {
        int code = c.getResponseCode();
        boolean kept = keepCsrf(c, url);
        InputStream in = code >= 400 ? c.getErrorStream() : c.getInputStream();
        Reply r = new Reply(code, in == null ? "" : Romm.read(in));
        r.csrfKept = kept;
        Auth.answered(url, code); // (a refused sign-in is noticed wherever it shows: review S4 / S5)
        return r;
    }

    /**
     * RomM gives a fresh romm_csrftoken cookie to any request that came without one. It goes into the shared
     * cookie store for that address, so the website sign-in's changes carry a matching pair from then on. Only
     * that cookie and a longer life for the session already held (keepSession: never a session the device doesn't
     * have, so a sign-out stays one), and only from the active server's own addresses.
     * True when one was kept.
     */
    private static boolean keepCsrf(HttpURLConnection c, String url) {
        if (!Auth.ours(url)) return false;
        String o = Romm.origin(url);
        java.util.Map<String, java.util.List<String>> h = c.getHeaderFields();
        if (o == null || h == null) return false;
        boolean kept = false;
        for (java.util.Map.Entry<String, java.util.List<String>> e : h.entrySet()) {
            if (e.getKey() == null || !e.getKey().equalsIgnoreCase("Set-Cookie") || e.getValue() == null) continue;
            for (String v : e.getValue()) {
                if (v != null && v.trim().startsWith("romm_csrftoken=")) {
                    android.webkit.CookieManager.getInstance().setCookie(o, v.trim());
                    kept = true;
                } else if (v != null && v.trim().startsWith("romm_session=")) keepSession(o, v.trim());
            }
        }
        return kept;
    }

    /**
     * RomM renews a live web sign-in with every answer: the same romm_session again, with its full life (14 days
     * unless the server says otherwise). Kept, so a sign-in used here lasts as long as it does at RomM: thrown away,
     * the device's cookie ran out 14 days after the sign-in however often it was used, and messages, parties and
     * in-browser games stopped while the library went on by its token. Only ever the session this device already
     * holds for that address (its life is all that changes): never another one, never RomM's clearing of it, and
     * never after a sign-out here took it away, which is why the look and the set are one step under Auth.WHO.
     */
    private static void keepSession(String origin, String setCookie) {
        String got = cookie(setCookie.split(";", 2)[0], "romm_session");
        if (got == null || got.isEmpty()) return;
        synchronized (Auth.WHO) {
            android.webkit.CookieManager cm = android.webkit.CookieManager.getInstance();
            if (got.equals(cookie(cm.getCookie(origin), "romm_session"))) cm.setCookie(origin, setCookie);
        }
    }

    /**
     * A change RomM refused at its CSRF check was never carried out, so it is safe to ask once more after the
     * pair is mended: this address's CSRF cookie is dropped, RomM's public heartbeat hands out a new one (kept by
     * keepCsrf), and true says "ask again". Only for the active server's own addresses, never for the sign-in itself.
     */
    static boolean freshCsrf(String method, String url, Reply r) {
        if (r == null || !r.csrf() || "GET".equals(method) || url.contains("/api/login") || !Auth.ours(url)) return false;
        String o = Romm.origin(url);
        if (o == null) return false;
        android.webkit.CookieManager cm = android.webkit.CookieManager.getInstance();
        cm.setCookie(o, "romm_csrftoken=; Path=/; Max-Age=0");
        Reply hb = callOnce("GET", o + "/api/heartbeat", null, 10_000, false);
        // only a cookie RomM handed out now counts: another copy of the old one (set for a second scope of this
        // address, which the delete above doesn't reach) made the heartbeat carry one, and then RomM hands out none
        boolean got = hb.csrfKept;
        Auth.note(DebugLog.NETWORK, "RomM refused a change at its CSRF check (" + method + " " + path(url) + "); "
                + (got ? "got a fresh CSRF cookie, asking once more" : "no fresh CSRF cookie (heartbeat " + hb.code + "), not asked again"));
        return got;
    }

    private static String path(String url) {
        try { return new URL(url).getPath(); } catch (Exception e) { return "?"; }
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
        // never followed by Android itself: it sends the Cookie and x-csrftoken set here on to whatever host a
        // forward names (only Authorization is taken off), and the sign-in goes to the server's own addresses
        // only (rule 2; review 2026-12-24, 17). A GET follows by hand (get); anything else takes the 30x as its answer.
        c.setInstanceFollowRedirects(false);
        Auth.apply(c, url);
        return c;
    }

    /** What a GET puts on its connection before it is sent (Accept, Range, If-None-Match); may be null. */
    interface Prep { void on(HttpURLConnection c) throws java.io.IOException; }

    /**
     * A GET that follows forwards by hand, at most 4: each hop is a new connection signed by Auth.apply for the
     * address it goes to, so another host gets none of this server's sign-in. Returns the answered connection
     * (the caller disconnects it); a forward with no address, or the fifth, is returned as it is.
     */
    static HttpURLConnection get(String url, int connectMs, int readMs, Prep prep) throws java.io.IOException {
        String u = url;
        for (int hop = 0; ; hop++) {
            HttpURLConnection c = open(u, connectMs, readMs);
            if (prep != null) prep.on(c);
            int code = c.getResponseCode();
            String to = forward(code) && hop < 4 ? c.getHeaderField("Location") : null;
            if (to == null || to.isEmpty()) return c;
            c.disconnect();
            u = new URL(new URL(u.replace(" ", "%20")), to).toString();
        }
    }

    /** An answer that names another address for the same GET. */
    static boolean forward(int code) { return code == 301 || code == 302 || code == 303 || code == 307 || code == 308; }

    /** Who a code sign-in belongs to: asked with that token alone, without the website sign-in this TV may also
     *  hold (RomM goes by the website sign-in first). null when RomM doesn't say.
     *  Opens its own connection on purpose: open() would add the cookies, and those would answer instead. */
    static String userOf(String base, String token) {
        return me(base, "Authorization", "Bearer " + token);
    }

    /** Who this device's RomM website sign-in at base belongs to: asked with its cookies alone, without the device's
     *  token. null when there is none or RomM doesn't say. */
    static String webUserOf(String base) {
        String ck = android.webkit.CookieManager.getInstance().getCookie(base);
        if (ck == null || cookie(ck, "romm_session") == null || ck.indexOf('\r') >= 0 || ck.indexOf('\n') >= 0) return null;
        return me(base, "Cookie", ck);
    }

    /** /api/users/me's username, asked with this one sign-in header only. */
    private static String me(String base, String header, String value) {
        HttpURLConnection c = null;
        try {
            c = (HttpURLConnection) new URL(base + "/api/users/me").openConnection();
            c.setConnectTimeout(5000);
            c.setReadTimeout(10_000);
            c.setRequestProperty("Accept", "application/json");
            c.setRequestProperty(header, value);
            if (c.getResponseCode() != 200) return null;
            String n = str(new JSONObject(Romm.read(c.getInputStream())), "username");
            return n.isEmpty() ? null : n;
        } catch (Exception e) {
            return null;
        } finally {
            if (c != null) c.disconnect();
        }
    }

    /**
     * Ends a sign-in at RomM itself (Phase 5 X10), best effort, worker thread: the website session (POST /api/logout
     * with its cookies) and every token RomM bound to this device (device), revoked with that token itself (RomM lets
     * a token revoke itself, and me.write the rest of its own). Sign-out on the device never waits on this; a server
     * that doesn't answer keeps the sign-in until it runs out. True when RomM took the token's revocation.
     * keep: devices at RomM another server saved here is signed in as (Auth.endJob): their tokens are left.
     */
    static boolean endAtServer(String base, String token, String cookies, String device, java.util.Set<String> keep) {
        if (base == null) return false;
        if (cookies != null && cookies.indexOf('\r') < 0 && cookies.indexOf('\n') < 0 && cookie(cookies, "romm_session") != null) {
            String csrf = cookie(cookies, "romm_csrftoken");
            plain("POST", base + "/api/logout", "Cookie", cookies, csrf);
        }
        String mine = deviceRow(base, token, device);
        if (mine == null || keep.contains(mine)) return false;
        Reply tokens = plain("GET", base + "/api/client-tokens", "Authorization", "Bearer " + token, null);
        boolean any = false;
        try {
            org.json.JSONArray a = tokens.code == 200 ? new org.json.JSONArray(tokens.body) : null;
            for (int i = 0; a != null && i < a.length(); i++) {
                JSONObject t = a.optJSONObject(i);
                if (t == null || !mine.equals(t.optString("device_id"))) continue;
                int code = plain("DELETE", base + "/api/client-tokens/" + t.optLong("id"), "Authorization", "Bearer " + token, null).code;
                any |= code == 200 || code == 204;
            }
        } catch (Exception ignored) { }
        return any;
    }

    /** The id RomM files this device under for that token's person (a UUID: no two servers share one), or null. */
    static String deviceRow(String base, String token, String device) {
        if (base == null || token == null || device == null) return null;
        Reply devices = plain("GET", base + "/api/devices", "Authorization", "Bearer " + token, null);
        try {
            org.json.JSONArray a = devices.code == 200 ? new org.json.JSONArray(devices.body) : null;
            for (int i = 0; a != null && i < a.length(); i++) {
                JSONObject d = a.optJSONObject(i);
                if (d != null && device.equals(d.optString("client_device_identifier"))) { String id = str(d, "id"); return id.isEmpty() ? null : id; }
            }
        } catch (Exception ignored) { }
        return null;
    }

    /** One call with only this sign-in header (and the CSRF one for a cookie), no redirects followed. */
    private static Reply plain(String method, String url, String header, String value, String csrf) {
        HttpURLConnection c = null;
        try {
            c = (HttpURLConnection) new URL(url).openConnection();
            c.setInstanceFollowRedirects(false);
            c.setConnectTimeout(4000);
            c.setReadTimeout(8000);
            c.setRequestMethod(method);
            c.setRequestProperty("Accept", "application/json");
            c.setRequestProperty(header, value);
            if (csrf != null) c.setRequestProperty("x-csrftoken", csrf);
            if (method.equals("POST")) { c.setDoOutput(true); c.getOutputStream().close(); }
            int code = c.getResponseCode();
            String body = code == 200 ? Romm.read(c.getInputStream()) : "";
            return new Reply(code, body);
        } catch (Exception e) {
            return new Reply(-1, "");
        } finally {
            if (c != null) c.disconnect();
        }
    }

    // ---- a friend's server (Friends) -----------------------------------------------------------------------------
    // A friend on another RomM server gave this device a profile-only key on their account (FriendBook). It is a
    // sign-in to someone else's server, so it never goes near Auth: this is the one place it is sent from, with
    // nothing of this device's own sign-in beside it (no cookies, no CSRF pair, no token of ours), to the one origin
    // it was given for, and no forward is ever followed. Rule 2; check: AFriendsKeyGoesOnlyToThatFriendsServer.

    /**
     * The address a call to a friend's server goes to, or null when it must not go: origin is that friend's server
     * as kept (an origin in Romm.origin's spelling: https, or http for a home address), path one of RomM's API paths
     * with nothing in it that could name another host. The address made is checked again to be of that origin.
     */
    static String friendUrl(String origin, String path) {
        if (origin == null || path == null || !origin.equals(Romm.origin(origin))) return null;
        // https, plain http for a home address, or this device's own server at the address its person gave it (a key
        // on my own account is asked about there: the device's own sign-in travels the same way)
        if (!origin.startsWith("https://") && !(origin.startsWith("http://") && (Romm.isLocalUrl(origin) || Auth.ours(origin + "/")))) return null;
        if (!path.startsWith("/api/") || !path.matches("[A-Za-z0-9/_.~?&=%-]+") || path.contains("//") || path.contains("..")) return null;
        String url = origin + path;
        return origin.equals(Romm.origin(url)) ? url : null;
    }

    /**
     * One call to a friend's server: key (null: none, for collecting a pairing there) as its only sign-in.
     * Code 0: no answer, or an address this may not go to. Never on the main thread.
     */
    static Reply friend(String origin, String key, String method, String path, String json) {
        String url = friendUrl(origin, path);
        if (url == null || key != null && !key.matches("[A-Za-z0-9_.~-]{8,512}")) return new Reply(0, "not a friend's address");
        HttpURLConnection c = null;
        try {
            c = (HttpURLConnection) new URL(url).openConnection();
            c.setInstanceFollowRedirects(false);
            c.setConnectTimeout(5000);
            c.setReadTimeout(10_000);
            c.setRequestMethod(method);
            c.setRequestProperty("Accept", "application/json");
            if (key != null) c.setRequestProperty("Authorization", "Bearer " + key);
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

    /**
     * One cookie's value out of a Cookie header, or null. When the name is there twice (the same cookie set for
     * two scopes of one address), the last one: that is the one RomM (Starlette) reads, so the CSRF header the app
     * sends from it matches what RomM checks it against.
     */
    static String cookie(String header, String name) {
        if (header == null) return null;
        String v = null;
        for (String part : header.split(";")) {
            String p = part.trim();
            if (p.startsWith(name + "=")) v = p.substring(name.length() + 1);
        }
        return v;
    }
}
