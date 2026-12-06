package com.yosemite.arcade;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;

/**
 * A code or link that makes this phone a controller in a game, read the way the phone page reads it. Three kinds:
 * <ul>
 * <li>{@link #DIRECT}: the TV's https code (the phone page on the stream server; the invite and the game come after
 *     '#', so they never reach a log). The phone takes a seat on the stream server itself.</li>
 * <li>{@link #INVITE}: a plain player link ("https://host/streaming/?invite=...", any seat path), as Friends elsewhere gives it.
 *     It names no console, so its controller is the Default face.</li>
 * <li>{@link #LAN}: the TV's own page on its Wi-Fi ("http://192.168.x.y:port/&lt;24 hex&gt;/").</li>
 * </ul>
 * Anything else is null. Plain Java (no Android): the unit tests read it on the PC.
 */
final class PadLink {

    static final int DIRECT = 1, INVITE = 2, LAN = 3;

    final int kind;
    /** "https://host[:port]" for DIRECT and INVITE; null for LAN. */
    final String origin;
    /** The game's stream seat ("/streaming", "/streaming2", any path the server names). */
    final String station;
    /** The player invite; null for LAN. */
    final String invite;
    /** The console's slug ("" = unknown: the Default face), the game's and the console's names, the cover's path. */
    final String slug, game, console, cover;
    /** The TV's own number (4-5 digits) that proves "by the TV"; null when the link has none. */
    final String tv;
    /** The host's device word: "TV", "phone" or "tablet"; "" when the link doesn't say. */
    final String dev;
    /** The TV's own page ("http://ip:port/secret/") for LAN; null otherwise. */
    final String lanUrl;

    private PadLink(int kind, String origin, String station, String invite, String slug, String game, String console,
                    String cover, String tv, String dev, String lanUrl) {
        this.kind = kind;
        this.origin = origin;
        this.station = station;
        this.invite = invite;
        this.slug = slug;
        this.game = game;
        this.console = console;
        this.cover = cover;
        this.tv = tv;
        this.dev = dev;
        this.lanUrl = lanUrl;
    }

    /** True when the code came from the TV's own screen (it carries the TV's number): keys, mouse and the TV's menu. */
    boolean byTheTv() { return tv != null; }

    /** The host's device word for text read on this phone ("the TV's menu"): the code's d=, "TV" when it doesn't say. */
    String devWord() { return dev.isEmpty() ? "TV" : dev; }

    /** The plain player link for the same seat ("origin/streaming/?invite=..."): a join with the picture. Null for LAN. */
    String playerLink() {
        return invite == null ? null : origin + station + "/?invite=" + encode(invite);
    }

    /**
     * A TV's own controller code in the text (its https code with the TV's number, or its Wi-Fi page), else null. Join
     * with a link sends these to the controller screen; a friend's player link (or the phone page's form of it without
     * a TV's number) still joins with the picture (InviteLinks), since that is what a friend far away wants.
     */
    static PadLink controllerCode(String raw) {
        PadLink p = parse(raw);
        return p != null && (p.kind == LAN || p.kind == DIRECT && p.byTheTv()) ? p : null;
    }

