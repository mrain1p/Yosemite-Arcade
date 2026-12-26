package com.yosemite.arcade;

import java.util.Map;

/**
 * A link that adds a friend on another RomM server (Friends), found in any text: a chat app's message, a shared
 * text, a pasted one, a link tapped in a browser. One form, on the sender's own server address:
 * <pre>https://host[:port]/arcade-tv/friend.html#n=NAME&amp;r=ROOM&amp;p=ROOMPASSWORD&amp;k=SECRET&amp;x=EXPIRES</pre>
 * n: the sender's name as they wrote it (shown as "says", the real one comes from their RomM at the end); r and p: the
 * sender's friends room and its password; k: the one-time secret, never sent anywhere (both apps only prove they
 * hold it, FriendOffers.mac); x: when it stops working, in seconds since 1970 by the sender's clock (the sender's app
 * decides, this is only for the words). Everything is after '#', so none of it reaches a server's log.
 * <ul>
 * <li>https only; plain http only for a home-network address (Romm.isLocalUrl), as every other link.</li>
 * <li>Never an address with a user name or password in it.</li>
 * <li>Never a game's invite (?invite=, #i=), a controller code (tv=) or a server invite (/register?token=): those have
 *     their own readers (InviteLinks, PadLink, ServerInvite), which never take one of these either.</li>
 * </ul>
 * Plain Java (unit tests: AFriendLinkIsNeverTakenForAnotherKindOfLink).
 */
final class FriendLinks {

    private FriendLinks() { }

    /** Where the link points on the sender's server. A server with Yosemite Arcade's phone page may serve a page there
     *  one day; today only the app reads the link. */
    static final String PATH = "/arcade-tv/friend.html";

    private static final int MAX_LINK = 2048;

    static final class Link {
        /** The sender's server (its origin, Romm.origin's spelling). */
        final String base;
        /** What the sender calls themselves (not proved: shown before adding, replaced by RomM's name after). */
        final String name;
        final String room, pass, secret;
        /** When it stops working (ms since 1970, the sender's clock); 0: the link names none. */
        final long expires;

        Link(String base, String name, String room, String pass, String secret, long expires) {
            this.base = base;
            this.name = name;
            this.room = room;
            this.pass = pass;
            this.secret = secret;
            this.expires = expires;
        }

        /** The server's host as shown to a person ("arcade.example.org"). */
        String host() { return FriendLinks.host(base); }
    }

    /** The link for these, or null when one of them is not what a link can carry. */
    static String make(String base, String name, String room, String pass, String secret, long expires) {
        String o = Romm.origin(base);
        if (o == null || !allowed(o) || !name(name) || !token(room, 8, 64) || !token(pass, 8, 64) || !token(secret, 16, 64)) return null;
        return o + PATH + "#n=" + encode(name) + "&r=" + room + "&p=" + pass + "&k=" + secret + (expires > 0 ? "&x=" + expires / 1000 : "");
    }

    /** The first friend link in the text; null when there is none. */
    static Link find(String text) {
        if (text == null) return null;
        int from = 0;
        while (true) {
            int at = text.indexOf("http", from);
            if (at < 0) return null;
            int end = at;
            while (end < text.length() && !Character.isWhitespace(text.charAt(end)) && "<>\"'".indexOf(text.charAt(end)) < 0) end++;
            if (end - at > MAX_LINK) { from = end; continue; }
            Link l = one(trim(text.substring(at, end)));
            if (l != null) return l;
            from = at + 4;
        }
    }

    /** One candidate (no spaces in it). */
    static Link one(String s) {
        int hash = s.indexOf('#');
        if (hash < 0) return null;
        java.net.URI u;
        try { u = new java.net.URI(s.substring(0, hash)); } catch (Exception e) { return null; }
        if (u.getRawUserInfo() != null || u.getRawQuery() != null) return null; // (name@host shows one host and opens another)
        String path = u.getRawPath();
        if (path == null || !path.equals(PATH)) return null;
        String o = Romm.origin(s.substring(0, hash));
        if (o == null || !allowed(o)) return null;
        Map<String, String> p = PadLink.hashParams(s.substring(hash + 1));
        if (p.containsKey("tv") || p.containsKey("i")) return null; // a controller code, a game's invite
        String n = p.get("n"), r = p.get("r"), pw = p.get("p"), k = p.get("k");
        if (!name(n) || !token(r, 8, 64) || !token(pw, 8, 64) || !token(k, 16, 64)) return null;
        long x = 0;
        try { String xs = p.get("x"); if (xs != null && xs.matches("[0-9]{1,12}")) x = Long.parseLong(xs) * 1000; } catch (Exception ignored) { }
        return new Link(o, n.trim(), r, pw, k, x);
    }

    /** https, or plain http for a home-network address only. */
    static boolean allowed(String origin) {
        return origin != null && (origin.startsWith("https://") || origin.startsWith("http://") && Romm.isLocalUrl(origin));
    }

    /**
     * How an outside friend is named everywhere in the app: "name@host" (the port too when the address names one).
     * A RomM user name has no '@' (letters, numbers, _ and -), so this is never taken for someone on your own server,
     * and two Sams on two servers are two people.
     */
    static String handle(String name, String base) {
        String h = host(base);
        return name == null || h == null ? null : name.trim() + "@" + h;
    }

    /** Whether a name is an outside friend's (a handle), by its shape alone. */
    static boolean isHandle(String name) {
        int at = name == null ? -1 : name.lastIndexOf('@');
        return at > 0 && at < name.length() - 1;
    }

    /** The person's own name out of a handle ("sam@arcade.example.org" → "sam"); any other name as it is. */
    /** A person's name as it is written on screen: a friend on another server without the "@host" (the row or card
     *  marks them "Other server"), anyone else as they are. */
    static String shown(String name) { return isHandle(name) ? nameOf(name) : name == null ? "" : name; }

    static String nameOf(String handle) { return isHandle(handle) ? handle.substring(0, handle.lastIndexOf('@')) : handle; }

    /** The server's host out of a handle; "" for a name that is none. */
    static String hostOf(String handle) { return isHandle(handle) ? handle.substring(handle.lastIndexOf('@') + 1) : ""; }

    /** An origin without its scheme: "arcade.example.org", "192.168.1.20:8080". */
    static String host(String base) {
        String o = Romm.origin(base);
        if (o == null) return null;
        return o.substring(o.indexOf("://") + 3);
    }

    /** A person's name as a link or a message may carry it: 1 to 64 characters, no line breaks, no '@'. */
    static boolean name(String n) {
        if (n == null) return false;
        String t = n.trim();
        if (t.isEmpty() || t.length() > 64 || t.indexOf('@') >= 0) return false;
        for (int i = 0; i < t.length(); i++) if (Character.isISOControl(t.charAt(i))) return false;
        return true;
    }

    /** Letters, numbers, - and _ only, between min and max long (a room id, a password, a secret, a pairing code). */
    static boolean token(String s, int min, int max) {
        return s != null && s.length() >= min && s.length() <= max && s.matches("[A-Za-z0-9_-]+");
    }

    /** Punctuation a sentence puts after a link is not part of it. */
    private static String trim(String s) {
        int e = s.length();
        while (e > 0 && ".,;:!?)]}'’”»*".indexOf(s.charAt(e - 1)) >= 0) e--;
        return s.substring(0, e);
    }

    private static String encode(String s) {
        try { return java.net.URLEncoder.encode(s.trim(), "UTF-8").replace("+", "%20"); } catch (Exception e) { return ""; }
    }
}
