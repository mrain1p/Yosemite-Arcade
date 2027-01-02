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
        final java.util.Set<String> consoles = new java.util.TreeSet<>(); // its console folders (FS_PLATFORMS), lower case
        /** It named no consoles because nobody is signed in on this call (RomM 5.6 and newer: hidesConsoles). */
        boolean hidden;
        /** hidden: the ids of the saved servers whose own covers are there (Witness), which the consoles told before. */
        final java.util.Set<String> seenAs = new java.util.TreeSet<>();
        boolean passwordLogin = true;
        boolean oidc;
        String error;           // plain-language reason when not usable
        String movedTo;         // the other host the address forwards to (never followed, never the base), else null
    }

    private Romm() { }

    /**
     * Strip whitespace, any path and trailing slashes; scheme and host lowercase. RomM lives at its address's root
     * (every API call goes to the origin), so a path (a page's address pasted from a browser) is dropped rather than
     * probed there and lost later (SI-D8).
     */
    static String clean(String input) {
        String s = input == null ? "" : input.trim();
        int start = s.indexOf("://") >= 0 ? s.indexOf("://") + 3 : 0;
        int slash = s.indexOf('/', start);
        return (slash < 0 ? s : s.substring(0, slash)).toLowerCase(Locale.US);
    }

    /** What a server leaves out while none of its addresses is https. One wording, wherever its addresses show. */
    static final String NO_HTTPS = "No https address yet: playing away from home and a few bigger consoles in the "
            + "browser need one. At home, games stream on plain http through the server's proxy.";

    /**
     * True when RomM's website answers at url (200, a web page). A stream seat's path asked on RomM's own port gets
     * that: RomM serves its site for every path it doesn't know. A proxy in front of the seats answers otherwise
     * (401 without a game's token). Plain, no sign-in, no redirect followed. Not on the main thread.
     */
    static boolean websiteAt(String url) {
        HttpURLConnection c = null;
        try {
            c = (HttpURLConnection) new URL(url).openConnection();
            c.setConnectTimeout(3000);
            c.setReadTimeout(3000);
            c.setInstanceFollowRedirects(false);
            String type = c.getResponseCode() == 200 ? c.getContentType() : null;
            return type != null && type.toLowerCase(Locale.US).startsWith("text/html");
        } catch (Exception e) {
            return false;
        } finally {
            if (c != null) c.disconnect();
        }
    }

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
        try { return hostOf(new java.net.URI(url)); } catch (Exception e) { return null; }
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

    /**
     * One heartbeat request against a base URL. A redirect is followed only on the same host (http -> https, another
     * path): an address that forwards to another host is not RomM here (movedTo names it), so a password, an invite
     * or a new account never goes to a host the player didn't see.
     */
    static Probe probe(String base, int timeoutMs) {
        return probe(base, timeoutMs, false);
    }

    /**
     * The network search's heartbeat request (Discovery): whatever answers on the home network is a stranger, so a
     * redirect is followed only on the probed host (http -> https there), never to another address that would then be
     * listed as found here, and only what a heartbeat needs is read (SCAN_MAX_BYTES).
     */
    static Probe scanProbe(String base, int timeoutMs) {
        return probe(base, timeoutMs, true);
    }

    /** The most a heartbeat answer is read during the network search: RomM's is a few KB, its console list included. */
    static final int SCAN_MAX_BYTES = 64 * 1024;

    private static Probe probe(String base, int timeoutMs, boolean scan) {
        Probe p = new Probe();
        p.base = clean(base);
        HttpURLConnection c = null;
        try {
            URL url = new URL(p.base + "/api/heartbeat");
            final String probedHost = url.getHost();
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
                    if (scan && !probedHost.equalsIgnoreCase(next.getHost())) { // sent off the probed address: not RomM here
                        p.reachable = true;
                        p.error = "Found a web server there, but it isn't RomM.";
                        return p;
                    }
                    if (!probedHost.equalsIgnoreCase(next.getHost())) { // forwards to another host: the player names it, or it isn't used
                        p.reachable = true;
                        p.movedTo = next.getHost() == null || next.getHost().isEmpty() ? null
                                : next.getHost().toLowerCase(Locale.US) + (next.getPort() > 0 ? ":" + next.getPort() : "");
                        p.error = p.movedTo == null ? "Found a web server there, but it isn't RomM."
                                : "This address forwards to " + p.movedTo + ". Add that address instead.";
                        return p;
                    }
                    if (!scan && "https".equalsIgnoreCase(url.getProtocol()) && !"https".equalsIgnoreCase(next.getProtocol())) {
                        p.reachable = true; // (an https address is never swapped for a plain http one)
                        p.error = "This https address forwards to plain http, which isn't followed.";
                        return p;
                    }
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
                JSONObject hb;
                try { hb = new JSONObject(scan ? read(c.getInputStream(), SCAN_MAX_BYTES) : read(c.getInputStream())); } // a router's page answers 200 with HTML (SI-D6)
                catch (org.json.JSONException | StackOverflowError e) { p.error = "Found a web server there, but it isn't RomM."; return p; } // (a deeply nested answer overflows the reader: not RomM either)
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
                for (int i = 0; plats != null && i < plats.length(); i++) {
                    String folder = plats.optString(i, "").trim().toLowerCase(Locale.US);
                    if (!folder.isEmpty()) p.consoles.add(folder);
                }
                // (no consoles, no mark: every RomM 5.6 would have the same one, and be taken for each other)
                p.fingerprint = p.consoles.isEmpty() ? "" : p.version + "|" + Integer.toHexString(plats.toString().hashCode());
                p.hidden = p.consoles.isEmpty() && hidesConsoles(p.version);
                if (p.hidden) p.seenAs.addAll(Witness.at(p.base));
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

    /**
     * RomM of this version names its consoles only to who is signed in (5.6, seen on 5.6.0-alpha.1): none named says
     * nothing about what it has. A version that isn't a release number (a development build) may be one.
     */
    static boolean hidesConsoles(String v) {
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("^([1-9]\\d*)\\.(\\d+)").matcher(v == null ? "" : v);
        if (!m.find()) return true;
        int major = Integer.parseInt(m.group(1)), minor = Integer.parseInt(m.group(2));
        return major > 5 || major == 5 && minor >= 6;
    }

    /** The consoles in the library as a heartbeat's answer counts them (FILESYSTEM.FS_PLATFORMS), -1 when it names none. */
    static int consoles(JSONObject heartbeat) {
        JSONObject fs = heartbeat.optJSONObject("FILESYSTEM");
        JSONArray plats = fs == null ? null : fs.optJSONArray("FS_PLATFORMS");
        return plats == null || plats.length() == 0 ? -1 : plats.length();
    }

    static String read(InputStream in) throws Exception {
        return read(in, 24_000_000);
    }

    /** The whole answer, or an IOException past max bytes (never half a JSON). */
    static String read(InputStream in, int max) throws Exception {
        try (InputStream is = in) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = is.read(buf)) > 0) {
                out.write(buf, 0, n);
                if (out.size() > max) throw new java.io.IOException("answer too big"); // never half a JSON
            }
            return out.toString("UTF-8");
        }
    }

    /**
     * The one spelling of an address's origin, for cookies, script origin rules and every "is this the server?":
     * scheme://host[:port], lower-case scheme and host, the port only when it isn't the scheme's own
     * (https://Host:443/x and https://host are the same), websockets as their web scheme. null when it isn't one.
     */
    static String origin(String url) {
        if (url == null) return null;
        try {
            java.net.URI u = new java.net.URI(url.trim().replace(" ", "%20"));
            String sc = u.getScheme(), h = hostOf(u); // (a name with "_" too, SI-D7)
            if (sc == null || h == null) return null;
            sc = sc.toLowerCase(Locale.US);
            if (sc.equals("ws")) sc = "http";
            else if (sc.equals("wss")) sc = "https";
            int p = portOf(u);
            if ((p == 80 && sc.equals("http")) || (p == 443 && sc.equals("https"))) p = -1;
            return sc + "://" + h.toLowerCase(Locale.US) + (p > 0 ? ":" + p : "");
        } catch (Exception e) {
            return null;
        }
    }

    /** a and b are the same origin (origin's spelling); false when either isn't an address. */
    static boolean sameOrigin(String a, String b) {
        String x = origin(a);
        return x != null && x.equals(origin(b));
    }

    /**
     * The host of an address. java.net.URI gives none for a name with "_" (my_nas), which java.net.URL (the probe)
     * accepts: the server was found, then never loaded (SI-D7). Then it is read from the authority itself.
     */
    static String hostOf(java.net.URI u) {
        if (u.getHost() != null) return u.getHost();
        String a = u.getRawAuthority();
        if (a == null) return null;
        int at = a.lastIndexOf('@');
        if (at >= 0) a = a.substring(at + 1);
        if (a.startsWith("[")) return null; // (an IPv6 literal URI reads itself)
        int colon = a.lastIndexOf(':');
        String h = colon >= 0 ? a.substring(0, colon) : a;
        return h.isEmpty() ? null : h;
    }

    /** The port of an address (-1 none), also when hostOf had to read the authority itself. */
    static int portOf(java.net.URI u) {
        if (u.getHost() != null || u.getPort() > 0) return u.getPort();
        String a = u.getRawAuthority();
        int colon = a == null ? -1 : a.lastIndexOf(':');
        if (colon < 0 || a.startsWith("[")) return -1;
        try { return Integer.parseInt(a.substring(colon + 1)); } catch (NumberFormatException e) { return -1; }
    }

    /**
     * A name someone picked, as it is shown: no invisible formatting (direction changes, zero-width characters) and
     * no control characters, one line. Phase 5 X13: such characters could make a name read as
     * another person's or reorder the words around it.
     */
    static String plainName(String s) {
        if (s == null) return "";
        StringBuilder b = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); ) {
            int c = s.codePointAt(i);
            i += Character.charCount(c);
            int t = Character.getType(c);
            if (t == Character.FORMAT || t == Character.CONTROL) { if (c == '\n' || c == '\r' || c == '\t') b.append(' '); continue; }
            b.appendCodePoint(c);
        }
        return b.toString().trim();
    }

    /** Short display form: host[:port][/path]. */
    static String shortForm(String base) {
        if (base == null) return "";
        return base.replaceFirst("^https?://", "");
    }

    /** RomM's version as the server cards show it: "4.2" of "4.2.1" (as it is when it doesn't start that way; "" for none). */
    /** The oldest RomM the app is built for (README: tested 5.4.1 to 5.5.x; code sign-in needs 5.4). */
    static final String MIN_VERSION = "5.4.0";

    /**
     * Why this RomM is too old for the app, or null when it isn't (review L5: nothing checked, and an old server met
     * unexplained failures). A version that isn't a release number (a development build, "0.0.0") is let through.
     */
    static String tooOld(String v) {
        if (v == null || !v.matches("^[1-9]\\d*\\..*")) return null;
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("^(\\d+)\\.(\\d+)").matcher(v);
        if (!m.find()) return null;
        int major = Integer.parseInt(m.group(1)), minor = Integer.parseInt(m.group(2)); // (MIN_VERSION: 5.4)
        if (major > 5 || major == 5 && minor >= 4) return null;
        return "It runs RomM " + shortVersion(v) + ". Yosemite Arcade needs RomM " + shortVersion(MIN_VERSION) + " or newer: update RomM, then try again.";
    }

    static String shortVersion(String v) {
        if (v == null || v.isEmpty()) return "";
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("^(\\d+\\.\\d+)").matcher(v);
        return m.find() ? m.group(1) : v;
    }
}
