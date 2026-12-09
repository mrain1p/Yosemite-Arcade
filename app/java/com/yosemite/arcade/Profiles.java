package com.yosemite.arcade;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Profiles: several RomM accounts on one TV ("Who's playing?"). Each person signs in once with their own account
 * (the "+" on the picker runs the normal sign-in); the TV keeps a copy of each one's sign-in (RomM's web cookies
 * for the server's home and away address + the device token) and their own few settings (visible / hidden, others
 * can join, recent searches, messages waiting). Controllers, players and picture settings stay the TV's.
 *
 * The profile list follows whoever is signed in: each library load asks RomM who that is and keeps that person's
 * sign-in fresh, so the first sign-in becomes the first profile without any set-up.
 *
 * Switching restores the other person's sign-in and starts the app again (a new process): every cache, the
 * hangout, a party and the website view start clean as that person. Profiles are per server for now (the
 * master plan, 8h, has profiles across servers for later).
 */
final class Profiles {
    private Profiles() { }

    static final class Profile {
        String id, name;
        int userId;
        String token;
        JSONObject cookies = new JSONObject(); // origin -> {romm_session, romm_csrftoken}
        JSONObject prefs = new JSONObject();   // that person's own settings (PREFS)
        long used;
    }

    private static final Object LOCK = new Object();
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private static SharedPreferences p(Context c) {
        return Prefs.file(c, Prefs.MAIN);
    }

    private static String key(String serverId) { return "profiles_" + serverId; }

    // ---- reading ---------------------------------------------------------------------------------------------

    static List<Profile> list(Context c, String serverId) {
        List<Profile> out = new ArrayList<>();
        if (serverId == null) return out;
        try {
            JSONObject o = new JSONObject(p(c).getString(key(serverId), "{}"));
            JSONArray a = o.optJSONArray("list");
            for (int i = 0; a != null && i < a.length(); i++) {
                JSONObject j = a.optJSONObject(i);
                if (j == null || j.optString("id").isEmpty()) continue; // (one bad entry never drops the rest, CL-C9)
                Profile f = new Profile();
                f.id = j.getString("id");
                f.name = j.optString("name", "");
                f.userId = j.optInt("userId");
                f.token = j.isNull("token") ? null : j.optString("token", null);
                JSONObject ck = j.optJSONObject("cookies");
                if (ck != null) f.cookies = ck;
                JSONObject pr = j.optJSONObject("prefs");
                if (pr != null) f.prefs = pr;
                f.used = j.optLong("used");
                out.add(f);
            }
        } catch (Exception ignored) { }
        return out;
    }

    static String activeId(Context c, String serverId) {
        if (serverId == null) return null;
        try { return new JSONObject(p(c).getString(key(serverId), "{}")).optString("active", null); }
        catch (Exception e) { return null; }
    }

    /** The profiles of the server in use. */
    static List<Profile> list(Context c) {
        Store.Server s = new Store(c).active();
        return s == null ? new ArrayList<Profile>() : list(c, s.id);
    }

    /** The person using the TV now (null before the first sign-in was seen). */
    static Profile active(Context c) {
        Store.Server s = new Store(c).active();
        if (s == null) return null;
        String id = activeId(c, s.id);
        for (Profile f : list(c, s.id)) if (f.id.equals(id)) return f;
        return null;
    }

    /** Each person's own colour on this TV: by their place in the list, so two people never share one. */
    static int colour(Context c, Profile p) {
        List<Profile> l = list(c);
        for (int i = 0; i < l.size(); i++) if (l.get(i).id.equals(p.id)) return Look.FACES[i % Look.FACES.length];
        return Look.face(p.name);
    }

    /** Ask "Who's playing?" when the app starts: only when more than one person uses this TV. */
    static boolean askAtStart(Context c) { return list(c).size() >= 2; }

    private static void write(Context c, String serverId, List<Profile> l, String active) { write(c, serverId, l, active, null); }

