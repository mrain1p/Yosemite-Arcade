package com.yosemite.arcade;

import android.content.Context;

import java.net.HttpURLConnection;

/**
 * How Yosemite Arcade's own requests sign in to RomM. Two ways, both sent when present:
 *   - RomM's web sign-in cookies (shared with the RomM view), plus its CSRF header for changes;
 *   - this TV's own token from "sign in with a code" (RomM's device pairing), as a Bearer header.
 * The token belongs to one server and is sent only to that server's addresses (home and away).
 */
final class Auth {

    private Auth() { }

    private static volatile String token, local, remote;

    /** Picks up the active server's token (call at start and after signing in or switching servers). */
    static void load(Context c) {
        Store store = new Store(c);
        Store.Server s = store.active();
        token = s == null ? null : store.token(s.id);
        local = s == null || s.local == null ? null : Romm.origin(s.local);
        remote = s == null || s.remote == null ? null : Romm.origin(s.remote);
    }


    static final String[] ROMM_COOKIES = {"romm_session", "romm_csrftoken"};
    private static final int SIGN_IN_DAYS = 30;

    /**
     * RomM keeps its sign-in in cookies, and cookies belong to one address: signed in at home (192.168...)
     * the away address (https://...) looked signed out, and the other way round. Copies RomM's sign-in from
     * one of the server's addresses to the other, so either opens signed in (the session lives on the server,
     * not in the address). Returns true when something was copied.
     */
    static boolean share(String from, String to) {
        if (from == null || to == null) return false;
        String fo = Romm.origin(from), too = Romm.origin(to);
        if (fo == null || too == null || fo.equals(too)) return false;
        android.webkit.CookieManager cm = android.webkit.CookieManager.getInstance();
        String have = cm.getCookie(fo);
        if (have == null || RommApi.cookie(have, "romm_session") == null) return false; // not signed in there
        String there = cm.getCookie(too);
        boolean changed = false;
        for (String name : ROMM_COOKIES) {
            String v = RommApi.cookie(have, name);
            if (v == null || (there != null && v.equals(RommApi.cookie(there, name)))) continue;
            putCookie(too, name, v);
            changed = true;
        }
        if (changed) cm.flush();
        return changed;
    }

    /** Sets one of RomM's sign-in cookies for an origin, as RomM itself would (not flushed). */
    static void putCookie(String origin, String name, String v) {
        boolean https = origin.startsWith("https://");
        android.webkit.CookieManager.getInstance().setCookie(origin, name + "=" + v + "; Path=/; Max-Age=" + (SIGN_IN_DAYS * 86400)
                + (https ? "; Secure" : "") + ("romm_session".equals(name) ? "; HttpOnly" : "") + "; SameSite=Lax");
    }

    /** Both ways between a server's home and away address: whichever is signed in shares with the other. */
    static void shareBoth(Store.Server s) {
        if (s == null || s.local == null || s.remote == null) return;
        if (!share(s.local, s.remote)) share(s.remote, s.local);
    }

    /** True when RomM's web sign-in (the cookie its live updates, messages and parties need) is on this TV for s. */
    static boolean webSignedIn(Store.Server s) {
        if (s == null) return false;
        android.webkit.CookieManager cm = android.webkit.CookieManager.getInstance();
        for (String a : new String[]{s.local, s.remote}) {
            String o = a == null ? null : Romm.origin(a);
            String ck = o == null ? null : cm.getCookie(o);
            if (ck != null && RommApi.cookie(ck, "romm_session") != null) return true;
        }
        return false;
    }

    /** Takes RomM's web sign-in for this server off the TV (both its addresses); the code sign-in stays. */
    static void dropWeb(Store.Server s) {
        if (s == null) return;
        android.webkit.CookieManager cm = android.webkit.CookieManager.getInstance();
        for (String a : new String[]{s.local, s.remote}) {
            String o = a == null ? null : Romm.origin(a);
            if (o == null) continue;
            for (String name : ROMM_COOKIES) cm.setCookie(o, name + "=; Path=/; Max-Age=0");
        }
        cm.flush();
    }

    /** Signs this TV out of the active server completely: RomM's web sign-in and the code sign-in. */
    static void signOut(Context c) {
        Store store = new Store(c);
        Store.Server s = store.active();
        if (s != null) store.setToken(s.id, null);
        android.webkit.CookieManager.getInstance().removeAllCookies(ok -> android.webkit.CookieManager.getInstance().flush());
        load(c);
    }

    /** The sign-in as raw header lines ("Cookie: ...\r\n"), for a websocket to this server. "" when signed out. */
    static String headers(String url) {
        StringBuilder sb = new StringBuilder();
        String ck = android.webkit.CookieManager.getInstance().getCookie(url);
        if (ck != null && !ck.isEmpty() && ck.indexOf('\r') < 0 && ck.indexOf('\n') < 0) sb.append("Cookie: ").append(ck).append("\r\n");
        String t = token;
        String o = Romm.origin(url);
        if (t != null && !t.isEmpty() && o != null && (o.equals(local) || o.equals(remote))) sb.append("Authorization: Bearer ").append(t).append("\r\n");
        return sb.toString();
    }

    /** Adds cookies, the CSRF header and the token (for this server's addresses only). */
    static void apply(HttpURLConnection c, String url) {
        String ck = android.webkit.CookieManager.getInstance().getCookie(url);
        if (ck != null && !ck.isEmpty()) {
            c.setRequestProperty("Cookie", ck);
            String csrf = RommApi.cookie(ck, "romm_csrftoken");
            if (csrf != null) c.setRequestProperty("x-csrftoken", csrf);
        }
        String t = token;
        if (t != null && !t.isEmpty()) {
            String o = Romm.origin(url);
            if (o != null && (o.equals(local) || o.equals(remote))) c.setRequestProperty("Authorization", "Bearer " + t);
        }
    }
}
