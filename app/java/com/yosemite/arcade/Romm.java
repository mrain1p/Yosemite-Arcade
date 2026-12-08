package com.yosemite.arcade;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Talks to a RomM server's public heartbeat (/api/heartbeat) to tell whether an
 * address is a RomM server, and normalises whatever the user typed into a base
 * URL. Blocking calls: run off the main thread.
 */
final class Romm {

    static final class Probe {
        String base;            // normalised base URL that answered
        boolean reachable;      // something answered HTTP
        boolean isRomm;         // ...and it was RomM
        String version = "";
        String fingerprint = ""; // version + platform list: recognises the same server at another address
        boolean passwordLogin = true;
        boolean oidc;
        String error;           // plain-language reason when not usable
    }

    private Romm() { }

    /** Strip whitespace and trailing slashes; keep any sub-path (RomM behind /romm etc.). */
    static String clean(String input) {
        String s = input == null ? "" : input.trim();
        while (s.endsWith("/")) s = s.substring(0, s.length() - 1);
        // scheme and host are case-insensitive: store them lowercase; keep any path as typed
        int start = s.indexOf("://") >= 0 ? s.indexOf("://") + 3 : 0;
        int slash = s.indexOf('/', start);
        int end = slash < 0 ? s.length() : slash;
        return s.substring(0, end).toLowerCase(Locale.US) + s.substring(end);
    }

    /** What a server leaves out while none of its addresses is https. One wording, wherever its addresses show. */
    static final String NO_HTTPS = "No https address yet: playing away from home, streamed games, and a few bigger "
            + "systems in the browser usually need one.";

    static boolean isHttps(String address) {
        return address != null && address.toLowerCase(Locale.US).startsWith("https://");
    }

    static boolean hasScheme(String s) {
        String l = s.toLowerCase(Locale.US);
        return l.startsWith("http://") || l.startsWith("https://");
    }

    /** Addresses to try, best first: https for internet names, http first on the home network. */
    static List<String> candidates(String input) {
        String s = clean(input);
        List<String> out = new ArrayList<>();
        if (s.isEmpty()) return out;
        if (hasScheme(s)) { out.add(s); return out; }
        String host = host("http://" + s);
        if (isLocalHost(host)) { out.add("http://" + s); out.add("https://" + s); }
        else { out.add("https://" + s); out.add("http://" + s); }
        return out;
    }

    /** Private IPv4, localhost, single-label names and home-network suffixes. */
    static boolean isLocalHost(String host) {
        if (host == null) return false;
        String h = host.toLowerCase(Locale.US);
        if (h.equals("localhost") || !h.contains(".")) return true;
        if (h.endsWith(".local") || h.endsWith(".lan") || h.endsWith(".home") || h.endsWith(".internal")
                || h.endsWith(".home.arpa")) return true;
        String[] p = h.split("\\.");
        if (p.length != 4) return false;
        try {
            int a = Integer.parseInt(p[0]), b = Integer.parseInt(p[1]);
            for (String x : p) Integer.parseInt(x);
            return a == 10 || (a == 172 && b >= 16 && b <= 31) || (a == 192 && b == 168)
                    || a == 127 || (a == 100 && b >= 64 && b <= 127);
        } catch (NumberFormatException e) {
            return false;
        }
    }

    static boolean isLocalUrl(String base) {
        return base != null && isLocalHost(host(base));
    }

    /** Host part of a URL, or null. */
    static String host(String url) {
        try { return new java.net.URI(url).getHost(); } catch (Exception e) { return null; }
    }

    /** Try every candidate for what the user typed; first RomM wins. */
    static Probe resolve(String input) {
        Probe best = null;
        for (String c : candidates(input)) {
            Probe p = probe(c, 5000);
            if (p.isRomm) return p;
            if (best == null || (p.reachable && !best.reachable)) best = p;
        }
        if (best == null) {
            best = new Probe();
            best.error = "Enter an address, like romm.example.com or 192.168.1.20:8080.";
        }
        return best;
    }

