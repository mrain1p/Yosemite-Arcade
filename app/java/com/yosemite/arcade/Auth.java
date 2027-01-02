package com.yosemite.arcade;

import android.content.Context;

import java.net.HttpURLConnection;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;

/**
 * How Yosemite Arcade's own requests sign in to RomM. Two ways, both sent when present:
 *   - RomM's web sign-in cookies (shared with the RomM view), plus its CSRF header for changes;
 *   - this device's own token (RomM's device pairing: "sign in with a code", or approved by the device itself with
 *     its web sign-in), as a Bearer header. RomM skips its CSRF check for a request that carries one.
 * The token belongs to one server and is sent only to that server's addresses: home, away, and the one RomM was
 * really reached on when one of them sent the app on (http -> https of the same name). An address saved without
 * having answered as that server (Store.Server.unsure) is not one of them until it does (answeredAt).
 *
 * Who is signed in on this device for a server is one value (SignIn: the token and the web sign-in's cookies per
 * origin) with one writer (replace), and one guard for an answer about it (Stamp), under one lock (WHO).
 */
final class Auth {

    private Auth() { }

    /**
     * The server in use as Auth sends for it: its token with its own origins, one value that never changes. It is
     * swapped whole (one write), and a decision reads it once: a new server's token is never paired with the last
     * server's addresses.
     */
    private static final class Active {
        final String token, serverId, local, remote, reached;

        Active(String token, String serverId, String local, String remote, String reached) {
            this.token = token;
            this.serverId = serverId;
            this.local = local;
            this.remote = remote;
            this.reached = reached;
        }

        boolean ours(String url) {
            String k = Romm.origin(url);
            return k != null && (k.equals(local) || k.equals(remote) || k.equals(reached));
        }
    }

    private static volatile Active active = new Active(null, null, null, null, null);
    /** load and reached write under it (one works from what the other wrote); reading takes no lock. */
    private static final Object ACTIVE = new Object();

    /** The server in use (its id), as last loaded; null before any. */
    static String serverId() { return active.serverId; }
    /** The address Library last reached a server on, when it differs from the stored ones only by scheme or port. */
    private static volatile String reachedServer, reachedAt;
    private static volatile Context app;

    /** Picks up the active server's token (call at start and after switching servers; replace calls it itself). */
    static void load(Context c) {
        app = c.getApplicationContext();
        Witness.init(app);
        Store store = new Store(c);
        synchronized (ACTIVE) {
            Store.Server s = store.active();
            active = s == null ? new Active(null, null, null, null, null)
                    : new Active(store.token(s.id), s.id, own(s, s.local), own(s, s.remote),
                            s.id.equals(reachedServer) ? redirected(reachedAt, own(s, s.local), own(s, s.remote)) : null); // (still its host after an edit, or nothing)
        }
    }

    /**
     * Library found server s answering at this origin. When that is one of its addresses after a redirect (an away
     * address typed as http that RomM moves to https), the token goes there too; any other host never gets it.
     */
    static void reached(Store.Server s, String origin) {
        if (s == null) return;
        String k = redirected(origin, own(s, s.local), own(s, s.remote));
        synchronized (ACTIVE) {
            reachedServer = s.id;
            reachedAt = k;
            Active w = active;
            if (s.id.equals(w.serverId)) active = new Active(w.token, w.serverId, w.local, w.remote, k);
        }
    }

    /** address as one of s's own origins, or null (none, or unsure: not this server's until it answers as it). */
    private static String own(Store.Server s, String address) { return s.sure(address) ? Romm.origin(address) : null; }

