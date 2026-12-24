package com.yosemite.arcade;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * An invite to someone's RomM server (design/invite-plan.md), found in any text: a chat message pasted or shared, a
 * link typed. It is RomM's own invite link, https://host[/sub-folder]/register?token=X: RomM makes it (an owner's
 * "Invite" in RomM, later our own Invite someone), checks it and uses it up; the app only reads the address from it,
 * plus what the token says about itself (who sent it, until when), shown as "says": nothing in it is trusted until
 * RomM accepts the sign-in.
 * <ul>
 * <li>https only; plain http only for a home-network address (Romm.isLocalUrl).</li>
 * <li>Never an address with a user name or password in it, never anything but http(s).</li>
 * <li>A game's invite (?invite=, InviteLinks) and a TV's controller code (tv=, PadLink) are not server invites,
 *     and those two never take a server invite for theirs.</li>
 * </ul>
 * The token is never logged or shown: DebugLog.scrub strips token= anyway, and the app logs only the host.
 * Plain Java (no Android): the unit tests read it on the PC.
 */
final class ServerInvite {

    /** Where the server is: scheme, host, port and RomM's sub-folder, if any, without a slash at the end. */
    final String base;
    /** RomM's invite (a signed token): null for an address on its own (address()). */
    final String token;
    /** The RomM user the token says sent it ("" when it doesn't say). */
    final String from;
    /** When the token says it runs out, in seconds since 1970 (0: it doesn't say). */
    final long expires;

    private ServerInvite(String base, String token, String from, long expires) {
        this.base = base;
        this.token = token;
        this.from = from;
        this.expires = expires;
    }

    /** The server's host as people read it (no scheme, no port unless it has one). */
    String host() {
        String h = Romm.host(base);
        try {
            int port = new java.net.URI(base).getPort();
            return port >= 0 ? h + ":" + port : h;
        } catch (Exception e) {
            return h;
        }
    }

    /** The token says it ran out before now (seconds since 1970). An invite that says nothing never has. */
    boolean expired(long nowS) { return expires > 0 && expires <= nowS; }

    /** The first server invite in the text, or null when there is none. */
    private static final int MAX_LINK = 8192;

    static ServerInvite find(String text) {
        if (text == null) return null;
        int from = 0;
        while (true) {
            int at = text.indexOf("http", from);
            if (at < 0) return null;
            int end = at;
            while (end < text.length() && !Character.isWhitespace(text.charAt(end)) && "<>\"'".indexOf(text.charAt(end)) < 0) end++;
            if (end - at > MAX_LINK) { from = end; continue; } // no link is this long; skipped whole, so a huge pasted run stays quick
            ServerInvite i = one(trim(text.substring(at, end)), true);
            if (i != null) return i;
            from = at + 4;
        }
    }

    /**
     * What was pasted or typed into the invite field: an invite, else a server address on its own (https, or http
     * at home), as a friend who only has the address would have it. Never a game's invite or a controller code.
     * null for anything else.
     */
    static ServerInvite address(String text) {
        ServerInvite i = find(text);
        if (i != null) return i;
        if (text == null) return null;
        String t = trim(text.trim());
        if (t.isEmpty() || t.indexOf(' ') >= 0 || InviteLinks.find(t) != null || PadLink.controllerCode(t) != null) return null;
        // no scheme: a home-network address is plain http there (192.168.1.20:8080, romm.local), anything else https,
        // as "Type an address" reads the same text (review 2026-12-24, 20)
        if (!t.regionMatches(true, 0, "http://", 0, 7) && !t.regionMatches(true, 0, "https://", 0, 8))
            t = (Romm.isLocalUrl("http://" + t) ? "http://" : "https://") + t;
        return one(t, false);
    }