    /** addingFrom: "Add someone" is under way from this profile (kept on disk: the process may end meanwhile, SI-D5). */
    private static void write(Context c, String serverId, List<Profile> l, String active, String addingFrom) {
        try {
            JSONArray a = new JSONArray();
            for (Profile f : l) {
                JSONObject j = new JSONObject();
                j.put("id", f.id);
                j.put("name", f.name);
                j.put("userId", f.userId);
                j.put("token", f.token == null ? JSONObject.NULL : f.token);
                j.put("cookies", f.cookies);
                j.put("prefs", f.prefs);
                j.put("used", f.used);
                a.put(j);
            }
            JSONObject o = new JSONObject();
            o.put("list", a);
            if (active != null) o.put("active", active);
            if (addingFrom != null) o.put("addingFrom", addingFrom);
            p(c).edit().putString(key(serverId), o.toString()).commit(); // commit: a switch ends this process soon
        } catch (Exception ignored) { }
    }

    // ---- keeping up with who is signed in ----------------------------------------------------------------------

    /**
     * Worker thread, after RomM answered for the signed-in user at base: that person becomes (or stays) the active
     * profile, with a fresh copy of their sign-in. Someone signing in as another person from Settings shows up here
     * as a new profile too.
     */
    static void sync(Context c, Store.Server s, String base) {
        if (s == null || base == null) return;
        // the sign-in RomM is asked with: its answer names this sign-in's person, and is filed under no other
        final long epoch = Auth.whoEpoch();
        final String askedToken = new Store(c).token(s.id);
        final String askedCookies = cookiesNow(s).toString();
        JSONObject me = Library.json(base + "/api/users/me");
        if (me == null) return;
        String name = RommApi.str(me, "username");
        int uid = me.optInt("id");
        if (name == null || name.isEmpty()) return;
        boolean someoneElse;
        synchronized (LOCK) {
            String token = new Store(c).token(s.id);
            JSONObject cookies = cookiesNow(s);
            // a profile switch, "Add someone" or a sign-out came in between: the sign-in on the device is not the one
            // that was asked with any more, so this answer is about nobody here now (the next screen asks again)
            if (epoch != Auth.whoEpoch() || !same(askedToken, token) || !askedCookies.equals(cookies.toString())) return;
            List<Profile> l = list(c, s.id);
            String was = activeId(c, s.id);
            Profile f = find(l, uid, name);
            boolean isNew = f == null;
            if (isNew) {
                f = new Profile();
                f.id = UUID.randomUUID().toString();
                if (l.isEmpty()) f.prefs = prefsNow(c); // the first profile keeps the TV's settings; an added one starts with defaults
                l.add(f);
            }
            if (was != null && !was.equals(f.id)) {
                // someone else than the profile in use (a sign-in as another person from Settings): the settings in
                // place are the last person's. They go back to that profile, and this person's own come in.
                for (Profile o : l) if (o.id.equals(was)) o.prefs = prefsNow(c);
                putPrefs(c, f.prefs);
            } else if (was == null && !isNew) putPrefs(c, f.prefs); // back after a sign-out, which put the defaults in place
            String known = Presence.knownMe();
            someoneElse = known != null && !known.equalsIgnoreCase(name);
            f.name = name;
            f.userId = uid;
            // never an empty sign-in over a kept one: a token with no cookie here (another server's switch cleared them
            // once) must not wipe the person's kept web sign-in (SI-D4)
            if (token != null) f.token = token;
            if (cookies.length() > 0) f.cookies = cookies;
            f.used = System.currentTimeMillis();
            write(c, s.id, l, f.id);
        }
        if (someoneElse) {
            // signed in as someone else without the picker (Settings): forget what the app knew of the last person;
            // the last person's party can't carry on as the new one (Settings asked before the sign-in opened)
            MAIN.post(() -> { if (Party.in()) Party.leave(); });
            Who.person(false); // (the hangout carries a name: come back as this person)
        }
    }

    private static Profile find(List<Profile> l, int uid, String name) {
        for (Profile f : l) if (uid > 0 && f.userId == uid) return f;
        for (Profile f : l) if (f.name != null && f.name.equalsIgnoreCase(name)) return f;
        return null;
    }

