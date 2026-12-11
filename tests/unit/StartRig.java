package com.yosemite.arcade;

import com.sun.net.httpserver.HttpExchange;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Test helper (not a test): the start of a game (StreamStart, StreamRunning) with the REAL classes, against a
 * scripted RomM on this PC (Web), with no real waiting. What it puts in place of the device:
 *   - the screen: a StreamActivity made without running a constructor (no Activity can be built on the PC), whose
 *     screen-side methods only write down what they were asked (step, fail, giveUp, problem, unreachable, connect,
 *     endSession, detach, writeNote, finish, startActivity). Everything else on it is the app's own code. A new call
 *     from the start to a method of the screen not listed here runs the screen's real code and fails loudly;
 *   - its loading page (Page, in place of StreamScreens.Launch): writes down the problem page and keeps its buttons;
 *   - the clock (StreamStart.clock): a wait moves the time on at once; onSleep can press Back at a given wait;
 *   - the main and work threads: two Handlers the test runs by hand (main(), work());
 *   - the device's settings (Store): a map; the event log: kept in memory (log()); who is signed in: "player1".
 * One timeline (timeline()) has both sides in order: "server: claim", "screen: connect".
 * RomM's stream server for console n64, a game (rom 42) whose seat can boot a chosen save.
 */
final class StartRig implements AutoCloseable {

    static final String CONSOLE = "n64", ME = "player1", SERVER = "srv";
    static final int ROM = 42;

    /** One answer of the scripted server. code 0: the connection is dropped (no answer). then: runs before it answers. */
    static final class Answer {
        final int code; final String body; final Runnable then;
        Answer(int code, String body, Runnable then) { this.code = code; this.body = body; this.then = then; }
    }

    final Web web;
    final Screen a;
    final Page page;
    final android.content.Intent intent;
    final MapPrefs prefs;
    final List<String> timeline = Collections.synchronizedList(new ArrayList<String>());
    final List<JSONObject> claims = Collections.synchronizedList(new ArrayList<JSONObject>());
    /** The intents this screen started (Try again, start again). */
    final List<android.content.Intent> started = new ArrayList<>();

    // the clock
    final long t0 = System.currentTimeMillis();
    volatile long now = t0;
    volatile int sleeps;
    /** Runs at each wait (after the time moved on), with the number of the wait (1 first). */
    volatile java.util.function.IntConsumer onSleep;

    private final Map<String, List<Answer>> script = new HashMap<>();
    private final List<Object> saved = new ArrayList<>(); // static state to put back: {field, value}
    private final StartRig first; // the rig whose server and settings a next screen shares (null: this one)

    StartRig() throws Exception { this(null, null); }

    private StartRig(StartRig first, android.content.Intent next) throws Exception {
        this.first = first;
        if (first == null) {
            web = new Web(this::serve);
            prefs = new MapPrefs();
            keepStatic(DebugLog.class, "lines", new ArrayList<String>());
            keepStatic(DebugLog.class, "writeQueued", true); // (nothing written to a file)
            Object me = kept(Presence.class); // (who you are: one object, Presence.forgetMe replaces it)
            set(me, "meBase", web.base);
            set(me, "meName", ME);
            keepStatic(Presence.class, "kept", me);
            clearLockout();
            answer("GET /api/streaming/config", 200, "{\"containers\":[{\"platform\":\"n64\",\"label\":\"N64 seat\",\"emulator\":\"retroarch\","
                    + "\"supports_live_states\":true,\"supports_save_picker\":true,\"capabilities\":{\"autosave_slot\":0,\"max_slots\":4}}]}");
        } else {
            web = first.web;
            prefs = first.prefs;
        }
        intent = next != null ? next : new android.content.Intent();
        a = bare(Screen.class);
        a.rig = this;
        page = bare(Page.class);
        page.rig = this;
        set(a, "main", new android.os.Handler());
        a.work = new android.os.Handler();
        set(a, "game", new GamePhase());
        Store store = bare(Store.class);
        set(store, "p", prefs);
        a.store = store;
        a.launch = page;
        a.romId = ROM;
        a.apiOrigin = web.base;
        a.station = "/streaming";
        a.gameName = "Mario 64";
        a.platformName = "Nintendo 64";
        a.serverName = "your server";
        a.emulator = "";
        a.currentDisc = 1;
        set(a, "heartbeat", (Runnable) () -> say("screen: heartbeat"));
        StreamParty party = bare(StreamParty.class); // only its room context is posted: it finds a room and does nothing
        set(party, "a", a);
        set(party, "room", bare(RoomLink.class));
        set(a, "party", party);
        set(a, "spots", new StreamSpotWait(a));
        StreamStart start = new StreamStart(a);
        start.clock = new StreamStart.Clock() {
            @Override public long now() { return now; }
            @Override public void sleep(long ms) {
                now += ms;
                int n = ++sleeps;
                if (n > 5000) throw new IllegalStateException("more than 5000 waits: the start never ends");
                java.util.function.IntConsumer s = onSleep;
                if (s != null) s.accept(n);
            }
        };
        set(a, "start", start);
        set(a, "ownGame", new StreamRunning(a));
        a.session = new StreamSession(web.base, ROM);
        a.session.loadConfig(CONSOLE); // (as the screen's prepare does)
        timeline.clear();
        if (first != null) first.front = this;
    }

