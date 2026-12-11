package com.yosemite.arcade;

import java.util.Map;

/**
 * Finds a friend's invite link (joining their game with the picture, JoinActivity) inside any text: a chat app's
 * message ("Join me: https://..."), a shared text, a pasted one, a link tapped in a browser. Two forms:
 * <ul>
 * <li>a player link, http(s)://host[:port]/&lt;station&gt;/?invite=X, any station path (a server in a sub-folder);</li>
 * <li>the phone page "Friends elsewhere" shares when the server has it, https://host/arcade-tv/phone.html?v=..#i=X&amp;s=/station,
 *     given back as the plain player link origin + station + "/?invite=" + X, with "&amp;console=" + its g= when it names one.</li>
 * </ul>
 * A link with tv= is a controller code for one TV (the browser and PadLink handle those), never a join; anything else
 * is null. Plain Java (no Android): the unit tests read it on the PC.
 */
final class InviteLinks {

    private InviteLinks() { }

    /** The first invite link in the text, as a plain player link; null when there is none. */
    private static final int MAX_LINK = 8192;

    static String find(String text) {
        if (text == null) return null;
        int from = 0;
        while (true) {
            int at = text.indexOf("http", from);
            if (at < 0) return null;
            int end = at;
            while (end < text.length() && !Character.isWhitespace(text.charAt(end)) && "<>\"".indexOf(text.charAt(end)) < 0) end++;
            if (end - at > MAX_LINK) { from = end; continue; } // no link is this long; skipped whole, so a huge pasted run stays quick
            String link = one(trim(text.substring(at, end)));
            if (link != null) return link;
            from = at + 4;
        }
    }

    /**
     * The console an invite link names (a RomM slug such as "psx"), so the game gets that console's controller face:
     * the phone page's form says it (g=), and the player link made from it keeps it as console=. "" when the link names
     * none (a stream server's own player link) or it isn't a slug.
     */
    static String console(String link) {
        String found = find(link);
        if (found == null) return "";
        int q = found.indexOf('?');
        String g = q < 0 ? null : param(found.substring(q + 1), "console");
        return slug(g) ? g : "";
    }

    private static boolean slug(String g) { return g != null && g.matches("[a-z0-9][a-z0-9_-]{0,39}"); }

    /** One candidate (no spaces in it). */
    static String one(String s) {
        int hash = s.indexOf('#');
        String fragment = hash >= 0 ? s.substring(hash + 1) : null;
        String main = hash >= 0 ? s.substring(0, hash) : s;
        java.net.URI u;
        try { u = new java.net.URI(main); } catch (Exception e) { return null; }
        String scheme = u.getScheme() == null ? "" : u.getScheme().toLowerCase(java.util.Locale.ROOT);
        String host = u.getHost();
        if (host == null || host.isEmpty() || u.getRawUserInfo() != null || !(scheme.equals("http") || scheme.equals("https"))) return null; // (name@host shows one host and opens another)
        Map<String, String> hp = PadLink.hashParams(fragment);
        String query = u.getRawQuery();
        if (hp.containsKey("tv") || param(query, "tv") != null) return null; // a controller code for one TV
        String origin = scheme + "://" + host + (u.getPort() >= 0 ? ":" + u.getPort() : "");
        String path = u.getRawPath() == null ? "" : u.getRawPath();
        for (String p : StreamParty.PHONE_PAGE_PATHS) {
            if (!path.endsWith(p)) continue;
            String invite = hp.get("i");
            if (invite == null || invite.isEmpty()) return null;
            String st = hp.get("s"), g = hp.get("g");
            String station = station(st) ? st : "/streaming";
            // (its console goes along: the stream server reads only invite=, the app the console's face)
            return origin + station + "/?invite=" + encode(invite) + (slug(g) ? "&console=" + g : "");
        }
        String invite = param(query, "invite");
        if (invite == null || invite.isEmpty()) return null;
        return main;
    }

    /**
     * A stream seat path the server may name (any: "/streaming2", "/stream-gc", a sub-folder; never assume /streaming)
     * that is safe to put after an origin: plain segments, none starting with a dot, no "..", no "//".
     */
    static boolean station(String p) {
        return p != null && p.matches("(/[A-Za-z0-9_~-][A-Za-z0-9._~-]*)+") && !p.contains("..");
    }

    /** Punctuation a sentence puts after a link ("...?invite=abc." / "(https://...)") is not part of it. */
    private static String trim(String s) {
        int e = s.length();
        while (e > 0 && ".,;:!?)]}'’”»*".indexOf(s.charAt(e - 1)) >= 0) e--;
        return s.substring(0, e);
    }

    private static String param(String query, String name) {
        if (query == null) return null;
        for (String kv : query.split("&")) {
            int i = kv.indexOf('=');
            String k = i >= 0 ? kv.substring(0, i) : kv;
            if (k.equals(name)) return i >= 0 ? PadLink.decode(kv.substring(i + 1).replace('+', ' ')) : "";
        }
        return null;
    }

    private static String encode(String s) {
        try { return java.net.URLEncoder.encode(s, "UTF-8").replace("+", "%20"); } catch (Exception e) { return s; }
    }
}
