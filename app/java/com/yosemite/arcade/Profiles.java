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
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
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
        String pin;     // their PIN on this device, as ProfilePin keeps it (never the digits); null: none
        int pinFails;   // wrong PINs in a row
        long pinUntil;  // no PIN taken before this time (ms): too many wrong ones
    }

    /** The profiles are written under Auth.WHO, the lock of who is signed in: no change of who comes between a check and a write. */
    private static final Object LOCK = Auth.WHO;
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
                f.pin = j.isNull("pin") ? null : j.optString("pin", null);
                f.pinFails = j.optInt("pinFails");
                f.pinUntil = j.optLong("pinUntil");
                out.add(f);
            }
        } catch (Exception e) {
            DebugLog.add(c, DebugLog.ERROR, "Profiles: the saved list could not be read (" + e.getClass().getSimpleName() + ")");
        }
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

    /**
     * The people saved on this device for the server in use other than the person using it now: who a sign-out or a
     * sign-in that ran out leads to. None: the sign-in screen is next, else Who's playing. The one answer for it.
     */
    static List<Profile> othersHere(Context c) {
        Store.Server s = new Store(c).active();
        return s == null ? new ArrayList<Profile>() : others(list(c, s.id), activeId(c, s.id));
    }

    /** Of l, everyone but the person activeId (null: nobody is in use). */
    static List<Profile> others(List<Profile> l, String activeId) {
        List<Profile> out = new ArrayList<>();
        for (Profile f : l) if (!f.id.equals(activeId)) out.add(f);
        return out;
    }

    /** The web sign-in kept with the person in use on a server (their profile's copy), or null. */
    static Map<String, Map<String, String>> keptWeb(Context c, String serverId) {
        String id = activeId(c, serverId);
        if (id == null) return null;
        for (Profile f : list(c, serverId)) if (f.id.equals(id)) return cookies(f.cookies);
        return null;
    }

    /** The person using the TV now (null before the first sign-in was seen). */
    static Profile active(Context c) {
        Store.Server s = new Store(c).active();
        if (s == null) return null;
        String id = activeId(c, s.id);
        for (Profile f : list(c, s.id)) if (f.id.equals(id)) return f;
        return null;
    }

    /**
     * This device's person on the server in use, by account name, as others see it: the person in use (their profile,
     * kept on the device: known at once, before any connection), else the name the hangout came in under; "" when
     * neither is known yet. One answer for whatever names us: a phone as a controller (PadActivity), a phone's chat
     * history (ChatStore.who). A controller phone opened from a code once said "Phone": the hangout wasn't in yet.
     */
    static String myName(Context c) {
        Profile p = c == null ? null : active(c);
        return nameOf(p == null ? null : p.name, Hangout.me());
    }

    /** myName's choice, plain: the profile's name, else the hangout's, else "". */
    static String nameOf(String profile, String hangout) {
        if (profile != null && !profile.trim().isEmpty()) return profile.trim();
        return hangout == null ? "" : hangout.trim();
    }

    /** Each person's own colour on this TV: by their place in the list, so two people never share one. */
    static int colour(Context c, Profile p) {
        List<Profile> l = list(c);
        for (int i = 0; i < l.size(); i++) if (l.get(i).id.equals(p.id)) return Look.FACES[i % Look.FACES.length];
        return Look.face(p.name);
    }

    /** One person's saved profile, by id, on the server in use; null when not there. */
    static Profile byId(Context c, String id) {
        if (id == null) return null;
        for (Profile f : list(c)) if (f.id.equals(id)) return f;
        return null;
    }

    interface Change { void on(Profile p); }

    /** Changes one person's PIN fields (ProfilePin) and writes them, the person in use left as is. */
    static void changePin(Context c, String id, Change change) {
        Store.Server s = new Store(c).active();
        if (s == null || id == null) return;
        synchronized (LOCK) {
            List<Profile> l = list(c, s.id);
            for (Profile f : l) if (f.id.equals(id)) change.on(f);
            write(c, s.id, l, activeId(c, s.id));
        }
    }

    /** Ask "Who's playing?" when the app starts: only when more than one person uses this TV. */
    static boolean askAtStart(Context c) { return list(c).size() >= 2; }

    private static void write(Context c, String serverId, List<Profile> l, String active) { write(c, serverId, l, active, null); }

    /** addingFrom: "Add someone" is under way from this profile (kept on disk: the process may end meanwhile, SI-D5). */
    private static void write(Context c, String serverId, List<Profile> l, String active, String addingFrom) {
        // a saved list that can't be read was read as no one: writing now would put that empty list over the real one
        if (!readable(c, serverId)) {
            DebugLog.add(c, DebugLog.ERROR, "Profiles: the saved list can't be read; it is kept as it is, not written over");
            return;
        }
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
                if (f.pin != null) { j.put("pin", f.pin); j.put("pinFails", f.pinFails); j.put("pinUntil", f.pinUntil); }
                a.put(j);
            }
            JSONObject o = new JSONObject();
            o.put("list", a);
            if (active != null) o.put("active", active);
            if (addingFrom != null) o.put("addingFrom", addingFrom);
            // commit: a switch ends this process soon
            if (!p(c).edit().putString(key(serverId), o.toString()).commit()) DebugLog.add(c, DebugLog.ERROR, "Profiles: the list not written");
        } catch (Exception e) { DebugLog.add(c, DebugLog.ERROR, "Profiles: the list not written (" + e.getClass().getSimpleName() + ")"); }
    }

    /** The saved list is absent, or a JSON object whose "list" (when there) is an array: what list() can read. */
    private static boolean readable(Context c, String serverId) {
        try {
            String s = p(c).getString(key(serverId), null);
            if (s == null || s.isEmpty()) return true;
            Object l = new JSONObject(s).opt("list");
            return l == null || l instanceof JSONArray;
        } catch (Exception e) {
            return false;
        }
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
        final Auth.Stamp asked = Auth.stamp(c, s);
        JSONObject me = Library.json(base + "/api/users/me");
        if (me == null) return;
        String name = RommApi.str(me, "username");
        int uid = me.optInt("id");
        if (name == null || name.isEmpty()) return;
        boolean someoneElse;
        synchronized (LOCK) {
            // a profile switch, "Add someone", a sign-out or a sign-in on RomM's page came in between: the sign-in on the
            // device is not the one that was asked with any more, so this answer is about nobody here now (the next
            // screen asks again)
            if (!asked.still()) return;
            Auth.SignIn now = Auth.now(c, s);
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
            if (now.token != null) f.token = now.token;
            if (!now.cookies.isEmpty()) f.cookies = json(now.cookies);
            f.used = System.currentTimeMillis();
            write(c, s.id, l, f.id);
        }
        if (someoneElse) {
            // signed in as someone else without the picker (Settings): forget what the app knew of the last person;
            // the last person's party can't carry on as the new one (Settings asked before the sign-in opened)
            // in this order, on one thread: the party's goodbye has to reach the hangout before the hangout is left
            // and come back to under the new name, or the others sit in a dead party (review 2026-12-24, 40)
            MAIN.post(() -> {
                if (Party.in()) Party.leave();
                Who.person(false); // (the hangout carries a name: come back as this person)
            });
        }
    }

    private static Profile find(List<Profile> l, int uid, String name) {
        for (Profile f : l) if (uid > 0 && f.userId == uid) return f;
        for (Profile f : l) if (f.name != null && f.name.equalsIgnoreCase(name)) return f;
        return null;
    }

    /** Keeps the active person's sign-in and settings as they are now (before switching away or adding someone). */
    private static void keepCurrent(Context c, Store.Server s) {
        synchronized (LOCK) {
            String id = activeId(c, s.id);
            if (id == null) return;
            List<Profile> l = list(c, s.id);
            for (Profile f : l) {
                if (!f.id.equals(id)) continue;
                Auth.SignIn now = Auth.now(c, s);
                if (!now.cookies.isEmpty() || now.token != null) { f.cookies = json(now.cookies); f.token = now.token; } // signed out meanwhile: keep the last
                f.prefs = prefsNow(c);
            }
            write(c, s.id, l, id);
        }
    }

    // ---- cookies + settings ------------------------------------------------------------------------------------

    /** A sign-in's cookies (Auth.SignIn) as a profile keeps them: origin -> {romm_session, romm_csrftoken}. */
    private static JSONObject json(Map<String, Map<String, String>> cookies) {
        JSONObject out = new JSONObject();
        try {
            for (Map.Entry<String, Map<String, String>> e : cookies.entrySet()) out.put(e.getKey(), new JSONObject(e.getValue()));
        } catch (Exception ignored) { }
        return out;
    }

    /** A profile's kept cookies as a sign-in's. */
    private static Map<String, Map<String, String>> cookies(JSONObject j) {
        Map<String, Map<String, String>> out = new LinkedHashMap<>();
        java.util.Iterator<String> it = j.keys();
        while (it.hasNext()) {
            String origin = it.next();
            JSONObject o = j.optJSONObject(origin);
            if (o == null) continue;
            Map<String, String> m = new LinkedHashMap<>();
            for (String n : Auth.ROMM_COOKIES) {
                String v = o.optString(n, null);
                if (v != null) m.put(n, v);
            }
            out.put(origin, m);
        }
        return out;
    }

    /** The person's own settings in place now (Prefs.PERSON, each with its own type). */
    private static JSONObject prefsNow(Context c) { return Prefs.personNow(p(c)); }

    /** That person's settings in place of the current ones (missing = the default). */
    private static void putPrefs(Context c, JSONObject j) {
        SharedPreferences.Editor e = p(c).edit();
        Prefs.putPerson(e, j);
        if (!e.commit()) DebugLog.add(c, DebugLog.ERROR, "Profiles: that person's settings not written");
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

    /**
     * One step under the lock of who: to (null: nobody) becomes the active profile of l (null: as kept now), with their
     * own settings and their sign-in, put in place by the one writer of who (Auth.replace: only this server's web
     * sign-in, another server's stays, SI-D4). A library load answering meanwhile is about nobody here (its stamp is
     * stale after the replace), so it can neither file the last person's settings under the next one nor make the last
     * person active again (SI-D11); a token Auth.ensureToken approved for the one before is never kept after it.
     * Then then runs on the main thread.
     */
    private static void become(Context c, Store.Server s, List<Profile> l, Profile to, String addingFrom, Runnable then) {
        Context app = c.getApplicationContext();
        synchronized (LOCK) {
            write(app, s.id, l != null ? l : list(app, s.id), to == null ? null : to.id, addingFrom);
            putPrefs(app, to == null ? null : to.prefs);
            Auth.replace(app, s, to == null ? Auth.SignIn.nobody() : new Auth.SignIn(to.token, cookies(to.cookies)));
        }
        Auth.shareBoth(s);
        MAIN.post(then);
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
        DebugLog.add(a, DebugLog.EVENT, "Profiles: switching to " + t.name);
        // a party isn't carried over to another person: the others see us leave
        boolean partying = Party.in();
        if (partying) Party.leave();
        synchronized (LOCK) { // (the last person kept as they are in the same step)
            keepCurrent(a, s);
            become(a, s, null, t, null, () -> MAIN.postDelayed(() -> restart(a), partying ? 800 : 0));
        }
    }

    /** Before "+": the current person is kept and the TV is signed out, ready for someone new to sign in. */
    static void startAdding(Activity a) {
        Store.Server s = new Store(a).active();
        if (s == null) return;
        DebugLog.add(a, DebugLog.EVENT, "Profiles: adding someone");
        FirstRun.done(a); // a second person means this device is set up: they get none of the first run
        if (Party.in()) Party.leave(); // the picker asked first: signing this person out takes them out of it
        synchronized (LOCK) { // (the person kept as they are in the same step)
            keepCurrent(a, s);
            adding = activeId(a, s.id);
            become(a, s, null, null, adding, () -> { }); // nobody until the new person signs in
        }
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
        become(a, s, null, was, null, () -> { });
    }

    /**
     * "Add someone" goes on in RomM's own website (a server that signs in there): nobody is signed in meanwhile.
     * Whoever signs in there becomes the profile when the library loads (sync); left with Back, the library puts the
     * person it started from back (finishAdding, which waited for this).
     */
    static void addOnWebsite() { adding = null; }

    private static String addingFrom(Context c, String serverId) {
        try { return new JSONObject(p(c).getString(key(serverId), "{}")).optString("addingFrom", null); }
        catch (Exception e) { return null; }
    }

    /**
     * At the app's start, and when the library comes to the front: an "Add someone" that never finished (the process ended during it, or the server's own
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
        become(a, s, null, was, null, () -> { });
    }

    /** Takes a person off this TV (their account on the server stays). The active one: the TV signs out too. */
    static void remove(Activity a, String profileId) {
        Store.Server s = new Store(a).active();
        if (s == null) return;
        boolean wasActive;
        List<Profile> rest = new ArrayList<>();
        Profile gone = byId(a, profileId);
        // their sign-in on this device ends at RomM too, as Sign out does: removed means this device is done with
        // their account (it would show as signed in under Signed-in devices for weeks otherwise)
        Runnable end = gone == null ? null : Auth.endJob(a, s, false, gone, Auth.others(a, s));
        if (gone != null) Friends.leaving(a, s.id, gone.name); // their friends on other servers: the keys go back
        synchronized (LOCK) {
            List<Profile> l = list(a, s.id);
            wasActive = profileId.equals(activeId(a, s.id));
            for (Profile f : l) if (!f.id.equals(profileId)) rest.add(f); else { ChatStore.forget(a, s.id, f.name); Outbox.forget(a, s.id, f.name); } // (their chats on a phone go too)
            write(a, s.id, rest, wasActive ? null : activeId(a, s.id));
        }
        DebugLog.add(a, DebugLog.EVENT, "Profiles: removed one (" + rest.size() + " left)");
        if (!wasActive) { if (end != null) Work.NET.execute(end); return; }
        if (Party.in()) Party.leave();
        // the TV goes on as the person who used it last, never one with a PIN (nobody: Who's playing asks)
        Profile next = null;
        for (Profile f : rest) if (f.pin == null && (next == null || f.used > next.used)) next = f;
        final Profile then = next;
        // the app starts again next: RomM is told first (a few seconds at most), or the restart would cut the call off
        Dlg busy = null;
        try { busy = Ui.dialog(a, "Removing " + gone.name + "…").setBusy(true).setCancelable(false).show(); } catch (Exception ignored) { }
        final Dlg shown = busy;
        Work.SOON.execute(() -> {
            Auth.waitFor(end, 6000);
            a.runOnUiThread(() -> {
                if (shown != null) try { shown.dismiss(); } catch (Exception ignored) { }
                become(a, s, rest, then, null, () -> restart(a)); // (none left: nobody)
            });
        });
    }

    /** Signing out, before the sign-in ends: the friends of the person in use hear it and their keys go back. */
    static void friendsOfActiveGo(Context c) {
        Store.Server s = new Store(c).active();
        Profile f = active(c);
        if (s != null && f != null) Friends.leaving(c, s.id, f.name);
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
            Store.Server s = new Store(c).active();
            if (s != null && s.id.equals(serverId)) putPrefs(c, null); // the server in use: the next person starts with their own inbox, searches and visibility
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
        // nothing can be pressed while it erases: a setting changed now would outlive the Reset, a game started now would be cut off
        try { Ui.dialog(a, "Resetting…").setMessage("Yosemite Arcade starts again by itself in a moment.").setBusy(true).setCancelable(false).show(); }
        catch (Exception e) { Toasts.show(a, "Resetting…", Toasts.INFO, 4000); }
        // everything is erased on a worker (thousands of cached pictures on a slow TV used to freeze the screen
        // here, CL-D1)
        // every sign-in on this device ends at RomM first, as Sign out does (read now, before anything is erased)
        final List<Runnable> ends = new ArrayList<>();
        for (Store.Server s : new Store(a).servers()) { Runnable r = Auth.endJob(a, s, true, null, java.util.Collections.<Store.Server>emptyList()); if (r != null) ends.add(r); }
        Work.SOON.execute(() -> {
            final Context app = a.getApplicationContext();
            Auth.waitFor(() -> { for (Runnable r : ends) r.run(); }, 8000);
            Prefs.wipeAll(a, () -> {
                ChatStore.forgetAll(app);       // (a phone's chat history; nothing on a TV)
                Outbox.forgetAll(app);          // (and its messages that wait)
                CoreCache.shared(app).clear();  // (the in-browser games' cores)
            });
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