    /** The next screen (Try again, start again): the same server and settings, a new screen with that intent. */
    StartRig next(android.content.Intent i) throws Exception { return new StartRig(this, i); }

    @Override public void close() {
        android.os.Handler.forget();
        if (first != null) return;
        web.close();
        clearLockout();
        RoomLink.keep(null);
        for (int i = saved.size() - 2; i >= 0; i -= 2) {
            try { ((Field) saved.get(i)).set(null, saved.get(i + 1)); } catch (Exception e) { throw new RuntimeException(e); }
        }
    }

    // ---- the scripted server -----------------------------------------------------------------------------------

    /** What "METHOD /path" (no query) answers: each answer once, in order, the last one from then on. */
    StartRig answer(String call, Object... codesAndBodies) {
        List<Answer> l = new ArrayList<>();
        for (int i = 0; i < codesAndBodies.length; ) {
            int code = (Integer) codesAndBodies[i++];
            String body = (String) codesAndBodies[i++];
            Runnable then = i < codesAndBodies.length && codesAndBodies[i] instanceof Runnable ? (Runnable) codesAndBodies[i++] : null;
            l.add(new Answer(code, body, then));
        }
        root().script.put(call, l);
        return this;
    }

    private StartRig root() { return first == null ? this : first; }

    /** The screen that is in front now (the last next() made): its timeline gets the server's calls. */
    private volatile StartRig front = this;

    private void serve(HttpExchange x) throws Exception {
        String path = x.getRequestURI().getRawPath(), q = x.getRequestURI().getRawQuery();
        String body = read(x.getRequestBody());
        String call = x.getRequestMethod() + " " + path;
        Answer ans;
        synchronized (script) {
            List<Answer> l = script.get(call);
            ans = l == null || l.isEmpty() ? new Answer(404, "{\"detail\":\"Not Found\"}", null) : l.size() > 1 ? l.remove(0) : l.get(0);
        }
        StartRig to = front;
        String name = name(x.getRequestMethod(), path);
        if (name != null) to.say("server: " + name + (q == null ? "" : " " + q));
        if (name != null && name.equals("claim")) to.claims.add(new JSONObject(body));
        if (ans.then != null) ans.then.run();
        if (ans.code == 0) throw new java.io.IOException("no answer"); // (the connection is closed without one)
        Web.send(x, ans.code, "application/json", ans.body.getBytes(StandardCharsets.UTF_8));
    }

    /** A short name for a stream call ("claim", "status", ...); null for the config read. */
    private static String name(String method, String path) {
        String s = "/api/streaming/sessions";
        if (path.equals("/api/streaming/config")) return null;
        if (method.equals("POST") && path.equals(s)) return "claim";
        if (path.startsWith(s + "/")) {
            String rest = path.substring(s.length() + 1);
            int slash = rest.indexOf('/');
            if (slash < 0) return method.equals("DELETE") ? "release" : method + " " + path;
            return rest.substring(slash + 1); // status, heartbeat, save-and-exit
        }
        return method + " " + path;
    }

