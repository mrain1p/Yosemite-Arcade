package com.yosemite.arcade;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Messages a phone keeps until the other person is on (OutboxQueue has the rules). A message to someone whose
 * Yosemite Arcade is closed used to be dropped ("Sam closed Yosemite Arcade"); on a phone it waits instead, per
 * server, per person signed in and per recipient, and survives a restart. When the recipient comes into the hangout
 * and says "here", it goes 2 s later (their screens are up by then), oldest first, as an ordinary private "msg" with
 * "wid" (the same id if it ever goes twice: the receiving phone keeps it once) and "wrote" (when it was written;
 * Hangout.send sets "at" itself). A TV and older apps simply see a message. No new broadcast (architecture rule 11).
 * It counts as sent when it is handed to the hangout: there is no receipt.
 * Hand-held only: on a TV nothing here runs.
 */
final class Outbox {

    private Outbox() { }

    private static final Object LOCK = new Object();
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final long SETTLE_MS = 2000, GAP_MS = 300;
    private static Context app;
    private static boolean watching;                                // main thread
    private static final Map<String, Long> reachedAt = new HashMap<>(); // recipient (lower-case) -> first seen there

    private static final Runnable FLUSH = Outbox::flush;
    private static final Runnable PEOPLE = () -> { MAIN.removeCallbacks(FLUSH); MAIN.post(FLUSH); };

    /** At the process's start: anything waiting for the person signed in starts watching for its recipients. */
    static void init(Context c) {
        if (c == null || Device.tv(c)) return;
        app = c.getApplicationContext();
        String who = ChatStore.who(app);
        boolean any;
        synchronized (LOCK) { any = who != null && !load(app, who).isEmpty(); }
        if (any) MAIN.post(Outbox::watch);
    }

    /** Keeps a message for someone who isn't on now (any thread). Its chat line says "waiting" until it goes. */
    static void add(Context c, String to, String text) {
        if (c == null || Device.tv(c) || to == null || to.isEmpty() || text == null || text.isEmpty()) return;
        app = c.getApplicationContext();
        String who = ChatStore.who(app);
        if (who == null) return;
        OutboxQueue.Item i = new OutboxQueue.Item();
        i.to = to;
        i.text = text;
        i.wid = ChatStore.said(app, to, text, "waiting");
        i.wrote = System.currentTimeMillis();
        List<OutboxQueue.Item> dropped;
        synchronized (LOCK) {
            List<OutboxQueue.Item> q = load(app, who);
            dropped = OutboxQueue.add(q, i);
            save(app, who, q);
        }
        for (OutboxQueue.Item d : dropped) ChatStore.setState(app, ChatLog.personKey(d.to), d.wid, "failed");
        MAIN.post(() -> { watch(); flush(); });
    }

    private static void watch() {
        if (watching) return;
        watching = true;
        Hangout.watch(PEOPLE);
    }

    private static void unwatch() {
        watching = false;
        Hangout.unwatch(PEOPLE);
        reachedAt.clear();
    }

