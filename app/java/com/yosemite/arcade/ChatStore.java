package com.yosemite.arcade;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * A phone's chat history: the messages it got and sent, per person and per party, kept on the device for 30 days
 * (ChatLog has the limits). One file per server and per person signed in ("serverId|name"), so a profile switch
 * shows nobody else's chats; removing a profile or resetting the app deletes them.
 * Hand-held only: on a TV every method returns at once and nothing is written (architecture rule 16).
 * Any thread: the lists sit behind one lock; the file is written on a thread of its own, never on the main one.
 */
final class ChatStore {

    private ChatStore() { }

    private static final Object LOCK = new Object();
    private static final java.util.concurrent.Executor DISK = Work.lane("arcade-chat", Work.DISK); // its files, in order
    private static Handler main;
    private static String loaded;                       // whose lists are in memory ("serverId|name")
    private static List<ChatLog.Talk> talks = new ArrayList<>();

    /** Told on the main thread after anything changed (a chat screen redraws its list). */
    static final Listeners<Runnable> changed = new Listeners<>();

    /** Who the history belongs to now: "serverId|name" (name lower-case), or null when nobody is known yet. */
    static String who(Context c) {
        if (c == null || Device.tv(c)) return null;
        Store.Server s = new Store(c).active();
        if (s == null || s.id == null) return null;
        String me = Profiles.myName(c);
        if (me.isEmpty()) return null;
        return s.id + "|" + me.toLowerCase(Locale.ROOT);
    }

    // ---- what is kept -------------------------------------------------------------------------------------

    /**
     * Reads the person's chat history now, on a background thread, so the first message that comes in (main thread)
     * finds it in memory (review L11: the whole file was read and parsed on the main thread then). Phones only.
     */
    static void warm(Context c) {
        if (c == null || Device.tv(c)) return;
        final Context app = c.getApplicationContext();
        Work.SLOW.execute(() -> {
            String who = who(app);
            if (who != null) synchronized (LOCK) { load(app, who); }
        });
    }

    /** A message someone sent us. wid: its id (the same message twice is kept once); at: when it was written. */
    static void heard(Context c, String from, String text, String wid, long at) {
        if (c == null || Device.tv(c) || from == null || from.isEmpty() || text == null || text.isEmpty()) return;
        ChatLog.Line l = new ChatLog.Line();
        l.from = from;
        l.text = text;
        l.wid = wid == null ? "" : wid;
        l.at = at > 0 ? Math.min(at, System.currentTimeMillis()) : System.currentTimeMillis();
        put(c, ChatLog.personKey(from), from, l);
    }

    /** A message we sent to one person. state: "" (it went), "waiting" (kept until they are on). Returns its wid. */
    static String said(Context c, String to, String text, String state) {
        if (c == null || Device.tv(c)) return "";
        String wid = newWid();
        if (to == null || to.isEmpty() || text == null || text.isEmpty()) return wid;
        ChatLog.Line l = new ChatLog.Line();
        l.from = "";
        l.text = text;
        l.mine = true;
        l.wid = wid;
        l.state = state == null ? "" : state;
        l.at = System.currentTimeMillis();
        put(c, ChatLog.personKey(to), to, l);
        return wid;
    }

    /** A line of a party's chat (from "": a line about the party). host: whose party it is. */
    static void partyLine(Context c, String pid, String host, String from, String text) {
        if (c == null || Device.tv(c) || pid == null || pid.isEmpty() || text == null || text.isEmpty()) return;
        ChatLog.Line l = new ChatLog.Line();
        l.from = from == null ? "" : from;
        l.text = text;
        l.mine = !l.from.isEmpty() && l.from.equalsIgnoreCase(Hangout.me());
        l.at = System.currentTimeMillis();
        put(c, ChatLog.partyKey(pid), (host == null || host.isEmpty() ? "A" : host + "’s") + " party", l);
    }

    /** A line we wrote changed state ("sent", "failed"). */
    static void setState(Context c, String key, String wid, String state) {
        if (c == null || Device.tv(c)) return;
        String who = who(c);
        if (who == null) return;
        synchronized (LOCK) {
            ChatLog.Line l = ChatLog.byWid(ChatLog.find(load(c, who), key), wid);
            if (l == null || state.equals(l.state)) return;
            l.state = state;
            save(c, who);
        }
        fire();
    }