    private static String read(InputStream in) throws Exception {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        byte[] buf = new byte[4096];
        for (int n; (n = in.read(buf)) > 0; ) b.write(buf, 0, n);
        return new String(b.toByteArray(), StandardCharsets.UTF_8);
    }

    // ---- RomM's answers ----

    static String claimed(String at) {
        return "{\"platform\":\"n64\",\"container\":\"seat-1\",\"claimed_at\":\"" + at + "\",\"label\":\"N64 seat\"}";
    }

    static final String STARTING = "{\"status\":\"starting\",\"host\":null,\"extraction_phase\":\"loading\"}";

    static String active(String token) { return "{\"status\":\"active\",\"host\":\"/streaming/?token=" + token + "\"}"; }

    static String busy(String message, String claimedAt, boolean draining) {
        return "{\"detail\":{\"message\":\"" + message + "\",\"claimed_at\":\"" + claimedAt + "\",\"draining\":" + draining + "}}";
    }

    // ---- the screen and the threads ----------------------------------------------------------------------------

    /** Runs what the screen's main thread was given so far (and what that posts to it, until none is left). */
    void main() { while (a.main.waiting() > 0) a.main.runMine(); }

    /** Runs what the work thread was given so far (once round). */
    void work() { a.work.runMine(); }

    /** Back on the screen (StreamActivity.leave: what Back does before the game plays). */
    void back() { say("screen: Back"); a.leave(); }

    /** Presses a button of the problem page that is up. */
    void press(String label) {
        String[] b = page.buttons;
        for (int i = 0; b != null && i < b.length; i++) if (b[i].equals(label)) { say("screen: pressed " + label); page.actions[i].run(); return; }
        throw new T.Failed("no button \"" + label + "\" on the page (" + (b == null ? "no page" : String.join(", ", b)) + ")");
    }

    /** StreamActivity's own Try again (its problem page's first button). */
    void tryAgain() throws Exception {
        Method m = StreamActivity.class.getDeclaredMethod("retry");
        m.setAccessible(true);
        say("screen: pressed Try again");
        m.invoke(a);
    }

    /** Waits for the threads a save and quit runs on (StreamRunning) to finish: real threads, a few local calls. */
    void endThreads() throws InterruptedException {
        long until = System.currentTimeMillis() + 20_000;
        for (Thread t : Thread.getAllStackTraces().keySet()) {
            if (t.getName().equals("arcade-stream-end")) t.join(Math.max(1, until - System.currentTimeMillis()));
        }
    }

    void say(String s) { timeline.add(s); }

    /** The timeline as one line, a call or event asked again and again in a row said once ("status" x 40: "status"). */
    String order() {
        List<String> out = new ArrayList<>();
        synchronized (timeline) {
            for (String s : timeline) {
                String k = s.replaceAll(" claimed_at=[^ ]*$", "").replaceAll(" container=[^&]*&claimed_at=[^ ]*$", "");
                if (out.isEmpty() || !out.get(out.size() - 1).equals(k)) out.add(k);
            }
        }
        return String.join(", ", out);
    }

    /** How many times the timeline has that line (exactly, or as its start before a query). */
    int count(String what) {
        int n = 0;
        synchronized (timeline) { for (String s : timeline) if (s.equals(what) || s.startsWith(what + " ")) n++; }
        return n;
    }

    /** The event log's lines (time and kind cut off). */
    static List<String> log() {
        List<String> out = new ArrayList<>();
        try {
            Field f = DebugLog.class.getDeclaredField("lines");
            f.setAccessible(true);
            @SuppressWarnings("unchecked") List<String> l = (List<String>) f.get(null);
            synchronized (DebugLog.class) { for (String s : l) out.add(s.replaceFirst("^\\S+\\s+\\S+\\s+", "")); }
        } catch (Exception e) { throw new RuntimeException(e); }
        return out;
    }