    /** One candidate with no spaces: an invite (invite true), or a plain server address (false). */
    private static ServerInvite one(String s, boolean invite) {
        int hash = s.indexOf('#');
        if (hash >= 0) s = s.substring(0, hash); // (nothing after # is ever read)
        java.net.URI u;
        try { u = new java.net.URI(s); } catch (Exception e) { return null; }
        String scheme = u.getScheme() == null ? "" : u.getScheme().toLowerCase(Locale.ROOT);
        String host = u.getHost();
        if (host == null || host.isEmpty() || u.getRawUserInfo() != null) return null;
        if (!scheme.equals("https") && !(scheme.equals("http") && Romm.isLocalUrl(s))) return null;
        String path = u.getRawPath() == null ? "" : u.getRawPath();
        String query = u.getRawQuery();
        if (param(query, "tv") != null || param(query, "invite") != null) return null; // a controller code, a game's invite
        String origin = scheme + "://" + host.toLowerCase(Locale.ROOT) + (u.getPort() >= 0 ? ":" + u.getPort() : "");
        if (!invite) {
            if (query != null) return null;
            String sub = path.replaceAll("/+$", "");
            if (!sub.isEmpty() && !InviteLinks.station(sub)) return null;
            return new ServerInvite(origin + sub, null, "", 0);
        }
        if (!path.endsWith("/register")) return null;
        String sub = path.substring(0, path.length() - "/register".length());
        if (!sub.isEmpty() && !InviteLinks.station(sub)) return null;
        String token = param(query, "token");
        if (token == null || !token.matches("[A-Za-z0-9._~-]{8,4096}")) return null;
        String[] says = says(token);
        long exp = 0;
        try { exp = Long.parseLong(says[1]); } catch (Exception ignored) { }
        return new ServerInvite(origin + sub, token, says[0], exp);
    }

    /**
     * What a signed token says about itself, unchecked ({sender, expiry} as text, "" when it doesn't say): the middle
     * of its three parts is JSON in base64url. Only "sub" and "exp" are read; RomM checks the rest.
     */
    static String[] says(String token) {
        String[] r = {"", ""};
        String[] parts = token.split("\\.");
        if (parts.length != 3) return r;
        String json;
        try { json = new String(base64url(parts[1]), "UTF-8"); } catch (Exception e) { return r; }
        Matcher sub = Pattern.compile("\"sub\"\\s*:\\s*\"([^\"\\\\]{1,64})\"").matcher(json);
        if (sub.find()) r[0] = sub.group(1);
        Matcher exp = Pattern.compile("\"exp\"\\s*:\\s*(\\d{1,12})").matcher(json);
        if (exp.find()) r[1] = exp.group(1);
        return r;
    }