    /**
     * Library.choose found s answering at address, an unsure one, with s's own mark: it is one of s's own now. Kept
     * so, its token goes there (load), and the web sign-in follows: from its other address (shareBoth), else the one
     * kept with the person in use (both addresses were edited while neither answered). Any thread.
     */
    static void answeredAt(Store.Server s, String address, Romm.Probe p) {
        Context c = app;
        // its consoles as it answered now (Store.Server.knowsConsoles: what tells it from another RomM at that address)
        if (c != null && s != null && p != null && !p.consoles.isEmpty() && !s.consoles.equals(p.consoles)) {
            s.consoles.clear();
            s.consoles.addAll(p.consoles);
            new Store(c).learnConsoles(s.id, p.consoles);
        }
        Witness.learn(s, Romm.origin(p == null || p.base == null ? address : p.base)); // (and its covers, for when RomM names no consoles)
        String o = Romm.origin(address);
        // its mark as now, from an address it is sure of (S6: an unchecked address is matched against it)
        String mark = s == null ? null : s.markToLearn(address, p);
        if (c != null && mark != null) {
            s.fingerprint = mark;
            new Store(c).learnMark(s.id, mark);
            note(DebugLog.EVENT, "Servers: this server's mark changed (a RomM update or a console added); kept from its own address");
        }
        if (c == null || s == null || o == null || !s.unsure.remove(o)) return;
        if (!new Store(c).nowSure(s.id, o)) return; // (edited meanwhile: that edit decided)
        note(DebugLog.EVENT, "Servers: " + Romm.shortForm(o) + " answered as the same RomM; its sign-in goes there now");
        load(c);
        shareBoth(s);
        if (!webSignedIn(s)) carryWeb(s, Profiles.keptWeb(c, s.id));
    }

    /** The origin reached, when it is the same host as one of the server's addresses but not that address itself; else null. */
    static String redirected(String origin, String local, String remote) {
        String k = Romm.origin(origin), l = Romm.origin(local), r = Romm.origin(remote);
        if (k == null || k.equals(l) || k.equals(r)) return null;
        String h = host(k);
        return h.equals(host(l)) || h.equals(host(r)) ? k : null;
    }

    private static String host(String origin) {
        if (origin == null) return "";
        String h = origin.substring(origin.indexOf("://") + 3);
        int colon = h.lastIndexOf(':');
        return colon > 0 && h.indexOf(']') < colon ? h.substring(0, colon) : h;
    }

    /** True when url is one of the active server's own addresses (where its sign-in may go). */
    static boolean ours(String url) { return active.ours(url); }

    // ---- a sign-in RomM stopped accepting (review S4 / S5) -------------------------------------------------------

    /**
     * Told, on the main thread, once RomM is known to refuse this device's sign-in: a call to one of the active
     * server's addresses got 401 and RomM's "who am I" then refused too. Before this only Home's next load
     * noticed: Search said "Can't reach your server", a console page went blank, a game page said "try again".
     * The screens in front (TvActivity.signInRefused) take the player to signing in again.
     */
    static final Listeners<Runnable> REFUSED = new Listeners<>();
    private static volatile long refusedCheckAt;
    private static final android.os.Handler MAIN_THREAD = new android.os.Handler(android.os.Looper.getMainLooper());

    /** A call RomM answered with code: when it is a refusal from the active server, checks once (at most every 30 s). Any thread. */
    static void answered(String url, int code) {
        // (401 only: RomM answers 403 to a change its CSRF check refused, which RommApi mends and asks again; the check
        // below takes either)
        if (code != 401 || url == null || !ours(url) || !refusalMeansSignIn(url)) return;
        long now = android.os.SystemClock.elapsedRealtime();
        if (now - refusedCheckAt < 30_000) return;
        refusedCheckAt = now;
        final String base = url.substring(0, url.indexOf("/api/"));
        Work.SLOW.execute(() -> {
            int me = RommApi.call("GET", base + "/api/users/me", null).code;
            if (me == 401 || me == 403) MAIN_THREAD.post(() -> REFUSED.each(Runnable::run));
        });
    }