    static boolean logged(String part) {
        for (String s : log()) if (s.contains(part)) return true;
        return false;
    }

    /** This device's note of a game it claimed (Store.streamClaim), as StreamActivity.writeNote writes it. */
    void note(String claimedAt, String container, int save) throws Exception {
        a.store.setStreamClaim(SERVER, ME, new JSONObject().put("romId", ROM).put("romName", "Mario 64").put("platform", CONSOLE)
                .put("container", container).put("claimedAt", claimedAt).put("save", save).put("open", false).put("disc", 1)
                .put("pid", 1).put("tvs", new org.json.JSONArray()).put("phones", new JSONObject()));
    }

    JSONObject note() { return a.store.streamClaim(SERVER, ME); }

    // ---- the stand-ins ------------------------------------------------------------------------------------------

    /** The stream screen with only its screen side replaced (see the class comment). */
    static class Screen extends StreamActivity {
        StartRig rig;
        boolean finishing;

        @Override void step(int i, String note) { rig.say("screen: step " + i + (note == null || note.isEmpty() ? "" : " (" + note + ")")); }
        @Override void stepWaits(int i, String note) { rig.say("screen: step " + i + " waits (" + note + ")"); }
        @Override void fail(String heading, String message) { rig.say("screen: fail: " + heading + ": " + message); }
        @Override void giveUp(String heading, String message) { rig.say("screen: giveUp: " + heading + ": " + message); }
        @Override void problem(String heading, String message, boolean more) { rig.say("screen: problem: " + heading + ": " + message); }
        @Override void unreachable() { rig.say("screen: unreachable"); }
        @Override void connect() { rig.say("screen: connect"); }
        @Override void endSession(boolean saveAsked, String why) {
            rig.say("screen: endSession(" + (saveAsked ? "save" : "no save") + ", " + why + ")" + (session.claimedAt == null ? " nothing claimed" : " claim " + session.claimedAt));
            game.end(null);
        }
        @Override void detach(String why) { rig.say("screen: detach(" + why + ")"); game.end(null); }
        @Override void writeNote(int disc) { rig.say("screen: note written"); }
        @Override void statsShown() { }
        @Override void pickAnother() { rig.say("screen: pick another game"); }
        @Override String serverId() { return SERVER; }
        @Override int discNumber(int fileId) { return fileId > 0 ? 1 : 0; }
        @Override int discOfState(int stateId) { return 0; }
        @Override public android.content.Intent getIntent() { return rig.intent; }
        @Override public void finish() { rig.say("screen: finish"); finishing = true; }
        @Override public void startActivity(android.content.Intent i) { rig.say("screen: start a screen"); rig.started.add(i); }
        @Override public boolean isFinishing() { return finishing; }
        @Override public boolean isDestroyed() { return false; }
        @Override public java.io.File getCacheDir() { return new java.io.File(System.getProperty("java.io.tmpdir")); }
    }

    /** The loading page: writes down what it is asked to show, keeps the problem page's buttons. */
    static class Page extends StreamScreens.Launch {
        StartRig rig;
        String[] buttons;
        Runnable[] actions;
        String heading;

        Page() { super(null); } // (never run: made without a constructor)

        @Override void setSub(String s) { rig.say("page: " + s); }
        @Override void longWait(String text) { }
        @Override void asking() { rig.say("page: asking"); }
        @Override void step(int i, String note) { rig.say("page: step " + i); }
        @Override void stepWaits(int i, String note) { rig.say("page: step " + i + " waits"); }
        @Override boolean showingProblem() { return heading != null; }
        @Override public void setVisibility(int v) { }
        @Override void showProblem(String heading, String message, String[] buttons, Runnable[] actions) {
            this.heading = heading;
            this.buttons = buttons;
            this.actions = actions;
            rig.say("page: " + heading + ": " + message + " [" + String.join(" | ", buttons) + "]");
        }
    }