    /** base64url without padding, our own (java.util.Base64 is Android 8 and later). */
    static byte[] base64url(String s) {
        String abc = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_";
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        int buf = 0, bits = 0;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '=') break;
            int v = abc.indexOf(c == '+' ? '-' : c == '/' ? '_' : c);
            if (v < 0) throw new IllegalArgumentException("not base64url");
            buf = (buf << 6) | v;
            bits += 6;
            if (bits >= 8) {
                bits -= 8;
                out.write((buf >> bits) & 0xFF);
            }
        }
        return out.toByteArray();
    }

    /** Punctuation a sentence puts after a link is not part of it. */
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
            if (k.equals(name)) return i >= 0 ? PadLink.decode(kv.substring(i + 1)) : "";
        }
        return null;
    }

    /** The token alone says it ran out before now (seconds since 1970); false when it doesn't say. */
    static boolean ranOut(String token, long nowS) {
        if (token == null) return false;
        String e = says(token)[1];
        try { return !e.isEmpty() && Long.parseLong(e) <= nowS; } catch (NumberFormatException x) { return false; }
    }

    // ---- making an account with it (release A2): RomM's own rules and answers, in words -----------------------------

    /** RomM checks the invite before anything else (and doesn't use it up on a refusal) from 5.3.1 on: only there does
     *  an empty try say whether the invite is still good (docs/romm-api.md, "Invites"). */
    static boolean probeable(String version) {
        int[] v = version(version);
        return v != null && (v[0] > 5 || v[0] == 5 && (v[1] > 3 || v[1] == 3 && v[2] >= 1));
    }

    /** "5.5.0-beta.3" as {5, 5, 0}; null when it doesn't start with a number. */
    static int[] version(String s) {
        if (s == null) return null;
        Matcher m = Pattern.compile("^v?(\\d+)(?:\\.(\\d+))?(?:\\.(\\d+))?").matcher(s.trim());
        if (!m.find()) return null;
        return new int[]{Integer.parseInt(m.group(1)), m.group(2) == null ? 0 : Integer.parseInt(m.group(2)),
                m.group(3) == null ? 0 : Integer.parseInt(m.group(3))};
    }

    /** What is wrong with a new account's username, password and email by RomM's own rules (utils/validation.py), in
     *  words; null when RomM should take them. The email may be empty. */
    static String accountProblem(String user, String pass, String email) {
        if (user == null || user.trim().isEmpty()) return "Pick a username.";
        if (!ascii(user)) return "Use only English letters, numbers, _ and - in the username.";
        if (user.length() < 3) return "The username needs at least 3 characters.";
        if (user.length() > 255) return "That username is too long.";
        if (!user.matches("[A-Za-z0-9_-]+")) return "The username can have letters, numbers, _ and - only (no spaces).";
        if (pass == null || pass.trim().isEmpty()) return "Pick a password.";
        if (!ascii(pass)) return "Use only English letters, numbers and symbols in the password.";
        if (pass.length() < 6) return "The password needs at least 6 characters.";
        if (pass.length() > 255) return "That password is too long.";
        if (email != null && !email.isEmpty()) {
            if (!ascii(email) || email.length() > 255 || !email.matches("[^@\\s]+@[^@\\s]+\\.[^@\\s]+"))
                return "That email doesn't look right. It can also stay empty.";
        }
        return null;
    }

    private static boolean ascii(String s) {
        for (int i = 0; i < s.length(); i++) if (s.charAt(i) > 127) return false;
        return true;
    }

    /** RomM's answer to making the account (POST /api/users/register): "ok", "used" (the invite is used up, ran out or
     *  isn't RomM's), "taken:<RomM's words>" (the username or email), "bad:<RomM's words>" (a field it refused) or
     *  "error:<status>". body is RomM's reply ({"detail": ...}). */
    static String registered(int code, String body) {
        if (code == 200 || code == 201) return "ok";
        String d = detail(body);
        if (code == 400 && d != null) {
            if (spent(d)) return "used";
            if (d.contains("already exists")) return "taken:" + d;
            return "bad:" + d;
        }
        if (code == 422) return "bad:RomM refused one of the fields.";
        return "error:" + (code == 0 ? "no answer" : String.valueOf(code));
    }

    /** The empty try's answer (probeable servers only): "live" (RomM checked the invite and then wanted a username),
     *  "used" or "unknown". */
    static String probed(int code, String body) {
        String d = detail(body);
        if (code != 400 || d == null) return "unknown";
        if (spent(d)) return "used";
        if (d.startsWith("Username cannot be empty")) return "live";
        return "unknown";
    }

    private static boolean spent(String d) {
        return d.contains("already been used or is invalid") || d.startsWith("Invalid token");
    }

    /** RomM's own words for an outcome of registered(), for a person reading the screen or the phone's page. */
    static String words(String outcome) {
        if (outcome == null) return "Something went wrong. Try again.";
        if (outcome.equals("used")) return "This invite was used or is no longer valid. Made your account already? Sign in. "
                + "No account yet? Ask the person who invited you for a new invite.";
        if (outcome.startsWith("taken:")) return outcome.startsWith("taken:User with email") ? "That email is already used there. Use another, or leave it empty."
                : "That username is taken there. Pick another.";
        if (outcome.startsWith("bad:")) return outcome.substring(4);
        if (outcome.startsWith("made:")) {
            String in = outcome.substring(5);
            in = in.startsWith("error:") ? in.substring(6) : "denied".equals(in) ? "RomM refused the password" : in;
            return "Your account is made, but signing in with it didn't work (" + in + "). Sign in with it.";
        }
        if (outcome.startsWith("error:")) return "Couldn't reach RomM (" + outcome.substring(6) + "). Try again.";
        return outcome;
    }

    /** The "detail" string of RomM's error reply, or null (a list of field errors, or no detail). */
    static String detail(String body) {
        if (body == null) return null;
        Matcher m = Pattern.compile("\"detail\"\\s*:\\s*\"((?:[^\"\\\\]|\\\\.)*)\"").matcher(body);
        if (!m.find()) return null;
        String raw = m.group(1);
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < raw.length(); i++) {
            char c = raw.charAt(i);
            if (c != '\\' || i + 1 >= raw.length()) { b.append(c); continue; }
            char n = raw.charAt(++i);
            if (n == 'u' && i + 4 < raw.length()) {
                try { b.append((char) Integer.parseInt(raw.substring(i + 1, i + 5), 16)); i += 4; continue; }
                catch (NumberFormatException e) { b.append(n); continue; }
            }
            b.append(n == 'n' ? '\n' : n == 't' ? '\t' : n);
        }
        return b.toString();
    }
}