    /**
     * Whether a refusal of this call can mean the sign-in itself stopped working. Not a sign-in being made or ended (a
     * wrong password is a 401), not "who am I" (that is the check itself, and Home asks it on its own), not the
     * sign-out's own calls. Plain logic, for the tests.
     */
    static boolean refusalMeansSignIn(String url) {
        int i = url == null ? -1 : url.indexOf("/api/");
        if (i < 0) return false;
        String path = url.substring(i);
        for (String p : new String[]{"/api/login", "/api/logout", "/api/token", "/api/auth/", "/api/users/me", "/api/devices",
                "/api/client-tokens", "/api/heartbeat", "/api/users/register"}) if (path.startsWith(p)) return false;
        return true;
    }

    /** The token to send to url, or null (none, or not this server's address). */
    private static String bearer(String url) {
        Active w = active; // (read once: the token and the addresses it is checked against are one server's)
        return w.token != null && !w.token.isEmpty() && w.ours(url) ? w.token : null;
    }

    /**
     * A server's own origins, each once, in one spelling (Romm.origin): home, away, and the one it was reached on
     * after a redirect (a Secure cookie is only there, SI-D9). The one list wherever its sign-in is read or cleared.
     */
    static List<String> origins(Store.Server s) {
        List<String> out = new ArrayList<>();
        if (s == null) return out;
        String l = own(s, s.local), r = own(s, s.remote);
        for (String o : new String[]{l, r, s.id.equals(reachedServer) ? redirected(reachedAt, l, r) : null}) {
            if (o != null && !out.contains(o)) out.add(o);
        }
        return out;
    }

    static final String[] ROMM_COOKIES = {"romm_session", "romm_csrftoken"};
    private static final int SIGN_IN_DAYS = 30;