    /** Reads a pasted or scanned text. Null when it is no controller code. */
    static PadLink parse(String raw) {
        String s = raw == null ? "" : raw.trim();
        int at = s.indexOf("http");
        if (at < 0) return null;
        s = s.substring(at); // "Join me in Mario 64 as a player: https://..."
        for (int i = 0; i < s.length(); i++) {
            if (Character.isWhitespace(s.charAt(i))) { s = s.substring(0, i); break; }
        }
        // the part after '#' is read by hand, as the page does: a game's name there needn't be a strict URI
        int hash = s.indexOf('#');
        String fragment = hash >= 0 ? s.substring(hash + 1) : null;
        if (hash >= 0) s = s.substring(0, hash);
        java.net.URI u;
        try { u = new java.net.URI(s); } catch (Exception e) { return null; }
        String scheme = u.getScheme() == null ? "" : u.getScheme().toLowerCase(java.util.Locale.ROOT);
        String host = u.getHost();
        String path = u.getRawPath() == null ? "" : u.getRawPath();
        if (host == null || host.isEmpty() || !(scheme.equals("http") || scheme.equals("https"))) return null;
        String origin = scheme + "://" + host + (u.getPort() >= 0 ? ":" + u.getPort() : "");

        // the TV's https code: the phone page, with everything after '#'
        for (String p : StreamParty.PHONE_PAGE_PATHS) {
            if (!path.endsWith(p)) continue;
            if (!scheme.equals("https")) return null; // the page's direct mode only runs over https
            Map<String, String> hp = hashParams(fragment);
            String invite = hp.get("i");
            if (invite == null || invite.isEmpty()) return null;
            String st = hp.get("s");
            String station = InviteLinks.station(st) ? st : "/streaming"; // any seat path the server names
            String tv = hp.get("tv");
            if (tv != null && !tv.matches("[0-9]{4,5}")) tv = null;
            String slug = hp.get("g");
            if (!StreamSession.slug(slug)) slug = "";
            String cover = or(hp.get("a"));
            if (cover.contains("..")) cover = "";
            String dev = or(hp.get("d"));
            if (!dev.matches("TV|phone|tablet")) dev = "";
            return new PadLink(DIRECT, origin, station, invite, slug, or(hp.get("n")), or(hp.get("c")), cover, tv, dev, null);
        }

        // a player link: <any seat path>/?invite=... (a link without an invite goes on to the TV's own page below)
        String bare = path.endsWith("/") ? path.substring(0, path.length() - 1) : path;
        String invite = queryParam(u.getRawQuery(), "invite");
        if (invite != null && !invite.isEmpty() && InviteLinks.station(bare)) {
            return new PadLink(INVITE, origin, bare, invite, "", "", "", "", null, "", null);
        }

        // the TV's own page on its Wi-Fi: http, a private address, a port, a 24-hex secret (PhoneHub, Lan.secret(12))
        if (scheme.equals("http") && u.getPort() > 0 && privateIp(host) && path.matches("/[0-9a-f]{24}/")) {
            return new PadLink(LAN, null, "/streaming", null, "", "", "", "", null, "", origin + path);
        }
        return null;
    }

    /** "a=1&b=2" after '#', each value decoded like the page's decodeURIComponent ('+' stays '+'). */
    static Map<String, String> hashParams(String fragment) {
        Map<String, String> out = new HashMap<>();
        if (fragment == null) return out;
        for (String kv : fragment.split("&")) {
            int i = kv.indexOf('=');
            if (i > 0) out.put(kv.substring(0, i), decode(kv.substring(i + 1)));
        }
        return out;
    }

    private static String queryParam(String query, String name) {
        if (query == null) return null;
        for (String kv : query.split("&")) {
            int i = kv.indexOf('=');
            if (i > 0 && kv.substring(0, i).equals(name)) return decode(kv.substring(i + 1).replace('+', ' '));
        }
        return null;
    }

    /** 10/8, 172.16/12, 192.168/16, as dotted numbers only (a name is never a LAN code). */
    static boolean privateIp(String host) {
        if (host == null || !host.matches("[0-9]{1,3}(\\.[0-9]{1,3}){3}")) return false;
        String[] p = host.split("\\.");
        int[] n = new int[4];
        for (int i = 0; i < 4; i++) {
            n[i] = Integer.parseInt(p[i]);
            if (n[i] > 255) return false;
        }
        return n[0] == 10 || (n[0] == 172 && n[1] >= 16 && n[1] <= 31) || (n[0] == 192 && n[1] == 168);
    }

    /** Percent-decoding as UTF-8. A broken escape is kept as it is. */
    static String decode(String s) {
        if (s.indexOf('%') < 0) return s;
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        for (int i = 0; i < s.length(); ) {
            if (s.charAt(i) == '%' && i + 2 < s.length() && hex(s.charAt(i + 1)) >= 0 && hex(s.charAt(i + 2)) >= 0) {
                b.write(hex(s.charAt(i + 1)) * 16 + hex(s.charAt(i + 2)));
                i += 3;
            } else {
                int n = Character.charCount(s.codePointAt(i));
                byte[] raw = s.substring(i, i + n).getBytes(StandardCharsets.UTF_8);
                b.write(raw, 0, raw.length);
                i += n;
            }
        }
        return new String(b.toByteArray(), StandardCharsets.UTF_8);
    }

    private static int hex(char c) {
        if (c >= '0' && c <= '9') return c - '0';
        if (c >= 'a' && c <= 'f') return c - 'a' + 10;
        if (c >= 'A' && c <= 'F') return c - 'A' + 10;
        return -1;
    }

    private static String encode(String s) {
        try { return java.net.URLEncoder.encode(s, "UTF-8").replace("+", "%20"); } catch (Exception e) { return s; }
    }

    private static String or(String s) { return s == null ? "" : s; }
}