    /** Main thread: sends what may go now, one at a time, and plans the next look. */
    private static void flush() {
        MAIN.removeCallbacks(FLUSH);
        Context c = app;
        if (c == null) return;
        String who = ChatStore.who(c), me = Hangout.me();
        // only as the person it was written by (the hangout carries a name; a switch may not have reached it yet)
        if (who == null || me.isEmpty() || !who.endsWith("|" + me.toLowerCase(Locale.ROOT))) return;
        long now = System.currentTimeMillis();
        List<OutboxQueue.Item> q, expired;
        synchronized (LOCK) {
            q = new ArrayList<>(load(c, who));
            expired = OutboxQueue.expire(q, now);
            if (!expired.isEmpty()) save(c, who, q);
        }
        for (OutboxQueue.Item x : expired) ChatStore.setState(c, ChatLog.personKey(x.to), x.wid, "failed");
        if (q.isEmpty()) { unwatch(); return; }
        boolean more = false;
        long soonest = Long.MAX_VALUE;
        for (Map.Entry<String, String> r : OutboxQueue.recipients(q).entrySet()) {
            String k = r.getKey(), name = r.getValue();
            if (!OutboxQueue.canDeliver(Hangout.on(), there(name), Hangout.tooOld(name))) { reachedAt.remove(k); continue; }
            Long since = reachedAt.get(k);
            if (since == null) reachedAt.put(k, since = now);
            long wait = SETTLE_MS - (now - since);
            if (wait > 0) { soonest = Math.min(soonest, wait); continue; }
            OutboxQueue.Item x = OutboxQueue.next(q, name);
            if (x == null || !send(x)) continue;
            synchronized (LOCK) {
                List<OutboxQueue.Item> live = load(c, who);
                OutboxQueue.done(live, x.wid);
                save(c, who, live);
            }
            OutboxQueue.done(q, x.wid);
            ChatStore.setState(c, ChatLog.personKey(x.to), x.wid, "sent");
            DebugLog.add(c, DebugLog.EVENT, "A message that waited went out");
            more = true;
        }
        if (more) MAIN.postDelayed(FLUSH, GAP_MS); // one each time, in order
        else if (soonest != Long.MAX_VALUE) MAIN.postDelayed(FLUSH, soonest);
    }

    /** One of their connections is in the hangout and says so (RomM alone may list one that is long gone). */
    private static boolean there(String name) {
        for (String k : Hangout.keysOf(name)) if (Hangout.alive(k)) return true;
        return false;
    }

    private static boolean send(OutboxQueue.Item x) {
        try {
            return Hangout.send("msg", new JSONObject().put("text", x.text).put("wid", x.wid).put("wrote", x.wrote), x.to);
        } catch (Exception e) { return false; }
    }

    // ---- kept in the app's settings file, one list per server and person signed in ----------------------------

    private static SharedPreferences prefs(Context c) { return c.getSharedPreferences("outbox", Context.MODE_PRIVATE); }

    /** Under LOCK. */
    private static List<OutboxQueue.Item> load(Context c, String who) {
        List<OutboxQueue.Item> out = new ArrayList<>();
        try {
            JSONArray a = new JSONArray(prefs(c).getString(who, "[]"));
            for (int i = 0; i < a.length(); i++) {
                JSONObject o = a.optJSONObject(i);
                if (o == null) continue;
                OutboxQueue.Item x = new OutboxQueue.Item();
                x.to = o.optString("to");
                x.text = o.optString("text");
                x.wid = o.optString("wid");
                x.wrote = o.optLong("wrote");
                if (!x.to.isEmpty() && !x.text.isEmpty()) out.add(x);
            }
        } catch (Exception ignored) { }
        return out;
    }

    /** Under LOCK. */
    private static void save(Context c, String who, List<OutboxQueue.Item> q) {
        JSONArray a = new JSONArray();
        try {
            for (OutboxQueue.Item x : q) a.put(new JSONObject().put("to", x.to).put("text", x.text).put("wid", x.wid).put("wrote", x.wrote));
        } catch (Exception ignored) { }
        if (q.isEmpty()) prefs(c).edit().remove(who).apply();
        else prefs(c).edit().putString(who, a.toString()).apply();
    }

    /** Everything waiting goes (the app is reset). */
    static void forgetAll(Context c) {
        if (c == null || Device.tv(c)) return;
        synchronized (LOCK) { prefs(c).edit().clear().apply(); }
    }

    /** What waits for one person signed in goes (their profile was taken off this phone). */
    static void forget(Context c, String serverId, String name) {
        if (c == null || Device.tv(c) || serverId == null || name == null) return;
        synchronized (LOCK) { prefs(c).edit().remove(serverId + "|" + name.toLowerCase(Locale.ROOT)).apply(); }
    }
}