    /** The device's settings file, in memory. */
    static final class MapPrefs implements android.content.SharedPreferences {
        final Map<String, Object> m = Collections.synchronizedMap(new HashMap<String, Object>());
        @Override public Map<String, ?> getAll() { return new HashMap<>(m); }
        @Override public String getString(String k, String d) { Object v = m.get(k); return v instanceof String ? (String) v : d; }
        @SuppressWarnings("unchecked")
        @Override public Set<String> getStringSet(String k, Set<String> d) { Object v = m.get(k); return v instanceof Set ? (Set<String>) v : d; }
        @Override public int getInt(String k, int d) { Object v = m.get(k); return v instanceof Integer ? (Integer) v : d; }
        @Override public long getLong(String k, long d) { Object v = m.get(k); return v instanceof Long ? (Long) v : d; }
        @Override public float getFloat(String k, float d) { Object v = m.get(k); return v instanceof Float ? (Float) v : d; }
        @Override public boolean getBoolean(String k, boolean d) { Object v = m.get(k); return v instanceof Boolean ? (Boolean) v : d; }
        @Override public boolean contains(String k) { return m.containsKey(k); }
        @Override public void registerOnSharedPreferenceChangeListener(OnSharedPreferenceChangeListener l) { }
        @Override public void unregisterOnSharedPreferenceChangeListener(OnSharedPreferenceChangeListener l) { }
        @Override public Editor edit() {
            final Map<String, Object> put = new HashMap<>();
            final List<String> gone = new ArrayList<>();
            return new Editor() {
                @Override public Editor putString(String k, String v) { put.put(k, v); return this; }
                @Override public Editor putStringSet(String k, Set<String> v) { put.put(k, v); return this; }
                @Override public Editor putInt(String k, int v) { put.put(k, v); return this; }
                @Override public Editor putLong(String k, long v) { put.put(k, v); return this; }
                @Override public Editor putFloat(String k, float v) { put.put(k, v); return this; }
                @Override public Editor putBoolean(String k, boolean v) { put.put(k, v); return this; }
                @Override public Editor remove(String k) { gone.add(k); return this; }
                @Override public Editor clear() { gone.addAll(m.keySet()); return this; }
                @Override public boolean commit() { for (String k : gone) m.remove(k); m.putAll(put); return true; }
                @Override public void apply() { commit(); }
            };
        }
    }

    // ---- reflection -----------------------------------------------------------------------------------------------

    /** An object made without running any constructor (an Activity or a View can't be built on the PC). */
    static <X> X bare(Class<X> c) throws Exception {
        Class<?> u = Class.forName("sun.misc.Unsafe");
        Field f = u.getDeclaredField("theUnsafe");
        f.setAccessible(true);
        return c.cast(u.getMethod("allocateInstance", Class.class).invoke(f.get(null), c));
    }

    /** Sets a field (final ones too) declared on the object's class or one above it. */
    static void set(Object o, String name, Object value) throws Exception {
        for (Class<?> c = o.getClass(); c != null; c = c.getSuperclass()) {
            try {
                Field f = c.getDeclaredField(name);
                f.setAccessible(true);
                f.set(o, value);
                return;
            } catch (NoSuchFieldException next) { /* the class above */ }
        }
        throw new NoSuchFieldException(name);
    }

    /** A new, empty object of the class's nested Kept (rule 12), to fill and put in with keepStatic(c, "kept", ...). */
    private static Object kept(Class<?> c) throws Exception {
        java.lang.reflect.Constructor<?> k = Class.forName(c.getName() + "$Kept").getDeclaredConstructor();
        k.setAccessible(true);
        return k.newInstance();
    }

    private void keepStatic(Class<?> c, String name, Object value) throws Exception {
        Field f = c.getDeclaredField(name);
        f.setAccessible(true);
        saved.add(f);
        saved.add(f.get(null));
        f.set(null, value);
    }

    private static void clearLockout() {
        try {
            for (String n : new String[]{"ending", "over"}) {
                Field f = Lockout.class.getDeclaredField(n);
                f.setAccessible(true);
                synchronized (Lockout.class) { ((Map<?, ?>) f.get(null)).clear(); }
            }
        } catch (Exception e) { throw new RuntimeException(e); }
    }
}
