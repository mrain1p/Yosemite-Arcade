package com.yosemite.arcade;

import android.content.Context;

import java.net.HttpURLConnection;

/**
 * How Yosemite Arcade's own requests sign in to RomM. Two ways, both sent when present:
 *   - RomM's web sign-in cookies (shared with the RomM view), plus its CSRF header for changes;
 *   - this device's own token (RomM's device pairing: "sign in with a code", or approved by the device itself with
 *     its web sign-in), as a Bearer header. RomM skips its CSRF check for a request that carries one.
 * The token belongs to one server and is sent only to that server's addresses: home, away, and the one RomM was
 * really reached on when one of them sent the app on (http -> https of the same name).
 */
final class Auth {

    private Auth() { }

    private static volatile String token, serverId, local, remote, reached;
    /** The address Library last reached a server on, when it differs from the stored ones only by scheme or port. */
    private static volatile String reachedServer, reachedAt;
    private static volatile Context app;

    /** Picks up the active server's token (call at start and after signing in or switching servers). */
    static void load(Context c) {
        app = c.getApplicationContext();
        Store store = new Store(c);
        Store.Server s = store.active();
        token = s == null ? null : store.token(s.id);
        serverId = s == null ? null : s.id;
        local = s == null ? null : key(s.local);
        remote = s == null ? null : key(s.remote);
        reached = s != null && s.id.equals(reachedServer) ? reachedAt : null;
    }

    /**
     * Library found server s answering at this origin. When that is one of its addresses after a redirect (an away
     * address typed as http that RomM moves to https), the token goes there too; any other host never gets it.
     */
    static void reached(Store.Server s, String origin) {
        if (s == null) return;
        String k = redirected(origin, s.local, s.remote);
        reachedServer = s.id;
        reachedAt = k;
        if (s.id.equals(serverId)) reached = k;
    }

    /**
     * An address as one comparable origin: lower-case scheme and host, the port only when it isn't the scheme's
     * own (https://Host:443/x and https://host are the same), websockets as their web scheme. null when it isn't one.
     */
    static String key(String url) {
        if (url == null) return null;
        try {
            java.net.URI u = new java.net.URI(url.trim().replace(" ", "%20"));
            String sc = u.getScheme(), h = Romm.hostOf(u); // (a name with "_" too, SI-D7)
            if (sc == null || h == null) return null;
            sc = sc.toLowerCase(java.util.Locale.US);
            if (sc.equals("ws")) sc = "http";
            else if (sc.equals("wss")) sc = "https";
            int p = Romm.portOf(u);
            if ((p == 80 && sc.equals("http")) || (p == 443 && sc.equals("https"))) p = -1;
            return sc + "://" + h.toLowerCase(java.util.Locale.US) + (p > 0 ? ":" + p : "");
        } catch (Exception e) {
            return null;
        }
    }

    /** The origin reached, when it is the same host as one of the server's addresses but not that address itself; else null. */
    static String redirected(String origin, String local, String remote) {
        String k = key(origin), l = key(local), r = key(remote);
        if (k == null || k.equals(l) || k.equals(r)) return null;
        String h = host(k);
        return h.equals(host(l)) || h.equals(host(r)) ? k : null;
    }

    private static String host(String key) {
        if (key == null) return "";
        String h = key.substring(key.indexOf("://") + 3);
        int colon = h.lastIndexOf(':');
        return colon > 0 && h.indexOf(']') < colon ? h.substring(0, colon) : h;
    }

    /** True when url is one of the active server's own addresses (where its sign-in may go). */
    static boolean ours(String url) {
        String k = key(url);
        return k != null && (k.equals(local) || k.equals(remote) || k.equals(reached));
    }