    /** The conversation was read now (opened, answered from a notification). */
    static void read(Context c, String key) {
        if (c == null || Device.tv(c)) return;
        String who = who(c);
        if (who == null) return;
        synchronized (LOCK) {
            ChatLog.Talk t = ChatLog.find(load(c, who), key);
            if (t == null || ChatLog.unread(t) == 0) return;
            t.lastRead = System.currentTimeMillis();
            save(c, who);
        }
        fire();
    }

    // ---- reading ------------------------------------------------------------------------------------------

    static int unread(Context c, String key) {
        String who = who(c);
        if (who == null) return 0;
        synchronized (LOCK) { return ChatLog.unread(ChatLog.find(load(c, who), key)); }
    }

    static int unreadTotal(Context c) {
        String who = who(c);
        if (who == null) return 0;
        synchronized (LOCK) { return ChatLog.unreadTotal(load(c, who)); }
    }

    /** The last n lines of a conversation, oldest first (copies). */
    static List<ChatLog.Line> lines(Context c, String key, int n) {
        List<ChatLog.Line> out = new ArrayList<>();
        String who = who(c);
        if (who == null) return out;
        synchronized (LOCK) {
            ChatLog.Talk t = ChatLog.find(load(c, who), key);
            if (t == null) return out;
            for (int i = Math.max(0, t.lines.size() - n); i < t.lines.size(); i++) out.add(copy(t.lines.get(i)));
        }
        return out;
    }

    /** The chat screen's list: every conversation, the most recent first (ChatLog.briefs). */
    static List<ChatLog.Brief> briefs(Context c) {
        String who = who(c);
        if (who == null) return new ArrayList<>();
        synchronized (LOCK) { return ChatLog.briefs(load(c, who)); }
    }

    /** The people in the history (as their names were written), most recent first. */
    static List<String> people(Context c) {
        List<String> out = new ArrayList<>();
        String who = who(c);
        if (who == null) return out;
        synchronized (LOCK) { for (ChatLog.Talk t : load(c, who)) if (t.key.startsWith("p:")) out.add(t.title); }
        return out;
    }

    // ---- forgetting ---------------------------------------------------------------------------------------

    /** That person's history on that server goes (their profile was taken off this phone). */
    static void forget(Context c, String serverId, String name) {
        if (c == null || Device.tv(c) || serverId == null || name == null || name.isEmpty()) return;
        final String who = serverId + "|" + name.toLowerCase(Locale.ROOT);
        final File f = file(c, who);
        synchronized (LOCK) {
            if (who.equals(loaded)) { loaded = null; talks = new ArrayList<>(); }
        }
        DISK.execute(() -> { if (f.exists() && !f.delete()) f.deleteOnExit(); });
        fire();
    }

    /** Every history on this phone goes (the app is reset). */
    static void forgetAll(Context c) {
        if (c == null || Device.tv(c)) return;
        final File dir = new File(c.getApplicationContext().getFilesDir(), "chats");
        synchronized (LOCK) { loaded = null; talks = new ArrayList<>(); }
        DISK.execute(() -> {
            File[] fs = dir.listFiles();
            if (fs != null) for (File f : fs) f.delete();
            dir.delete();
        });
    }

    // ---- inside -------------------------------------------------------------------------------------------

    private static void put(Context c, String key, String title, ChatLog.Line l) {
        String who = who(c);
        if (who == null) return;
        synchronized (LOCK) {
            List<ChatLog.Talk> all = load(c, who);
            ChatLog.Talk t = ChatLog.find(all, key);
            if (t == null) {
                t = new ChatLog.Talk();
                t.key = key;
                all.add(t);
            }
            if (title != null && !title.isEmpty()) t.title = title;
            if (!ChatLog.add(t, l)) return;
            ChatLog.trim(all, System.currentTimeMillis());
            save(c, who);
        }
        fire();
    }

    private static String newWid() {
        return Long.toString(System.currentTimeMillis(), 36) + "-" + Long.toString(Double.doubleToLongBits(Math.random()) & 0xffffffL, 36);
    }

    private static ChatLog.Line copy(ChatLog.Line l) {
        ChatLog.Line o = new ChatLog.Line();
        o.from = l.from;
        o.text = l.text;
        o.wid = l.wid;
        o.state = l.state;
        o.at = l.at;
        o.mine = l.mine;
        return o;
    }