    /**
     * RomM keeps its sign-in in cookies, and cookies belong to one address: signed in at home (192.168...)
     * the away address (https://...) looked signed out, and the other way round. Copies RomM's sign-in from
     * one of the server's addresses to the other, so either opens signed in (the session lives on the server,
     * not in the address): the same person's sign-in, so not a change of who. Only between s's own origins (origins:
     * never one saved unchecked). Returns true when something was copied.
     */
    static boolean share(Store.Server s, String from, String to) {
        String fo = Romm.origin(from), too = Romm.origin(to);
        if (fo == null || too == null || fo.equals(too)) return false;
        List<String> mine = origins(s);
        if (!mine.contains(fo) || !mine.contains(too)) return false;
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
    private static void putCookie(String origin, String name, String v) {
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
        // (reached on the away address, also in the spelling RomM moved it to: http -> https on the same host)
        boolean away = Romm.sameOrigin(first, s.remote)
                || !Romm.sameOrigin(first, s.local) && !host(Romm.origin(first)).isEmpty() && host(Romm.origin(first)).equals(host(Romm.origin(s.remote)));
        String a = away ? s.remote : s.local, b = away ? s.local : s.remote;
        if (!share(s, a, b)) share(s, b, a);
    }

    /** True when RomM's web sign-in (the cookie its live updates, messages and parties need) is on this TV for s. */
    static boolean webSignedIn(Store.Server s) {
        return !web(s).isEmpty();
    }

    /** RomM's web sign-in on the device at s's origins: origin -> (cookie name -> value), only where it has a session. */
    static Map<String, Map<String, String>> web(Store.Server s) {
        Map<String, Map<String, String>> out = new LinkedHashMap<>();
        android.webkit.CookieManager cm = android.webkit.CookieManager.getInstance();
        for (String o : origins(s)) {
            String ck = cm.getCookie(o);
            if (ck == null || RommApi.cookie(ck, "romm_session") == null) continue;
            Map<String, String> j = new LinkedHashMap<>();
            for (String n : ROMM_COOKIES) {
                String v = RommApi.cookie(ck, n);
                if (v != null) j.put(n, v);
            }
            out.put(o, j);
        }
        return out;
    }

    /**
     * Puts a kept web sign-in on s's own addresses, and only there (never an address it no longer has: that may be
     * another server's now). The session lives on the server, not in the address: when the server's address was
     * edited since and nothing is kept for an address it has now, the kept sign-in goes on the ones it has. Not flushed.
     */
    private static void putWeb(Store.Server s, Map<String, Map<String, String>> kept) {
        List<String> mine = origins(s);
        Map<String, String> moved = null;
        boolean any = false;
        for (Map.Entry<String, Map<String, String>> e : kept.entrySet()) {
            String o = Romm.origin(e.getKey());
            if (e.getValue() == null || o == null || e.getValue().get("romm_session") == null) continue;
            if (!mine.contains(o)) { if (moved == null) moved = e.getValue(); continue; }
            any = true;
            for (String n : ROMM_COOKIES) {
                String v = e.getValue().get(n);
                if (v != null) putCookie(o, n, v);
            }
        }
        if (any || moved == null) return;
        for (String o : mine) {
            for (String n : ROMM_COOKIES) {
                String v = moved.get(n);
                if (v != null) putCookie(o, n, v);
            }
        }
    }

    /**
     * A server's address was edited (the same RomM): the web sign-in on the device follows to the new address, when it
     * is one of s's own (origins: not one saved unchecked, until it answers as s). was: web(s) read before the edit
     * was saved. Nothing when the new addresses are signed in already.
     */
    static void carryWeb(Store.Server s, Map<String, Map<String, String>> was) {
        if (s == null || was == null || was.isEmpty()) return;
        synchronized (WHO) {
            if (!web(s).isEmpty()) return;
            putWeb(s, was);
            android.webkit.CookieManager.getInstance().flush();
        }
    }

    /** Takes RomM's web sign-in for this server off the device (all its origins, never another server's: SI-D4). */
    private static void dropWeb(Store.Server s) {
        android.webkit.CookieManager cm = android.webkit.CookieManager.getInstance();
        for (String o : origins(s)) {
            for (String name : ROMM_COOKIES) cm.setCookie(o, name + "=; Path=/; Max-Age=0");
        }
    }

    // ---- who is signed in: one value, one writer, one guard -------------------------------------------------------

    /** A sign-in on this device for one server: its own token, and RomM's web sign-in as cookies per origin. */
    static final class SignIn {
        /** This device's own token, null for none. */
        final String token;
        /** origin -> (cookie name -> value); null: the web sign-in on the device stays as it is (only the token changes). */
        final Map<String, Map<String, String>> cookies;

        SignIn(String token, Map<String, Map<String, String>> cookies) {
            this.token = token;
            this.cookies = cookies;
        }

        /** Nobody: no token, no web sign-in. */
        static SignIn nobody() { return withoutWeb(null); }

        /** This token (null: none) and no web sign-in. */
        static SignIn withoutWeb(String token) { return new SignIn(token, Collections.<String, Map<String, String>>emptyMap()); }

        /** Only the token is put in place (null drops it); the web sign-in stays. */
        static SignIn token(String token) { return new SignIn(token, null); }

        /**
         * Who it is, as a comparable line: the token and the web sign-in's sessions (each once: the same session
         * copied to the other address is the same sign-in; the CSRF cookie RomM renews by itself is not who).
         */
        String who() {
            TreeSet<String> sessions = new TreeSet<>();
            if (cookies != null) {
                for (Map<String, String> j : cookies.values()) {
                    String v = j == null ? null : j.get("romm_session");
                    if (v != null) sessions.add(v);
                }
            }
            return (token == null ? "-" : token) + "|" + sessions;
        }
    }

    /** The sign-in on the device for s now. */
    static SignIn now(Context c, Store.Server s) {
        return new SignIn(s == null ? null : new Store(c).token(s.id), web(s));
    }

    /**
     * The one lock of who is signed in: replace writes under it, and whatever files an answer about a sign-in (a
     * profile's copy, an approved token) checks its Stamp and writes under it too, so no change of who comes between.
     */
    static final Object WHO = new Object();
    /** Each replace this run; guarded by WHO. */
    private static long epoch;

    /**
     * Who was signed in on the device for a server when RomM was asked something: its answer is about that sign-in
     * only. still() (under WHO) says nothing changed it since: no replace, and the same token and sessions (a sign-in
     * on RomM's own website page changes the cookies without replace).
     */
    static final class Stamp {
        private final Context c;
        private final Store.Server s;
        private final long at;
        private final String who;

        private Stamp(Context c, Store.Server s, long at, String who) {
            this.c = c.getApplicationContext();
            this.s = s;
            this.at = at;
            this.who = who;
        }

        boolean still() {
            synchronized (WHO) { return at == epoch && who.equals(now(c, s).who()); }
        }
    }

    /** Who is signed in for s now, to check with still() once RomM answered. */
    static Stamp stamp(Context c, Store.Server s) {
        synchronized (WHO) { return new Stamp(c, s, epoch, now(c, s).who()); }
    }

    /**
     * The only writer of who is signed in on this device for server s (rule 2): a sign-in by code or password,
     * sign-out, a profile switch, adding someone, removing or re-pointing a server. Puts to in place: the token, and
     * when to has cookies, the web sign-in at s's own origins only (another server's stays, SI-D4). A Stamp taken
     * before is stale after it (SI-D13, SI-D11). Any thread; what Auth sends is reloaded.
     */
    static void replace(Context c, Store.Server s, SignIn to) { replaceIf(c, s, null, to); }

    /** replace, only while was is still true (null: always). The stamp after it, or null when nothing was written. */
    static Stamp replaceIf(Context c, Store.Server s, Stamp was, SignIn to) {
        if (s == null || to == null) return null;
        Stamp after;
        synchronized (WHO) {
            if (was != null && !was.still()) return null;
            epoch++;
            new Store(c).setToken(s.id, to.token);
            if (to.cookies != null) {
                dropWeb(s);
                putWeb(s, to.cookies);
                android.webkit.CookieManager.getInstance().flush();
            }
            after = new Stamp(c, s, epoch, now(c, s).who());
        }
        load(c);
        return after;
    }

    /** Signs this device out of the active server completely: RomM's web sign-in there and its own token. */
    static void signOut(Context c) {
        Store.Server s = new Store(c).active();
        if (s != null) { endAtServer(c, s, false); replace(c, s, SignIn.nobody()); }
        else load(c);
    }

    /**
     * Tells RomM the sign-ins this device is about to forget for s are over (Phase 5 X10: signing out or removing a
     * server was local only, so a copied token stayed good at RomM). Called just before they are forgotten: what is
     * kept now is read here, the calls go on a worker, to s's own sure addresses only (rule 2), the first that answers.
     * everyone: the sign-ins kept for each person on this device too (removing the server), not only the one in use.
     */
    static void endAtServer(Context c, Store.Server s, boolean everyone) {
        Runnable r = endJob(c, s, everyone, null, others(c, s));
        if (r != null) Work.NET.execute(r);
    }

    /**
     * The calls endAtServer makes, read now and run later (null: nothing to tell): for a caller that must wait for
     * them, as one whose process ends next (a person removed while using the device, Reset). person: only that
     * person's sign-in on this device (removing them from it), with RomM's web sign-in only if they are the one using
     * it; null: as endAtServer.
     * staying: the other servers saved here, which keep their sign-ins. One of them can be the same RomM saved a
     * second time: RomM files both under this one device and person, and ending that device's sign-ins signed the
     * entry that stays out too. Asked of each with its own sign-in at its own address (rule 2); where it is the same
     * device there, the sign-in is left for it.
     */
    static Runnable endJob(Context c, Store.Server s, boolean everyone, Profiles.Profile person, List<Store.Server> staying) {
        if (s == null) return null;
        final List<String> at = origins(s);
        final List<String> tokens = new ArrayList<>();
        boolean current = person == null || person.id.equals(Profiles.activeId(c, s.id));
        String t = current ? new Store(c).token(s.id) : null;
        if (person != null && person.token != null) tokens.add(person.token);
        if (t != null && !tokens.contains(t)) tokens.add(t);
        if (everyone) for (Profiles.Profile f : Profiles.list(c, s.id)) if (f.token != null && !tokens.contains(f.token)) tokens.add(f.token);
        final java.util.Map<String, String> cookies = new java.util.HashMap<>();
        // (the web sign-in is the person using the device: someone else removed must not sign them out of it)
        if (current) try { for (String o : at) cookies.put(o, android.webkit.CookieManager.getInstance().getCookie(o)); } catch (Exception ignored) { }
        final String device = PasswordSignIn.deviceIdentifier(c);
        final Context app = c.getApplicationContext();
        if (at.isEmpty()) return null;
        final java.util.Map<String, List<String>> theirs = new java.util.LinkedHashMap<>(); // address -> its tokens
        final java.util.Set<String> theirWeb = new java.util.HashSet<>();
        for (Store.Server x : staying) {
            List<String> ts = new ArrayList<>();
            String xt = new Store(c).token(x.id);
            if (xt != null) ts.add(xt);
            for (Profiles.Profile f : Profiles.list(c, x.id)) if (f.token != null && !ts.contains(f.token)) ts.add(f.token);
            for (String o : origins(x)) {
                if (!ts.isEmpty()) theirs.put(o, ts);
                try { theirWeb.add(String.valueOf(RommApi.cookie(android.webkit.CookieManager.getInstance().getCookie(o), "romm_session"))); } catch (Exception ignored) { }
            }
        }
        for (java.util.Iterator<java.util.Map.Entry<String, String>> i = cookies.entrySet().iterator(); i.hasNext(); ) {
            String web = RommApi.cookie(i.next().getValue(), "romm_session"); // (cookies know no ports: two entries of one host share it)
            if (web != null && theirWeb.contains(web)) i.remove();
        }
        return () -> {
            int ended = 0;
            java.util.Set<String> keep = new java.util.HashSet<>(); // this device as the other servers' sign-ins know it
            if (!tokens.isEmpty()) for (java.util.Map.Entry<String, List<String>> x : theirs.entrySet())
                for (String xt : x.getValue()) { String row = RommApi.deviceRow(x.getKey(), xt, device); if (row != null) keep.add(row); }
            for (String o : at) {
                if (!Romm.probe(o, 3000).isRomm) continue;
                for (int i = 0; i < Math.max(1, tokens.size()); i++) {
                    if (RommApi.endAtServer(o, tokens.isEmpty() ? null : tokens.get(i), i == 0 ? cookies.get(o) : null, device, keep)) ended++;
                }
                break;
            }
            DebugLog.add(app, DebugLog.EVENT, "Sign-out told RomM: " + ended + " of " + tokens.size() + " of this device's sign-ins ended there");
        };
    }

    /** Every saved server but s. */
    static List<Store.Server> others(Context c, Store.Server s) {
        List<Store.Server> out = new ArrayList<>();
        for (Store.Server x : new Store(c).servers()) if (!x.id.equals(s.id)) out.add(x);
        return out;
    }

    /** Runs job on a thread of its own and waits for it, ms at most (a server that doesn't answer holds nothing up). */
    static void waitFor(Runnable job, long ms) {
        if (job == null) return;
        Thread th = new Thread(job, "end-at-server");
        th.start();
        try { th.join(ms); } catch (InterruptedException ignored) { Thread.currentThread().interrupt(); }
    }

    /** Web sign-ins this run already looked at (server id | session hash): approved or checked once each. */
    private static final java.util.Set<String> PAIR_TRIED = java.util.Collections.synchronizedSet(new java.util.HashSet<String>());

    /**
     * Worker thread, after RomM answered at base for whoever is signed in. Keeps this device's own token the web
     * sign-in's person's, once per web sign-in per run:
     *  - a device signed in on RomM's website only (in the RomM view, its sign-in panel, or a password sign-in whose
     *    device approval didn't complete) holds no token, and its changes then hang on the CSRF cookie of each
     *    address: it approves its own sign-in with that same web sign-in, as the password sign-in does;
     *  - a token held while someone else signed in on RomM's website (its sign-in page in the RomM view) is that
     *    other person's: RomM goes by the web sign-in first, so it would act as them only where the cookie is
     *    missing or has run out. It is dropped, and the new person's approved in its place.
     * Each write is replaceIf with the stamp of the sign-in it was worked out for: after a profile switch or another
     * sign-in meanwhile nothing is kept. True when the token changed (stored or dropped): the profile's copy is out of date.
     */
    static boolean ensureToken(Context c, Store.Server s, String base) {
        if (s == null || base == null) return false;
        String session = session(base);
        if (session == null) return false; // no web sign-in here to approve with or to compare
        if (!PAIR_TRIED.add(s.id + "|" + session.hashCode())) return false;
        Stamp asked = stamp(c, s);
        boolean changed = false;
        String had = new Store(c).token(s.id);
        if (had != null) {
            String byWeb = RommApi.webUserOf(base), byToken = RommApi.userOf(base, had);
            if (byWeb == null || byToken == null || byWeb.equalsIgnoreCase(byToken)) return false; // the same person (or RomM didn't say)
            asked = replaceIf(c, s, asked, SignIn.token(null));
            if (asked == null) return false; // changed meanwhile: not ours to drop
            changed = true;
            DebugLog.add(c, DebugLog.EVENT, "This device's own RomM sign-in was another person's than its web sign-in: dropped");
        }
        String[] why = {null};
        String at = PasswordSignIn.approveOwn(c, base, why);
        if (at == null) {
            DebugLog.add(c, DebugLog.EVENT, "This device's own RomM sign-in wasn't approved (" + why[0] + "); the web sign-in works. Not asked again until the app restarts");
            return changed;
        }
        if (replaceIf(c, s, asked, SignIn.token(at)) == null) {
            DebugLog.add(c, DebugLog.EVENT, "This device's own RomM sign-in was approved, but the sign-in changed meanwhile: not kept");
            return changed;
        }
        DebugLog.add(c, DebugLog.EVENT, "This device's own RomM sign-in approved with its web sign-in");
        return true;
    }

    /** Web sign-ins a token was already renewed for this run (server id | session hash): once each. */
    private static final java.util.Set<String> RENEW_TRIED = java.util.Collections.synchronizedSet(new java.util.HashSet<String>());

    /**
     * Worker thread, after RomM refused a change this device's token should be allowed (403 on a save's picture): the
     * token is from a sign-in older than something the app asks for now (PasswordSignIn.SCOPES grew), and RomM never
     * widens a token. With a web sign-in at base the device approves itself a new one, as ensureToken does, once per
     * web sign-in per run; signed in by code alone there is nothing to approve with, and only signing in again helps.
     * True: a new token is kept, the refused call is worth one more try. The old token ends at sign-out with the rest
     * of this device's (endAtServer).
     */
    static boolean renewToken(Context c, String base) {
        Store.Server s = new Store(c).active();
        if (s == null || base == null || !ours(base)) return false;
        String session = session(base);
        if (session == null) {
            DebugLog.add(c, DebugLog.EVENT, "This device's RomM sign-in is older than what the app asks for now, and there is no web sign-in to renew it with: sign out and in again");
            return false;
        }
        if (!RENEW_TRIED.add(s.id + "|" + session.hashCode())) return false;
        Stamp asked = stamp(c, s);
        String[] why = {null};
        String at = PasswordSignIn.approveOwn(c, base, why);
        if (at == null) {
            DebugLog.add(c, DebugLog.EVENT, "This device's RomM sign-in wasn't renewed (" + why[0] + ")");
            return false;
        }
        if (replaceIf(c, s, asked, SignIn.token(at)) == null) return false; // the sign-in changed meanwhile: not kept
        DebugLog.add(c, DebugLog.EVENT, "This device's RomM sign-in renewed with its web sign-in (RomM had refused a change it should allow)");
        Profiles.sync(c, s, base);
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