    /** One heartbeat request against a base URL. */
    static Probe probe(String base, int timeoutMs) {
        Probe p = new Probe();
        p.base = clean(base);
        HttpURLConnection c = null;
        try {
            URL url = new URL(p.base + "/api/heartbeat");
            for (int hop = 0; hop < 3; hop++) {
                c = (HttpURLConnection) url.openConnection();
                c.setConnectTimeout(timeoutMs);
                c.setReadTimeout(timeoutMs);
                c.setInstanceFollowRedirects(false);
                c.setRequestProperty("Accept", "application/json");
                int code = c.getResponseCode();
                if (code >= 300 && code < 400 && c.getHeaderField("Location") != null) {
                    // e.g. http -> https: follow, and remember where the server really lives
                    URL next = new URL(url, c.getHeaderField("Location"));
                    c.disconnect();
                    String path = next.getPath();
                    if (path.endsWith("/api/heartbeat")) {
                        p.base = clean(next.getProtocol() + "://" + next.getAuthority()
                                + path.substring(0, path.length() - "/api/heartbeat".length()));
                    }
                    url = next;
                    continue;
                }
                p.reachable = true;
                if (code != 200) { p.error = "Found a web server there, but it isn't RomM."; return p; }
                JSONObject hb = new JSONObject(read(c.getInputStream()));
                JSONObject sys = hb.optJSONObject("SYSTEM");
                if (sys == null || sys.optString("VERSION").isEmpty()) {
                    p.error = "Found a web server there, but it isn't RomM.";
                    return p;
                }
                p.isRomm = true;
                p.version = sys.optString("VERSION");
                JSONObject fe = hb.optJSONObject("FRONTEND");
                p.passwordLogin = fe == null || !fe.optBoolean("DISABLE_USERPASS_LOGIN", false);
                JSONObject oidc = hb.optJSONObject("OIDC");
                p.oidc = oidc != null && oidc.optBoolean("ENABLED", false);
                JSONObject fs = hb.optJSONObject("FILESYSTEM");
                JSONArray plats = fs == null ? null : fs.optJSONArray("FS_PLATFORMS");
                p.fingerprint = p.version + "|" + (plats == null ? "" : Integer.toHexString(plats.toString().hashCode()));
                return p;
            }
            p.error = "That address keeps redirecting.";
        } catch (javax.net.ssl.SSLException e) {
            p.reachable = true;
            p.error = "The server's security certificate isn't trusted.";
        } catch (java.net.UnknownHostException e) {
            p.error = "That name couldn't be found. Check the spelling.";
        } catch (java.net.SocketTimeoutException | java.net.ConnectException e) {
            p.error = "Nothing answered at that address.";
        } catch (Exception e) {
            p.error = "Couldn't connect (" + e.getClass().getSimpleName() + ").";
        } finally {
            if (c != null) c.disconnect();
        }
        return p;
    }

    static String read(InputStream in) throws Exception {
        try (InputStream is = in) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = is.read(buf)) > 0) {
                out.write(buf, 0, n);
                if (out.size() > 24_000_000) throw new java.io.IOException("answer too big"); // never half a JSON
            }
            return out.toString("UTF-8");
        }
    }

    /** scheme://host[:port] of a base URL (for cookies and script origin rules). */
    static String origin(String base) {
        try {
            java.net.URI u = new java.net.URI(base);
            if (u.getScheme() == null || u.getHost() == null) return null;
            return u.getScheme() + "://" + u.getHost() + (u.getPort() > 0 ? ":" + u.getPort() : "");
        } catch (Exception e) {
            return null;
        }
    }

    /** Short display form: host[:port][/path]. */
    static String shortForm(String base) {
        if (base == null) return "";
        return base.replaceFirst("^https?://", "");
    }

    /** RomM's version as the server cards show it: "4.2" of "4.2.1" (as it is when it doesn't start that way; "" for none). */
    static String shortVersion(String v) {
        if (v == null || v.isEmpty()) return "";
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("^(\\d+\\.\\d+)").matcher(v);
        return m.find() ? m.group(1) : v;
    }
}