    /** Keeps the active person's sign-in and settings as they are now (before switching away or adding someone). */
    private static boolean same(String a, String b) { return a == null ? b == null : a.equals(b); }

    private static void keepCurrent(Context c, Store.Server s) {
        synchronized (LOCK) {
            String id = activeId(c, s.id);
            if (id == null) return;
            List<Profile> l = list(c, s.id);
            for (Profile f : l) {
                if (!f.id.equals(id)) continue;
                JSONObject ck = cookiesNow(s);
                String t = new Store(c).token(s.id);
                if (ck.length() > 0 || t != null) { f.cookies = ck; f.token = t; } // signed out meanwhile: keep the last
                f.prefs = prefsNow(c);
            }
            write(c, s.id, l, id);
        }
    }

    // ---- cookies + settings ------------------------------------------------------------------------------------

    private static JSONObject cookiesNow(Store.Server s) {
        JSONObject out = new JSONObject();
        android.webkit.CookieManager cm = android.webkit.CookieManager.getInstance();
        for (String a : Auth.addresses(s)) { // (also the https address RomM sent it to: a Secure cookie is only there, SI-D9)
            String o = a == null ? null : Romm.origin(a);
            String ck = o == null ? null : cm.getCookie(o);
            if (ck == null || RommApi.cookie(ck, "romm_session") == null || out.has(o)) continue;
            try {
                JSONObject j = new JSONObject();
                for (String n : Auth.ROMM_COOKIES) {
                    String v = RommApi.cookie(ck, n);
                    if (v != null) j.put(n, v);
                }
                out.put(o, j);
            } catch (Exception ignored) { }
        }
        return out;
    }

    /** The person's own settings in place now (Prefs.PERSON, each with its own type). */
    private static JSONObject prefsNow(Context c) { return Prefs.personNow(p(c)); }

    /** That person's settings in place of the current ones (missing = the default). */
    private static void putPrefs(Context c, JSONObject j) {
        SharedPreferences.Editor e = p(c).edit();
        Prefs.putPerson(e, j);
        e.commit();
    }

    /**
     * Another server is the one in use (Who.server): the person's own settings in place go back to their profile on
     * the server left, and those of the person signed in on the new one come in (none yet: the defaults). Before,
     * a server switch carried one person's inbox, Visibility and searches to another server (ST-D1, TG-D4).
     */
    static void serverChanged(Context c, String fromId, String toId) {
        synchronized (LOCK) {
            if (fromId != null) {
                String id = activeId(c, fromId);
                if (id != null) {
                    List<Profile> l = list(c, fromId);
                    for (Profile f : l) if (f.id.equals(id)) f.prefs = prefsNow(c);
                    write(c, fromId, l, id);
                }
            }
            JSONObject next = null;
            if (toId != null) {
                String id = activeId(c, toId);
                for (Profile f : list(c, toId)) if (f.id.equals(id)) next = f.prefs;
            }
            putPrefs(c, next);
        }
    }

    /** Replaces RomM's sign-in on this TV with f's (null = nobody), then runs then on the main thread. */
    private static void putSignIn(Context c, Store.Server s, Profile f, Runnable then) {
        final Context app = c.getApplicationContext();
        // the token as Store keeps it, written at once: a switch ends this process soon
        SharedPreferences.Editor e = p(app).edit();
        if (f == null || f.token == null) e.remove("token_" + s.id); else e.putString("token_" + s.id, f.token);
        Auth.whoChanges(e::commit); // (a token Auth.ensureToken approved for the one before is never kept after this)
        Auth.load(app);
        final android.webkit.CookieManager cm = android.webkit.CookieManager.getInstance();
        Auth.dropWeb(s); // this server's sign-in only: another server's stays (SI-D4)
        MAIN.post(() -> {
            if (f != null) {
                java.util.Iterator<String> it = f.cookies.keys();
                while (it.hasNext()) {
                    String origin = it.next();
                    JSONObject j = f.cookies.optJSONObject(origin);
                    if (j == null) continue;
                    for (String n : Auth.ROMM_COOKIES) {
                        String v = j.optString(n, null);
                        if (v != null) Auth.putCookie(origin, n, v);
                    }
                }
            }
            cm.flush();
            Auth.shareBoth(s);
            MAIN.post(then);
        });
    }

