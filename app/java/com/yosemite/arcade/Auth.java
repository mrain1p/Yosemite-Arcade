package com.yosemite.arcade;

import android.content.Context;

import java.net.HttpURLConnection;

/**
 * How Arcade TV's own requests sign in to RomM. Two ways, both sent when present:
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

    static boolean hasToken() { return token != null && !token.isEmpty(); }

    /** Adds cookies, the CSRF header and the token (for this server's addresses only). */
    static void apply(HttpURLConnection c, String url) {
        String ck = android.webkit.CookieManager.getInstance().getCookie(url);
        if (ck != null && !ck.isEmpty()) {
            c.setRequestProperty("Cookie", ck);
            String csrf = StreamSession.cookie(ck, "romm_csrftoken");
            if (csrf != null) c.setRequestProperty("x-csrftoken", csrf);
        }
        String t = token;
        if (t != null && !t.isEmpty()) {
            String o = Romm.origin(url);
            if (o != null && (o.equals(local) || o.equals(remote))) c.setRequestProperty("Authorization", "Bearer " + t);
        }
    }
}
