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
 * Yosemite Arcade is closed is not dropped: on a phone it waits, per server, per person signed in and per recipient, and survives a restart. When the recipient comes into the hangout
 * and says "here", it goes 2 s later (their screens are up by then), oldest first, as an ordinary private "msg" with
 * "wid" (the same id if it ever goes twice: the receiving phone keeps it once) and "wrote" (when it was written;
 * Hangout.send sets "at" itself). A TV and older apps simply see a message. No new broadcast (architecture rule 11).
 * A message that goes at once (sendNow) asks for a receipt when the other side gives them ("got", Hangout.receipts):
 * one that gets none in RECEIPT_MS was lost on the way (their Wi-Fi dropped while RomM still listed them) and waits
 * here under the same wid, so it is shown once wherever it lands (review 2026-12-08, TG-D5).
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

    /** Another person or server is the one in use (Who): what waits for them starts watching (TG-D7). */
    static void whoChanged() {
        final Context c = app;
        if (c != null) MAIN.post(() -> init(c));
    }

    /** At the process's start: anything waiting for the person signed in starts watching for its recipients. */
    static void init(Context c) {
        if (c == null || Device.tv(c)) return;
        app = c.getApplicationContext();
        ChatStore.warm(app); // (the chat history read off the main thread, before the first message: review L11)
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
        queue(i, who);
    }

    /** Puts one in the queue (its chat line says "waiting" already) and starts watching for its recipient. */
    private static void queue(OutboxQueue.Item i, String who) {
        List<OutboxQueue.Item> dropped;
        synchronized (LOCK) {
            List<OutboxQueue.Item> q = load(app, who);
            dropped = OutboxQueue.add(q, i);
            save(app, who, q);
        }
        for (OutboxQueue.Item d : dropped) ChatStore.setState(app, ChatLog.personKey(d.to), d.wid, "failed");
        MAIN.post(() -> { watch(); flush(); });
    }

    // ---- the receipt of what goes at once ------------------------------------------------------------------------

    private static final long RECEIPT_MS = 10_000;
    private static final Map<String, OutboxQueue.Item> unconfirmed = new HashMap<>(); // wid -> the message; main thread
    /** Recipient (lower-case) -> their connections that took a message and said nothing: what waits for them goes
     *  again only on another connection of theirs (a restart, a reconnect), not round and round. Main thread. */
    private static final Map<String, java.util.Set<String>> unanswering = new HashMap<>();

    /**
     * A message to someone on now (hand-held): sent with its chat line, and watched for its receipt; or, when it
     * can't go now, kept until they are on. True when it went out now. Main thread.
     */
    static boolean sendNow(Context c, String to, String text) {
        if (c == null || to == null || to.isEmpty() || text == null || text.isEmpty()) return false;
        app = c.getApplicationContext();
        String who = ChatStore.who(app);
        OutboxQueue.Item x = new OutboxQueue.Item();
        x.to = to;
        x.text = text;
        x.wrote = System.currentTimeMillis();
        x.wid = ChatStore.said(app, to, text, "");
        if (who == null || Device.tv(app)) return send(x, false); // (a TV keeps no chat history and no queue)
        boolean receipt = Hangout.receipts(to);
        if (!Hangout.online(to) || !send(x, receipt)) {
            ChatStore.setState(app, ChatLog.personKey(to), x.wid, "waiting");
            queue(x, who);
            return false;
        }
        if (receipt) expect(x);
        return true;
    }

    /** Their app said it has this message (Hangout, main thread). */
    static void got(String wid) {
        if (wid == null || wid.isEmpty() || unconfirmed.remove(wid) != null) return;
        // a receipt later than RECEIPT_MS: the line had gone back to waiting, though it arrived
        Context c = app;
        String who = c == null ? null : ChatStore.who(c);
        if (who == null) return;
        OutboxQueue.Item hit = null;
        synchronized (LOCK) {
            List<OutboxQueue.Item> live = load(c, who);
            for (OutboxQueue.Item x : live) if (wid.equals(x.wid)) hit = x;
            if (hit == null) return;
            OutboxQueue.done(live, wid);
            save(c, who, live);
        }
        ChatStore.setState(c, ChatLog.personKey(hit.to), wid, "sent");
        unanswering.remove(hit.to.toLowerCase(Locale.ROOT)); // they answer after all
        DebugLog.add(c, DebugLog.EVENT, "A late receipt: the waiting message had arrived");
    }

    private static void expect(final OutboxQueue.Item x) {
        unconfirmed.put(x.wid, x);
        final Context c = app;
        final String who = c == null ? null : ChatStore.who(c); // (the person who wrote it, whoever is on by then)
        if (who == null) return;
        MAIN.postDelayed(() -> {
            if (unconfirmed.remove(x.wid) == null) return;
            if (who.equals(ChatStore.who(c))) ChatStore.setState(c, ChatLog.personKey(x.to), x.wid, "waiting");
            unanswering.put(x.to.toLowerCase(Locale.ROOT), new java.util.HashSet<>(Hangout.keysOf(x.to)));
            queue(x, who);
            DebugLog.add(c, DebugLog.EVENT, "A message got no receipt: it waits until they are on");
        }, RECEIPT_MS);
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
            if (!OutboxQueue.canDeliver(Hangout.reaches(name), there(name), Hangout.tooOld(name)) || !answersNow(k, name)) { reachedAt.remove(k); continue; }
            Long since = reachedAt.get(k);
            if (since == null) reachedAt.put(k, since = now);
            long wait = SETTLE_MS - (now - since);
            if (wait > 0) { soonest = Math.min(soonest, wait); continue; }
            OutboxQueue.Item x = OutboxQueue.next(q, name);
            boolean receipt = Hangout.receipts(name);
            if (x == null || !send(x, receipt)) continue;
            synchronized (LOCK) {
                List<OutboxQueue.Item> live = load(c, who);
                OutboxQueue.done(live, x.wid);
                save(c, who, live);
            }
            OutboxQueue.done(q, x.wid);
            ChatStore.setState(c, ChatLog.personKey(x.to), x.wid, "sent");
            if (receipt) expect(x); // (no receipt: back in the queue)
            DebugLog.add(c, DebugLog.EVENT, "A message that waited went out");
            more = true;
        }
        if (more) MAIN.postDelayed(FLUSH, GAP_MS); // one each time, in order
        else if (soonest != Long.MAX_VALUE) MAIN.postDelayed(FLUSH, soonest);
    }

    /** No connection of theirs is known to have let a message go unanswered, or a new one is here. */
    private static boolean answersNow(String k, String name) {
        java.util.Set<String> silent = unanswering.get(k);
        if (silent == null) return true;
        for (String c : Hangout.keysOf(name)) if (Hangout.alive(c) && !silent.contains(c)) { unanswering.remove(k); return true; }
        return false;
    }

    /** One of their connections is in the hangout and says so (RomM alone may list one that is long gone). */
    private static boolean there(String name) {
        for (String k : Hangout.keysOf(name)) if (Hangout.alive(k)) return true;
        return false;
    }

    /** ack: ask for a receipt ("got"). */
    private static boolean send(OutboxQueue.Item x, boolean ack) {
        try {
            JSONObject m = new JSONObject().put("text", x.text).put("wrote", x.wrote);
            if (!x.wid.isEmpty()) m.put("wid", x.wid);
            if (ack) m.put("ack", true);
            return Hangout.send("msg", m, x.to);
        } catch (Exception e) { return false; }
    }

    // ---- kept in the app's settings file, one list per server and person signed in ----------------------------
    // This run's queue is the one in memory (kept, under LOCK): a list that can't be written to the device still goes
    // when its recipient is on. The device's copy is written in order on DISK, off the main thread, and a write that
    // fails says so in the event log (it would wait only until the app closes).

    private static final java.util.concurrent.Executor DISK = Work.lane("arcade-outbox", Work.DISK);
    private static final Map<String, List<OutboxQueue.Item>> kept = new HashMap<>(); // who -> the queue; under LOCK
    private static volatile int wiped;                                               // forgetAll's count

    private static SharedPreferences prefs(Context c) { return c.getSharedPreferences(Prefs.OUTBOX, Context.MODE_PRIVATE); }

    /** Under LOCK. A copy: the caller may change it. */
    private static List<OutboxQueue.Item> load(Context c, String who) {
        List<OutboxQueue.Item> have = kept.get(who);
        if (have != null) return new ArrayList<>(have);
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
        } catch (Exception e) { DebugLog.add(c, DebugLog.ERROR, "Messages that wait could not be read (" + e.getClass().getSimpleName() + ")"); }
        kept.put(who, new ArrayList<>(out));
        return out;
    }

    /** Under LOCK. */
    private static void save(final Context c, final String who, List<OutboxQueue.Item> q) {
        kept.put(who, new ArrayList<>(q));
        final String text;
        try {
            JSONArray a = new JSONArray();
            for (OutboxQueue.Item x : q) a.put(new JSONObject().put("to", x.to).put("text", x.text).put("wid", x.wid).put("wrote", x.wrote));
            text = q.isEmpty() ? null : a.toString();
        } catch (Exception e) {
            DebugLog.add(c, DebugLog.ERROR, "Messages that wait not saved on the device (" + e.getClass().getSimpleName() + "): they wait while the app is open");
            return;
        }
        final int w = wiped;
        DISK.execute(() -> {
            if (w != wiped) return; // (Reset came first)
            SharedPreferences.Editor e = prefs(c).edit();
            boolean ok = (text == null ? e.remove(who) : e.putString(who, text)).commit();
            if (w != wiped) prefs(c).edit().remove(who).commit(); // (Reset came meanwhile: what it emptied stays empty)
            else if (!ok) DebugLog.add(c, DebugLog.ERROR, "Messages that wait not saved on the device: they wait while the app is open");
        });
    }

    /** Everything waiting goes (the app is reset). commit, as the rest of Reset: a new process follows soon after. */
    static void forgetAll(Context c) {
        if (c == null || Device.tv(c)) return;
        synchronized (LOCK) { wiped++; kept.clear(); prefs(c).edit().clear().commit(); }
    }

    /** What waits for one person signed in goes (their profile was taken off this phone). */
    static void forget(Context c, String serverId, String name) {
        if (c == null || Device.tv(c) || serverId == null || name == null) return;
        final String who = serverId + "|" + name.toLowerCase(Locale.ROOT);
        final Context app = c.getApplicationContext();
        synchronized (LOCK) { kept.remove(who); prefs(app).edit().remove(who).apply(); }
        DISK.execute(() -> prefs(app).edit().remove(who).commit()); // (again after a write for them still on its way)
    }
}