    // ---- switching, adding, removing ---------------------------------------------------------------------------

    /** Switches the TV to that person and starts the app again as them (in the library). Main thread. */
    static void switchTo(final Activity a, String profileId) {
        final Store.Server s = new Store(a).active();
        if (s == null) return;
        if (profileId.equals(activeId(a, s.id))) { a.finish(); return; }
        Profile t = null;
        for (Profile f : list(a, s.id)) if (f.id.equals(profileId)) t = f;
        if (t == null) return;
        // first of all: a library load in flight that answers now is about nobody here (sync's epoch check), so it
        // can't file the last person's settings under the next one (SI-D11)
        Auth.whoChanges(() -> { });
        keepCurrent(a, s);
        DebugLog.add(a, DebugLog.EVENT, "Profiles: switching to " + t.name);
        // a party isn't carried over to another person: the others see us leave
        boolean partying = Party.in();
        if (partying) Party.leave();
        final Profile to = t;
        synchronized (LOCK) { write(a, s.id, list(a, s.id), to.id); }
        putPrefs(a, to.prefs);
        putSignIn(a, s, to, () -> MAIN.postDelayed(() -> restart(a), partying ? 800 : 0));
    }

    /** Before "+": the current person is kept and the TV is signed out, ready for someone new to sign in. */
    static void startAdding(Activity a) {
        Store.Server s = new Store(a).active();
        if (s == null) return;
        keepCurrent(a, s);
        adding = activeId(a, s.id);
        synchronized (LOCK) { write(a, s.id, list(a, s.id), null, adding); } // nobody until the new person signs in
        DebugLog.add(a, DebugLog.EVENT, "Profiles: adding someone");
        if (Party.in()) Party.leave(); // the picker asked first: signing this person out takes them out of it
        putPrefs(a, null);
        putSignIn(a, s, null, () -> { });
    }

    /** The profile to go back to when adding was cancelled. */
    private static String adding;

    /** The sign-in screen answered: someone new signed in -> start as them; cancelled -> back to who it was. */
    static void addResult(final Activity a, boolean signedIn) {
        final Store.Server s = new Store(a).active();
        String back = adding;
        adding = null;
        if (s == null) return;
        if (back == null) back = addingFrom(a, s.id); // (the process was ended while the sign-in screen was up)
        if (signedIn) { restart(a); return; }
        Profile was = null;
        for (Profile f : list(a, s.id)) if (f.id.equals(back)) was = f;
        if (was == null) return;
        DebugLog.add(a, DebugLog.EVENT, "Profiles: adding cancelled, back to " + was.name);
        synchronized (LOCK) { write(a, s.id, list(a, s.id), was.id); }
        putPrefs(a, was.prefs);
        putSignIn(a, s, was, () -> { });
    }

    private static String addingFrom(Context c, String serverId) {
        try { return new JSONObject(p(c).getString(key(serverId), "{}")).optString("addingFrom", null); }
        catch (Exception e) { return null; }
    }

    /**
     * At the app's start: an "Add someone" that never finished (the process ended during it, or the server's own
     * website sign-in was left with Back) left nobody active and nobody signed in. The person it started from comes
     * back, signed in as they were kept (SI-D5). Nothing happens once anyone signed in (sync wrote them active).
     */
    static void finishAdding(Activity a) {
        Store.Server s = new Store(a).active();
        if (s == null || activeId(a, s.id) != null || adding != null) return;
        String back = addingFrom(a, s.id);
        if (back == null || new Store(a).token(s.id) != null || Auth.webSignedIn(s)) return;
        Profile was = null;
        for (Profile f : list(a, s.id)) if (f.id.equals(back)) was = f;
        if (was == null) return;
        DebugLog.add(a, DebugLog.EVENT, "Profiles: an unfinished Add someone; back to " + was.name);
        synchronized (LOCK) { write(a, s.id, list(a, s.id), was.id); }
        putPrefs(a, was.prefs);
        putSignIn(a, s, was, () -> { });
    }