    /** The token to send to url, or null (none, or not this server's address). */
    private static String bearer(String url) {
        String t = token;
        return t != null && !t.isEmpty() && ours(url) ? t : null;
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

    /** Both ways between a server's home and away address: the one it was reached on last shares first. */
    static void shareBoth(Store.Server s) { shareBoth(s, Library.reachedOn(s)); }

    /**
     * first: the address just signed in on (or reached last). Its sign-in wins over the other address's older
     * cookie; home always first had a sign-in made away from home overwritten by home's old one (SI-D1).
     */
    static void shareBoth(Store.Server s, String first) {
        if (s == null || s.local == null || s.remote == null) return;
        String fo = first == null ? null : Romm.origin(first);
        boolean away = fo != null && fo.equals(Romm.origin(s.remote));
        String a = away ? s.remote : s.local, b = away ? s.local : s.remote;
        if (!share(a, b)) share(b, a);
    }

    /** The server's addresses its cookies may sit at: home, away, and the one it was reached on after a redirect. */
    static String[] addresses(Store.Server s) {
        return new String[]{s.local, s.remote, s.id.equals(reachedServer) ? reachedAt : null};
    }

    /** True when RomM's web sign-in (the cookie its live updates, messages and parties need) is on this TV for s. */
    static boolean webSignedIn(Store.Server s) {
        if (s == null) return false;
        android.webkit.CookieManager cm = android.webkit.CookieManager.getInstance();
        for (String a : addresses(s)) {
            String o = a == null ? null : Romm.origin(a);
            String ck = o == null ? null : cm.getCookie(o);
            if (ck != null && RommApi.cookie(ck, "romm_session") != null) return true;
        }
        return false;
    }

    /** Takes RomM's web sign-in for this server off the TV (all its addresses); the code sign-in stays. */
    static void dropWeb(Store.Server s) {
        if (s == null) return;
        android.webkit.CookieManager cm = android.webkit.CookieManager.getInstance();
        for (String a : addresses(s)) {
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
        // one step for "who": a token or profile check that ends now sees another epoch and keeps nothing (SI-D13)
        whoChanges(() -> {
            if (s != null) store.setToken(s.id, null);
            dropWeb(s); // this server's web sign-in only: another server's stays (SI-D4)
        });
        load(c);
    }

    /** Web sign-ins this run already looked at (server id | session hash): approved or checked once each. */
    private static final java.util.Set<String> PAIR_TRIED = java.util.Collections.synchronizedSet(new java.util.HashSet<String>());

    /** Who is signed in on this device was changed this many times this run (whoChanges); guarded by WHO. */
    private static int whoEpoch;
    private static final Object WHO = new Object();

    /**
     * Who is signed in is being changed (a profile switch puts another person's token and cookies in place): write
     * runs under the lock ensureToken stores under, so a token it approved for the person before is never kept after.
     */
    /** Goes up each time who is signed in is changed (whoChanges): the same number before and after means the same person's sign-in. */
    static long whoEpoch() { synchronized (WHO) { return whoEpoch; } }

    static void whoChanges(Runnable write) {
        synchronized (WHO) {
            whoEpoch++;
            write.run();
        }
    }

    /**
     * Worker thread, after RomM answered at base for whoever is signed in. Keeps this device's own token the web
     * sign-in's person's, once per web sign-in per run:
     *  - a device signed in on RomM's website only (in the RomM view, its sign-in panel, or a password sign-in whose
     *    device approval didn't complete) holds no token, and its changes then hang on the CSRF cookie of each
     *    address: it approves its own sign-in with that same web sign-in, as the password sign-in does;
     *  - a token held while someone else signed in on RomM's website (its sign-in page in the RomM view) is that
     *    other person's: RomM goes by the web sign-in first, so it would act as them only where the cookie is
     *    missing or has run out. It is dropped, and the new person's approved in its place.
     * True when the token changed (stored or dropped): the profile's copy is out of date.
     */
    static boolean ensureToken(Context c, Store.Server s, String base) {
        if (s == null || base == null) return false;
        Store st = new Store(c);
        String session = session(base);
        if (session == null) return false; // no web sign-in here to approve with or to compare
        if (!PAIR_TRIED.add(s.id + "|" + session.hashCode())) return false;
        int epoch;
        synchronized (WHO) { epoch = whoEpoch; }
        boolean changed = false;
        String had = st.token(s.id);
        if (had != null) {
            String byWeb = RommApi.webUserOf(base), byToken = RommApi.userOf(base, had);
            if (byWeb == null || byToken == null || byWeb.equalsIgnoreCase(byToken)) return false; // the same person (or RomM didn't say)
            synchronized (WHO) {
                if (epoch != whoEpoch || !had.equals(st.token(s.id))) return false; // changed meanwhile: not ours to drop
                st.setToken(s.id, null);
            }
            load(c);
            changed = true;
            DebugLog.add(c, DebugLog.EVENT, "This device's own RomM sign-in was another person's than its web sign-in: dropped");
        }
        String[] why = {null};
        String at = PasswordSignIn.approveOwn(c, base, why);
        if (at == null) {
            DebugLog.add(c, DebugLog.EVENT, "This device's own RomM sign-in wasn't approved (" + why[0] + "); the web sign-in works. Not asked again until the app restarts");
            return changed;
        }
        // a profile switch or another sign-in meanwhile: the token would be someone else's now
        synchronized (WHO) {
            if (epoch != whoEpoch || !session.equals(session(base)) || st.token(s.id) != null) {
                DebugLog.add(c, DebugLog.EVENT, "This device's own RomM sign-in was approved, but the sign-in changed meanwhile: not kept");
                return changed;
            }
            st.setToken(s.id, at);
        }
        load(c);
        DebugLog.add(c, DebugLog.EVENT, "This device's own RomM sign-in approved with its web sign-in");
        return true;
    }

    private static String session(String base) {
        return RommApi.cookie(android.webkit.CookieManager.getInstance().getCookie(base), "romm_session");
    }

    /** A line for the event log from code without a screen (RommApi). */
    static void note(String kind, String line) {
        Context c = app;
        if (c != null) DebugLog.add(c, kind, line);
        else android.util.Log.i("ArcadeTV", kind + ": " + line);
    }

    /** The sign-in as raw header lines ("Cookie: ...\r\n"), for a websocket to this server. "" when signed out. */
    static String headers(String url) {
        StringBuilder sb = new StringBuilder();
        String ck = android.webkit.CookieManager.getInstance().getCookie(url);
        if (ck != null && !ck.isEmpty() && ck.indexOf('\r') < 0 && ck.indexOf('\n') < 0) sb.append("Cookie: ").append(ck).append("\r\n");
        String t = bearer(url);
        if (t != null) sb.append("Authorization: Bearer ").append(t).append("\r\n");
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
        String t = bearer(url);
        if (t != null) c.setRequestProperty("Authorization", "Bearer " + t);
    }
}