    private static void fire() {
        if (!changed.any()) return;
        synchronized (LOCK) { if (main == null) main = new Handler(Looper.getMainLooper()); }
        main.post(() -> Listeners.run(changed));
    }

    /** One file per person and server; the name is made safe for a file name and kept apart by its hash. */
    private static File file(Context c, String who) {
        String safe = who.replaceAll("[^A-Za-z0-9_.-]", "_");
        if (safe.length() > 60) safe = safe.substring(0, 60);
        return new File(new File(c.getApplicationContext().getFilesDir(), "chats"), safe + "-" + Integer.toHexString(who.hashCode()) + ".json");
    }

    /** That person's lists (read from the file the first time). Under LOCK. */
    private static List<ChatLog.Talk> load(Context c, String who) {
        if (who.equals(loaded)) return talks;
        List<ChatLog.Talk> out = new ArrayList<>();
        File f = file(c, who);
        if (f.exists()) {
            try {
                byte[] b = new byte[(int) Math.min(f.length(), 8L << 20)];
                try (java.io.FileInputStream in = new java.io.FileInputStream(f)) {
                    int n = 0, r;
                    while (n < b.length && (r = in.read(b, n, b.length - n)) > 0) n += r;
                }
                JSONArray a = new JSONObject(new String(b, StandardCharsets.UTF_8)).optJSONArray("talks");
                for (int i = 0; a != null && i < a.length(); i++) {
                    JSONObject o = a.optJSONObject(i);
                    if (o == null) continue;
                    ChatLog.Talk t = new ChatLog.Talk();
                    t.key = o.optString("key");
                    t.title = o.optString("title");
                    t.lastRead = o.optLong("read");
                    JSONArray ls = o.optJSONArray("lines");
                    for (int j = 0; ls != null && j < ls.length(); j++) {
                        JSONObject x = ls.optJSONObject(j);
                        if (x == null) continue;
                        ChatLog.Line l = new ChatLog.Line();
                        l.from = x.optString("f");
                        l.text = x.optString("t");
                        l.at = x.optLong("at");
                        l.mine = x.optBoolean("m");
                        l.wid = x.optString("w");
                        l.state = x.optString("s");
                        t.lines.add(l);
                    }
                    if (!t.key.isEmpty()) out.add(t);
                }
            } catch (Exception ignored) { }
        }
        ChatLog.trim(out, System.currentTimeMillis());
        loaded = who;
        talks = out;
        return out;
    }

    /** Writes that person's lists on the disk thread. Under LOCK (the text is made here, the write happens later). */
    private static void save(Context c, String who) {
        final File f = file(c, who);
        // copied here (cheap), turned into text on the disk thread: a full history is thousands of lines, and this
        // runs on the main thread for every line that comes in
        final java.util.List<Object[]> copy = new java.util.ArrayList<>();
        for (ChatLog.Talk t : talks) copy.add(new Object[]{t.key, t.title, t.lastRead, new java.util.ArrayList<>(t.lines)});
        DISK.execute(() -> {
            try {
                JSONArray a = new JSONArray();
                for (Object[] t : copy) {
                    JSONArray ls = new JSONArray();
                    for (Object o : (java.util.List<?>) t[3]) {
                        ChatLog.Line l = (ChatLog.Line) o;
                        ls.put(new JSONObject().put("f", l.from).put("t", l.text).put("at", l.at).put("m", l.mine)
                                .put("w", l.wid).put("s", l.state));
                    }
                    a.put(new JSONObject().put("key", t[0]).put("title", t[1]).put("read", t[2]).put("lines", ls));
                }
                final String text = new JSONObject().put("talks", a).toString();
                File dir = f.getParentFile();
                if (dir != null && !dir.isDirectory()) dir.mkdirs();
                File tmp = new File(f.getPath() + ".tmp");
                try (FileOutputStream out = new FileOutputStream(tmp)) { out.write(text.getBytes(StandardCharsets.UTF_8)); }
                if (!tmp.renameTo(f)) { f.delete(); if (!tmp.renameTo(f)) throw new java.io.IOException("can't rename " + tmp.getName()); }
            } catch (Exception e) { DebugLog.add(c, DebugLog.ERROR, "Chat history not written: " + e); }
        });
    }
}