    /** Takes a person off this TV (their account on the server stays). The active one: the TV signs out too. */
    static void remove(Activity a, String profileId) {
        Store.Server s = new Store(a).active();
        if (s == null) return;
        boolean wasActive;
        List<Profile> rest = new ArrayList<>();
        synchronized (LOCK) {
            List<Profile> l = list(a, s.id);
            wasActive = profileId.equals(activeId(a, s.id));
            for (Profile f : l) if (!f.id.equals(profileId)) rest.add(f); else { ChatStore.forget(a, s.id, f.name); Outbox.forget(a, s.id, f.name); } // (their chats on a phone go too)
            write(a, s.id, rest, wasActive ? null : activeId(a, s.id));
        }
        DebugLog.add(a, DebugLog.EVENT, "Profiles: removed one (" + rest.size() + " left)");
        if (!wasActive) return;
        if (Party.in()) Party.leave();
        if (rest.isEmpty()) { putPrefs(a, null); putSignIn(a, s, null, () -> restart(a)); return; }
        Profile next = rest.get(0);
        for (Profile f : rest) if (f.used > next.used) next = f;
        synchronized (LOCK) { write(a, s.id, rest, next.id); }
        putPrefs(a, next.prefs);
        putSignIn(a, s, next, () -> restart(a));
    }

    /** Signing out (Settings): the person using the TV is taken off it; the next sign-in becomes a profile again. */
    static void forgetActive(Context c) {
        Store.Server s = new Store(c).active();
        if (s == null) return;
        synchronized (LOCK) {
            String id = activeId(c, s.id);
            List<Profile> rest = new ArrayList<>();
            for (Profile f : list(c, s.id)) if (!f.id.equals(id)) rest.add(f); else { ChatStore.forget(c, s.id, f.name); Outbox.forget(c, s.id, f.name); } // (their chats on a phone go too)
            write(c, s.id, rest, null);
            putPrefs(c, null); // their inbox, searches and visibility are not the next person's
        }
    }

    /** A server was removed from this device: its people, their sign-ins and (on a phone) their chats go with it. */
    static void forgetServer(Context c, String serverId) {
        synchronized (LOCK) {
            for (Profile f : list(c, serverId)) { ChatStore.forget(c, serverId, f.name); Outbox.forget(c, serverId, f.name); }
            p(c).edit().remove(key(serverId)).commit();
        }
    }

    /**
     * Reset (Settings › Server & sign-in): out of the party and the hangout, every store emptied (Prefs.wipeAll), then
     * a new process, as a profile switch does: nothing kept in memory outlives the reset. With no server left the
     * library opens the first-run setup. Asked first by the caller (Party.askFirst, then a confirm).
     */
    static void reset(final Activity a) {
        if (Party.in()) Party.leave();
        Who.person(true); // (out of the hangout, which carries the last person's name)
        Toasts.show(a, "Resetting…", Toasts.INFO, 4000);
        // everything is erased on a worker (thousands of cached pictures on a slow TV used to freeze the screen
        // here, CL-D1)
        SettingsKit.BG.execute(() -> {
            Prefs.wipeAll(a);
            a.runOnUiThread(() -> restart(a));
        });
    }

    /** A fresh start of the app in the library, in a new process (RestartActivity ends this one). */
    static void restart(final Activity a) {
        // a moment for the event log's write (half a second behind) before this process ends
        MAIN.postDelayed(() -> {
            a.startActivity(new Intent(a, RestartActivity.class)
                    .putExtra(RestartActivity.EXTRA_PID, android.os.Process.myPid())
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_NO_ANIMATION));
            a.overridePendingTransition(0, 0);
        }, 700);
    }
}
