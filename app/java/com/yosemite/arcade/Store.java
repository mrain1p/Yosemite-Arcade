package com.yosemite.arcade;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.UUID;

/**
 * Everything the app remembers: saved servers (each with an optional home and
 * away address) and the user's settings. One place, so every screen reads and
 * writes the same values. "revision" bumps on any change the website view
 * (MainActivity) must react to, so it rebuilds its page only when needed.
 */
final class Store {

    static final class Server {
        /**
         * No name of its own: none, blank, just an address (an address isn't a name), or "RomM", the name a server is
         * saved under when its name was left empty (the forms do that). The one test for it.
         */
        boolean unnamed() {
            return name == null || name.trim().isEmpty() || name.trim().matches("[0-9.:]+") || name.trim().equalsIgnoreCase("RomM");
        }

        /** The name to show as a title or label: the one you gave it, or "RomM". */
        String displayName() { return unnamed() ? "RomM" : name.trim(); }

        /** The name inside a sentence ("Streams from your server"): the one you gave it, or "your server". */
        String inSentence() { return unnamed() ? "your server" : name.trim(); }

        /** inSentence() of a server that may not be there. */
        static String inSentence(Server s) { return s == null ? "your server" : s.inSentence(); }

        String id;
        String name;
        String local;       // home-network address, preferred when reachable
        String remote;      // internet address, used away from home
        String fingerprint; // recognises this server at a newly found address
        /**
         * Its console folders as it last answered with them (Romm.Probe.consoles), lower case. What tells this server
         * from another RomM at the same home address on someone else's network (knowsConsoles). Empty: not known yet.
         */
        final Set<String> consoles = new TreeSet<>();
        /** A few of its covers, path to SHA-1 (Witness): what tells it where RomM names no consoles (5.6). Empty: none learnt yet. */
        final Map<String, String> covers = new TreeMap<>();
        long lastUsed;
        /**
         * Its addresses saved without having answered as this RomM (typed, "Save anyway"), in one spelling
         * (Romm.origin). Rule 2: its sign-in goes to none of them (Auth.origins), and Library.choose uses one only
         * once it answers with this server's own mark, which takes it off this list (Auth.answeredAt).
         */
        final Set<String> unsure = new TreeSet<>();

        String anyAddress() { return local != null ? local : remote; }

        /** address is one of this server's own: saved, and not unsure. */
        boolean sure(String address) {
            String o = Romm.origin(address);
            return o != null && !unsure.contains(o) && (o.equals(Romm.origin(local)) || o.equals(Romm.origin(remote)));
        }

        /**
         * RomM answered at address (p) as this server: any RomM at an address it is sure of, and at one saved
         * unchecked only with this server's own mark (none kept: it can't tell, so no).
         */
        boolean answersAs(String address, Romm.Probe p) {
            if (p == null || !p.isRomm) return false;
            String o = Romm.origin(address);
            if (o == null || !unsure.contains(o)) return !checkedByConsoles(o == null ? address : o) || knowsConsoles(p);
            return p.seenAs.contains(id) || fingerprint != null && !fingerprint.isEmpty() && fingerprint.equals(p.fingerprint);
        }

        /** RomM there names no consoles and hasn't this server's covers either, and this server's are known. */
        boolean strangeTo(Romm.Probe p) { return p != null && p.hidden && !covers.isEmpty() && !p.seenAs.contains(id); }

        /**
         * The mark to keep from this answer (review S6), or null: a new one, from an address this server is sure of.
         * An unsure address is never the source of the mark it is checked against.
         */
        String markToLearn(String address, Romm.Probe p) {
            String o = Romm.origin(address);
            if (p == null || !p.isRomm || o == null || unsure.contains(o) || !sure(address)) return null;
            return p.fingerprint == null || p.fingerprint.isEmpty() || p.fingerprint.equals(fingerprint) ? null : p.fingerprint;
        }

        /**
         * An address whose answer is checked against this server's consoles before its sign-in goes there: one on a
         * local network (the same private address and port can be anyone's on another Wi-Fi, a cafe's or a friend's)
         * or plain http (anyone on the way can answer). An https address on the internet has its certificate.
         * Phase 5 X2 (2026-12-16): any RomM at a sure home address got the sign-in, on whatever network.
         */
        static boolean checkedByConsoles(String address) {
            return address != null && (!address.startsWith("https://") || Romm.isLocalUrl(address));
        }

        /**
         * RomM answered (p) with this server's consoles: most of the ones it last had (7 in 10; adding or removing a
         * console, or a RomM update, still passes, and each answer that passes teaches the new list: Auth.answeredAt).
         * None known yet (saved before this check): it passes, and teaches them. One that names none to anyone not
         * signed in (RomM 5.6) is this server when its own covers are there (Witness); none of those known yet: it
         * passes once, and teaches them.
         */
        boolean knowsConsoles(Romm.Probe p) {
            if (p.hidden) return !strangeTo(p);
            if (consoles.isEmpty()) return true;
            int kept = 0;
            for (String c : consoles) if (p.consoles.contains(c)) kept++;
            return kept * 10 >= consoles.size() * 7;
        }

        /**
         * Puts in new home and away addresses (null: none). One that RomM did not answer at as this server now
         * (localAnswered, remoteAnswered: the form's check, its mark already compared), and that this server did
         * not already have as a sure one, is unsure.
         */
        void readdress(String local, String remote, boolean localAnswered, boolean remoteAnswered) {
            List<String> had = new ArrayList<>();
            for (String a : new String[]{this.local, this.remote}) if (sure(a)) had.add(Romm.origin(a));
            this.local = local;
            this.remote = remote;
            unsure.clear();
            String l = Romm.origin(local), r = Romm.origin(remote);
            if (l != null && !localAnswered && !had.contains(l)) unsure.add(l);
            if (r != null && !remoteAnswered && !had.contains(r)) unsure.add(r);
        }

        String summary() {
            if (local != null && remote != null) return "Home + away";
            return Romm.shortForm(anyAddress());
        }
    }

    /** Layout widths offered in settings (CSS px; 0 = the TV's own, ~960). */
    static final int[] LAYOUTS = {0, 1280, 1600, 1920};
    /** Their names, by LAYOUTS index. */
    static String[] layoutNames(Context c) {
        return new String[]{Device.tv(c) ? "Extra large (TV's own)" : "Extra large (the screen's own)", "Large", "Standard", "Small (desktop)"};
    }

    private final SharedPreferences p;
    private final Context app;

    Store(Context c) {
        app = c.getApplicationContext();
        p = Prefs.file(app, Prefs.MAIN); // (no side effects: there are a hundred of these; Debug's: ArcadeApp, SI-C8)
    }

    // ---- servers ----------------------------------------------------------------

    List<Server> servers() {
        List<Server> out = new ArrayList<>();
        try {
            JSONArray a = new JSONArray(p.getString("servers", "[]"));
            for (int i = 0; i < a.length(); i++) {
                JSONObject o = a.optJSONObject(i);
                if (o == null || o.optString("id").isEmpty()) continue; // (one bad entry never drops the rest, CL-C9)
                Server s = new Server();
                s.id = o.optString("id");
                s.name = o.optString("name", "RomM");
                s.local = o.isNull("local") ? null : o.optString("local", null);
                s.remote = o.isNull("remote") ? null : o.optString("remote", null);
                s.fingerprint = o.optString("fp", "");
                JSONArray cs = o.optJSONArray("consoles");
                for (int j = 0; cs != null && j < cs.length(); j++) s.consoles.add(cs.optString(j));
                JSONObject cv = o.optJSONObject("covers");
                for (java.util.Iterator<String> k = cv == null ? null : cv.keys(); k != null && k.hasNext(); ) { String path = k.next(); s.covers.put(path, cv.optString(path)); }
                s.lastUsed = o.optLong("used", 0);
                JSONArray u = o.optJSONArray("unsure");
                for (int j = 0; u != null && j < u.length(); j++) s.unsure.add(u.optString(j));
                if (s.anyAddress() != null) out.add(s);
            }
        } catch (Exception e) {
            Auth.note(DebugLog.ERROR, "The saved servers could not be read (" + e.getClass().getSimpleName() + ")");
        }
        return out;
    }

    Server server(String id) {
        for (Server s : servers()) if (s.id.equals(id)) return s;
        return null;
    }

    Server active() {
        String id = p.getString("active", null);
        return id == null ? null : server(id);
    }

    void setActive(String id) {
        Server s = server(id);
        if (s != null) { s.lastUsed = System.currentTimeMillis(); save(s); }
        p.edit().putString("active", id).apply();
        bump();
    }

    Server newServer(String name) {
        Server s = new Server();
        s.id = UUID.randomUUID().toString();
        s.name = name;
        return s;
    }

    /** One read-change-write of the saved servers at a time: a worker (nowSure) and a screen may write at once. */
    private static final Object SERVERS = new Object();

    void save(Server s) {
        synchronized (SERVERS) {
            List<Server> all = servers();
            boolean found = false;
            for (int i = 0; i < all.size(); i++) {
                if (all.get(i).id.equals(s.id)) { all.set(i, s); found = true; }
            }
            if (!found) all.add(s);
            write(all);
        }
        bump();
    }

    void remove(String id) {
        synchronized (SERVERS) {
            List<Server> all = servers();
            List<Server> keep = new ArrayList<>();
            for (Server s : all) if (!s.id.equals(id)) keep.add(s);
            write(keep);
        }
        if (id.equals(p.getString("active", null))) p.edit().remove("active").apply();
        bump();
    }

    /**
     * RomM answered at address, an unsure one of server id, as that server (Library.choose): it is sure now. Only
     * that address changes, as saved now (an edit meanwhile stays). True when it was unsure. Any thread.
     */
    boolean nowSure(String id, String address) {
        String o = Romm.origin(address);
        synchronized (SERVERS) {
            Server s = server(id);
            if (s == null || o == null || !s.unsure.remove(o)) return false;
            save(s);
            return true;
        }
    }

    /** The consoles server id answered with (Store.Server.consoles), kept. false: the same already, or no such server. */
    boolean learnConsoles(String id, java.util.Set<String> now) {
        if (now == null || now.isEmpty()) return false;
        synchronized (SERVERS) {
            Server s = server(id);
            if (s == null || s.consoles.equals(now)) return false;
            s.consoles.clear();
            s.consoles.addAll(now);
            save(s);
            return true;
        }
    }

    /**
     * The server's mark as one of its own addresses answered now (review S6: written only when the server was saved, so
     * after a RomM update or a new console an address saved unchecked was refused for good). Only from an answer it
     * trusts (Auth.answeredAt). True when it changed.
     */
    boolean learnMark(String id, String fp) {
        if (fp == null || fp.isEmpty()) return false;
        synchronized (SERVERS) {
            Server s = server(id);
            if (s == null || fp.equals(s.fingerprint)) return false;
            s.fingerprint = fp;
            save(s);
            return true;
        }
    }

    /** The covers server id is recognised by (Witness), kept. false: the same already, or no such server. */
    boolean learnCovers(String id, Map<String, String> now) {
        synchronized (SERVERS) {
            Server s = server(id);
            if (s == null || now.isEmpty() || s.covers.equals(now)) return false;
            s.covers.clear();
            s.covers.putAll(now);
            save(s);
            return true;
        }
    }

    /** The saved server a newly found address belongs to, if any: by its covers there, or by its mark. */
    Server byAnswer(Romm.Probe p) { return byAnswer(servers(), p); }

    /** The saved server with this address, compared in one spelling (Romm.origin: https://x:443 is https://x). */
    Server byAddress(String base) { return byAddress(servers(), base); }

    static Server byAnswer(List<Server> in, Romm.Probe p) {
        if (p == null) return null;
        for (Server s : in) if (p.seenAs.contains(s.id)) return s;
        return byFingerprint(in, p.fingerprint);
    }

    static Server byFingerprint(List<Server> in, String fp) {
        if (fp == null || fp.isEmpty()) return null;
        for (Server s : in) if (fp.equals(s.fingerprint)) return s;
        return null;
    }

    static Server byAddress(List<Server> in, String base) {
        for (Server s : in) {
            if (Romm.sameOrigin(base, s.local) || Romm.sameOrigin(base, s.remote)) return s;
        }
        return null;
    }

    private void write(List<Server> all) {
        JSONArray a = new JSONArray();
        try {
            for (Server s : all) {
                JSONObject o = new JSONObject();
                o.put("id", s.id).put("name", s.name)
                        .put("local", s.local == null ? JSONObject.NULL : s.local)
                        .put("remote", s.remote == null ? JSONObject.NULL : s.remote)
                        .put("fp", s.fingerprint == null ? "" : s.fingerprint)
                        .put("used", s.lastUsed);
                JSONArray u = new JSONArray();
                for (String x : s.unsure) if (x.equals(Romm.origin(s.local)) || x.equals(Romm.origin(s.remote))) u.put(x); // (only its addresses now)
                if (u.length() > 0) o.put("unsure", u);
                if (!s.consoles.isEmpty()) o.put("consoles", new JSONArray(s.consoles));
                if (!s.covers.isEmpty()) o.put("covers", new JSONObject(s.covers));
                a.put(o);
            }
        } catch (Exception ignored) { }
        p.edit().putString("servers", a.toString()).apply();
    }

    // ---- settings ---------------------------------------------------------------

    int layoutWidth() { return p.getInt("layoutWidth", 1600); }
    void setLayoutWidth(int w) { p.edit().putInt("layoutWidth", w).apply(); bump(); }

    boolean perf() { return p.getBoolean("perf", true); }
    void setPerf(boolean on) { p.edit().putBoolean("perf", on).apply(); bump(); }

    /** On a 4K TV, ask for a 1080p picture while Yosemite Arcade is on screen (a quarter of the pixels to draw). */
    boolean hd1080() { return p.getBoolean("hd1080", true); }
    /** The picture a game you start is streamed at: 1080 (16 Mbps) or 720 (8 Mbps, for slow connections). */
    int streamHeight() { return p.getInt("streamHeight", 1080) == 720 ? 720 : 1080; }
    void setStreamHeight(int h) { p.edit().putInt("streamHeight", h == 720 ? 720 : 1080).apply(); }
    /** How much data the picture of a game you start gets: StreamPicture.LIGHTER, STANDARD or SHARPER. */
    int streamQuality() { return Math.max(StreamPicture.LIGHTER, Math.min(StreamPicture.SHARPER, p.getInt("streamQuality", StreamPicture.STANDARD))); }
    void setStreamQuality(int q) { p.edit().putInt("streamQuality", q).apply(); }
    /** Phones and tablets: the picture a game you start on mobile data (or any metered network) is streamed at. */
    int mobileHeight() { return p.getInt("mobileHeight", 720) == 1080 ? 1080 : 720; }
    void setMobileHeight(int h) { p.edit().putInt("mobileHeight", h == 1080 ? 1080 : 720).apply(); }
    void setHd1080(boolean on) { p.edit().putBoolean("hd1080", on).apply(); }

    /** A TV: the safe line, design px from the sides and from the top and bottom (Screen edges; Look.SAFE_X / SAFE_Y). */
    int edgeX() { return Look.edgeX(p.getInt("edgeX", Look.EDGE_X)); }
    int edgeY() { return Look.edgeY(p.getInt("edgeY", Look.EDGE_Y)); }
    /** Keeps the line and puts it in force (Look.setEdges): screens built from now on keep to it. Main thread. */
    void setEdges(int x, int y) {
        p.edit().putInt("edgeX", Look.edgeX(x)).putInt("edgeY", Look.edgeY(y)).apply();
        Look.setEdges(x, y);
    }

    boolean bridge() { return p.getBoolean("bridge", true); }
    void setBridge(boolean on) { p.edit().putBoolean("bridge", on).apply(); bump(); }

    /**
     * "Are you still playing?" (IdleWatch): minutes a game of your own may go without a press before it asks, then
     * saves and closes. 10 by default; 0 = never asked. (1 is Debug mode's, for a test that needn't wait.)
     */
    int stillPlayingMinutes() {
        int m = Math.max(0, p.getInt("stillPlayingMin", IdleWatch.MINUTES[0]));
        return m == 1 && !debug() ? IdleWatch.MINUTES[0] : m; // (the test's minute counts only in Debug mode)
    }
    void setStillPlayingMinutes(int m) { p.edit().putInt("stillPlayingMin", m).apply(); }


    boolean rumble() { return p.getBoolean("rumble", true); }
    void setRumble(boolean on) { p.edit().putBoolean("rumble", on).apply(); }

    /**
     * Visibility: hidden = this TV appears offline to the other Yosemite Arcade devices (not in "On Yosemite Arcade now"; they leave our
     * games out, streams included) and RomM's page doesn't announce in-browser games. RomM's own website still lists
     * streams (RomM does that itself). Visible unless chosen.
     */
    boolean hidden() { return p.getBoolean("hidden", false); }
    void setHidden(boolean on) { p.edit().putBoolean("hidden", on).apply(); touch(); }
    /** RomM's page may announce in-browser games played on this TV (follows Visibility). */
    boolean shareActivity() { return !hidden(); }

    /** People the other Yosemite Arcade devices on the server in use said are hidden (lower-case names), kept across
     *  restarts. Per server: a name hidden on one is someone else on another (ST-D10). */
    Set<String> hiddenPeople() { return new java.util.HashSet<>(p.getStringSet("hiddenPeople." + p.getString("active", ""), new java.util.HashSet<String>())); }
    void setHiddenPeople(Set<String> names) { p.edit().putStringSet("hiddenPeople." + p.getString("active", ""), new java.util.HashSet<>(names)).apply(); }

    /** In-browser games' sound through Yosemite Arcade's own low-delay output (instead of the web view's). */
    boolean nativeGameSound() { return p.getBoolean("nativeGameSound", true); }
    void setNativeGameSound(boolean on) { p.edit().putBoolean("nativeGameSound", on).apply(); touch(); }

    /** The newest Yosemite Arcade version the daily check found ("" when none): shown as a chip until it's installed. */
    String updateFound() { return p.getString("updateFound", ""); }
    void setUpdateFound(String v) { p.edit().putString("updateFound", v == null ? "" : v).apply(); }


    /** Names of the stream server's settings seen last time on the server in use (to notice when it gains features). */
    String streamServerSettings() { return p.getString("streamServerSettings." + p.getString("active", ""), ""); }
    void setStreamServerSettings(String names) { p.edit().putString("streamServerSettings." + p.getString("active", ""), names).apply(); }

    /**
     * Whether the server in use's stream seat encodes H.265 on its graphics card, as its server_settings said:
     * CodecChoice.HW, CodecChoice.NO, "" not known yet (CodecChoice.seat), or "sw@" and a time: seen streaming H.265
     * in software then (CodecChoice.keep).
     */
    String seatHevc() { return p.getString("seatHevc." + p.getString("active", ""), ""); }
    void setSeatHevc(String v) { p.edit().putString("seatHevc." + p.getString("active", ""), v).apply(); }

    /** What this device learnt about decoding H.264 and H.265 (CodecChoice; device-wide, by decoder name). */
    CodecChoice.Device codecFacts(String hevcDecoder, String avcDecoder) {
        CodecChoice.Device d = new CodecChoice.Device();
        d.hevcDecoder = hevcDecoder;
        d.avcDecoder = avcDecoder;
        d.verdict = p.getString("hevcVerdict", "");
        d.verdictFor = p.getString("hevcDecoder", "");
        d.hevcMs = p.getFloat("hevcDecodeMs", 0);
        d.avcMs = p.getFloat("avcDecodeMs", 0);
        d.avcFor = p.getString("avcDecoder", "");
        d.avcGames = p.getInt("avcGames", 0);
        return d;
    }

    void setCodecFacts(CodecChoice.Device d) {
        p.edit().putString("hevcVerdict", d.verdict).putString("hevcDecoder", d.verdictFor).putFloat("hevcDecodeMs", (float) d.hevcMs)
                .putFloat("avcDecodeMs", (float) d.avcMs).putString("avcDecoder", d.avcFor).putInt("avcGames", d.avcGames).apply();
    }

    /**
     * This device has given a game its fast sound output (AAudio exclusive) before. A game that then gets only the slow
     * one is told so: the fast one is taken, and restarting the device frees it (AudioEngine).
     */
    boolean fastSoundSeen() { return p.getBoolean("fastSoundSeen", false); }
    void setFastSoundSeen() { p.edit().putBoolean("fastSoundSeen", true).apply(); }

    /** The bitrate the last game reached on one kind of network (StartRate.kind), and when: the next opens there. */
    int startRateKbps(String kind) { return p.getInt("startRate." + kind, 0); }
    long startRateAt(String kind) { return p.getLong("startRateAt." + kind, 0); }
    void setStartRate(String kind, int kbps, long at) {
        p.edit().putInt("startRate." + kind, kbps).putLong("startRateAt." + kind, at).apply();
    }

    /** Streams: "Play with others" (RomM's multiplayer: others can join from RomM). Remembered from the last game. */
    boolean playWithOthers() { return p.getBoolean("playWithOthers", false); }
    void setPlayWithOthers(boolean on) { p.edit().putBoolean("playWithOthers", on).apply(); }

    /**
     * Streams: the disc a multi-disc game is on since "Start on another disc" ({RomM file id, since when on
     * RomM's clock in ms}; {0, 0} none). RomM starts a save state on the disc it was made on only when the claim
     * names a disc, and its state list does not say which disc that is: so the app remembers, and names it for
     * states made after that start.
     */
    long[] streamDisc(String server, String who, int romId) {
        String[] v = p.getString(discKey(server, who, romId), "").split(",");
        try { return v.length == 2 ? new long[]{Long.parseLong(v[0]), Long.parseLong(v[1])} : new long[]{0, 0}; }
        catch (NumberFormatException e) { return new long[]{0, 0}; }
    }
    void setStreamDisc(String server, String who, int romId, int fileId, long since) {
        if (fileId <= 0) p.edit().remove(discKey(server, who, romId)).apply();
        else p.edit().putString(discKey(server, who, romId), fileId + "," + since).apply();
    }
    /** Per person: one person's disc says nothing about another's save states (ST-D10). */
    private static String discKey(String server, String who, int romId) {
        return "disc." + server + "." + (who == null ? "" : who.toLowerCase(java.util.Locale.ROOT)) + "." + romId;
    }

    /**
     * Streams: this server's stream seats give the host a player slot of its own (seen once: a host's seat message
     * named one). On such a server a host told "no slot" has given its slot to a guest: it holds none, it is not
     * free to drive every one (StreamSeating.seats).
     */
    boolean hostHoldsSlot(String server) { return p.getBoolean("hostSlot." + server, false); }
    void setHostHoldsSlot(String server) { if (!hostHoldsSlot(server)) p.edit().putBoolean("hostSlot." + server, true).apply(); }

    /**
     * Streams: this device's note of the game it claimed last, per person on a server ({romId, romName, platform,
     * container, claimedAt, save, open, disc, pid, tvs, phones}), kept until that game ends cleanly. A note still here means the app
     * closed while the game ran (or its end got no answer): the next start asks RomM whether it still runs. Null
     * when there is none. Written with commit(): it is there for the case where the app dies a moment later.
     */
    JSONObject streamClaim(String server, String who) {
        try { String v = p.getString(claimKey(server, who), null); return v == null ? null : new JSONObject(v); }
        catch (Exception e) { return null; }
    }
    void setStreamClaim(String server, String who, JSONObject note) {
        p.edit().putString(claimKey(server, who), note.toString()).commit();
    }
    /** Clears the note when it is about that claim (an older game ending never wipes a newer note). */
    void clearStreamClaim(String server, String who, String claimedAt) {
        JSONObject n = streamClaim(server, who);
        if (n != null && claimedAt != null && claimedAt.equals(n.optString("claimedAt"))) p.edit().remove(claimKey(server, who)).commit();
    }
    private static String claimKey(String server, String who) {
        return "claim." + server + "." + (who == null ? "" : who.toLowerCase(java.util.Locale.ROOT));
    }

    /** Streams: Resume opens the start screen every time (false: only when there is a real choice). */
    boolean resumeAsks() { return p.getBoolean("resumeAsks", false); }
    void setResumeAsks(boolean on) { p.edit().putBoolean("resumeAsks", on).apply(); }

    /** Stream stats on screen: 0 off, 1 simple (one line), 2 detailed. The one key for it (ST-C5). */
    int statsLevel() { int l = p.getInt("statsLevel", 0); return l >= 0 && l <= 2 ? l : 0; }
    void setStatsLevel(int l) { p.edit().putInt("statsLevel", l).apply(); }

    /** Friends' voices (1) and cameras (2) from the stream room, played on this device (bits; default both). */
    int roomMedia() { int m = p.getInt("roomMedia", 3); return m >= 0 && m <= 3 ? m : 3; }
    void setRoomMedia(int m) { p.edit().putInt("roomMedia", m).apply(); }
    /** Others' cameras on this device where there is no free space beside the game: CameraPlace.AUTO, OVER or STRIP. */
    int camLayout() { int v = p.getInt("camLayout", CameraPlace.AUTO); return v >= 0 && v < CameraPlace.LAYOUT_NAMES.length ? v : CameraPlace.AUTO; }
    void setCamLayout(int v) { p.edit().putInt("camLayout", v).apply(); }
    /** Camera opacity over the game, in percent (one of CameraPlace.OPACITY; 75 by default). */
    int camOpacity() { return CameraPlace.opacity(p.getInt("camOpacity", CameraPlace.OPACITY_DEFAULT)); }
    void setCamOpacity(int pct) { p.edit().putInt("camOpacity", CameraPlace.opacity(pct)).apply(); }
    /** Fade quiet cameras: a camera over the game drops to half that opacity while its person says nothing (on by default). */
    boolean camFade() { return p.getBoolean("camFade", true); }
    void setCamFade(boolean on) { p.edit().putBoolean("camFade", on).apply(); }
    /**
     * This device's own microphone / camera into games and parties (phones; a TV with a USB mic or webcam): off until
     * turned on in this party or game, and what was switched kept only between a party and a game (MediaStart;
     * mediaOff forgets it); a start that failed keeps it off for this run only.
     */
    boolean sendMic() { return sendMedia(false, false); }
    boolean sendCam() { return sendMedia(true, false); }
    /** The person switched it (from a switch that has no start of its own to fail: the party screen's). */
    void setSendMic(boolean on) { chose(false, on, true); }
    void setSendCam(boolean on) { chose(true, on, true); }

    /**
     * echoes: a phone's mic by the TV (it would carry the TV's sound to the others). It keeps a choice of its own,
     * so an On chosen in a party or a game of the phone's own never starts it by the TV.
     */
    boolean sendMedia(boolean cam, boolean echoes) {
        if (!Device.touch(app)) return p.getBoolean(cam ? "sendCam" : "sendMic", false);
        boolean byTv = echoes && !cam;
        int chosen = byTv ? p.getInt("micTvChoice", MediaStart.UNSET) : mediaChoice(cam);
        return MediaStart.on(chosen) && !(cam ? camFailed : micFailed);
    }

    /** A new party or a new game (MediaStart.newParty / newGame): mic and camera are off until switched on there. */
    void mediaOff() {
        micFailed = camFailed = false;
        if (!Device.touch(app)) p.edit().putBoolean("sendMic", false).putBoolean("sendCam", false).apply();
        else p.edit().putInt("micChoice", MediaStart.OFF).putInt("camChoice", MediaStart.OFF).putInt("micTvChoice", MediaStart.OFF).apply();
    }

    /** What the person last chose on this phone or tablet (MediaStart.UNSET: never). */
    int mediaChoice(boolean cam) { return p.getInt(cam ? "camChoice" : "micChoice", MediaStart.UNSET); }

    /** The person switched it: on as asked, ok: it really started (MediaStart.remember). */
    void chose(boolean cam, boolean on, boolean ok) { chose(cam, on, ok, false); }

    /** The same, echoes: the mic of a phone by the TV, whose choice is its own (sendMedia). */
    void chose(boolean cam, boolean on, boolean ok, boolean echoes) {
        boolean hand = Device.touch(app);
        int r = MediaStart.remember(hand, on, ok);
        if (!hand) { p.edit().putBoolean(cam ? "sendCam" : "sendMic", r == MediaStart.ON).apply(); return; }
        if (cam) camFailed = on && !ok; else micFailed = on && !ok;
        if (r != MediaStart.KEEP) p.edit().putInt(cam ? "camChoice" : echoes ? "micTvChoice" : "micChoice", r).apply();
    }

    /** It didn't start by itself (the party's call): off, as a TV remembers it; on a phone for this run only. */
    void mediaFailed(boolean cam) { chose(cam, true, false); }

    /** A phone's start that failed this run: off until the person switches it again (not remembered). */
    private static volatile boolean micFailed, camFailed;

    /** Stream frame rate: Auto (under Smooth, a 30 fps game whose copies are tiny is shown evenly, each frame two refreshes) or a steady 60. */
    boolean frameRateAuto() { return p.getBoolean("frameRateAuto", true); }
    void setFrameRateAuto(boolean on) { p.edit().putBoolean("frameRateAuto", on).apply(); }

    /** Stream picture pacing: lowest delay (each frame to the screen at once; the default since the mobile-data tests of
     *  2026-12-13) or smooth (one frame per screen refresh, the player's choice). Written only when the player picks. */
    boolean smoothPacing() { return p.getBoolean("smoothPacing", false); }
    void setSmoothPacing(boolean on) { p.edit().putBoolean("smoothPacing", on).apply(); }

    /** Stats on screen at all (statsLevel above 0). */
    boolean stats() { return statsLevel() > 0; }
    /** The on/off switch: on = Simple. */
    void setStats(boolean on) { setStatsLevel(on ? Math.max(1, statsLevel()) : 0); }

    boolean sounds() { return p.getBoolean("sounds", true); } // every screen since 0.25.0, on by default
    void setSounds(boolean on) { p.edit().putBoolean("sounds", on).apply(); bump(); }

    /** Background music while browsing (e.g. an internet radio stream); empty = off. */
    String musicUrl() { return p.getString("musicUrl", ""); }
    void setMusicUrl(String url) { p.edit().putString("musicUrl", url == null ? "" : url.trim()).apply(); }

    // ---- players: controller (descriptor) -> slot, remembered across sessions ----------

    /** Implementation of PadBridge.Slots backed by this store. */
    PadBridge.Slots slots() {
        return new PadBridge.Slots() {
            @Override public int remembered(String d) { return players().optJSONObject(d) == null ? -1 : players().optJSONObject(d).optInt("slot", -1); }
            @Override public boolean reservedForOther(int slot, String d) {
                JSONObject all = players();
                java.util.Iterator<String> it = all.keys();
                while (it.hasNext()) {
                    String k = it.next();
                    if (!k.equals(d) && all.optJSONObject(k) != null && all.optJSONObject(k).optInt("slot", -1) == slot) return true;
                }
                return false;
            }
            @Override public void remember(String d, int slot, String name) { assignPlayer(d, slot, name); }
            @Override public int options(String d) { return padOptions(d); }
        };
    }

    JSONObject players() {
        try { return new JSONObject(p.getString("players", "{}")); } catch (Exception e) { return new JSONObject(); }
    }

    /**
     * Put a controller in a slot; whoever held that slot moves to the controller's old slot (with none, it keeps its
     * entry and options without a seat, as freeSeat does).
     */
    void assignPlayer(String descriptor, int slot, String name) {
        JSONObject all = players();
        try {
            JSONObject mine = all.optJSONObject(descriptor);
            int old = mine == null ? -1 : mine.optInt("slot", -1);
            java.util.Iterator<String> it = all.keys();
            java.util.List<String> keys = new java.util.ArrayList<>();
            while (it.hasNext()) keys.add(it.next());
            for (String k : keys) {
                JSONObject o = all.optJSONObject(k);
                if (!k.equals(descriptor) && o != null && o.optInt("slot", -1) == slot) {
                    o.put("slot", old >= 0 ? old : -1);
                }
            }
            JSONObject entry = mine == null ? new JSONObject() : mine; // keeps the controller's options
            all.put(descriptor, entry.put("slot", slot).put("name", name));
        } catch (Exception ignored) { }
        p.edit().putString("players", all.toString()).apply();
    }

    void forgetPlayers() { p.edit().remove("players").apply(); }

    // ---- per-controller options (milestone 7): bit 1 swap A/B and X/Y, 2 invert left Y, 4 invert right Y ----
    static final int OPT_SWAP_FACE = 1, OPT_INVERT_LEFT_Y = 2, OPT_INVERT_RIGHT_Y = 4;

    int padOptions(String descriptor) {
        JSONObject o = players().optJSONObject(descriptor);
        return o == null ? 0 : o.optInt("options", 0);
    }

    void setPadOption(String descriptor, int bit, boolean on) {
        JSONObject all = players();
        try {
            JSONObject o = all.optJSONObject(descriptor);
            if (o == null) return;
            int v = o.optInt("options", 0);
            o.put("options", on ? (v | bit) : (v & ~bit));
            p.edit().putString("players", all.toString()).apply();
        } catch (Exception ignored) { }
    }

    /** Picture cache size in MB; 0 = off. */
    static final int[] PICTURE_CACHE = {0, 250, 500, 1000, 2000};
    static final String[] PICTURE_CACHE_NAMES = {"Off", "250 MB", "500 MB", "1 GB", "2 GB"};
    int pictureCacheMb() { return p.getInt("picCacheMb", 1000); }
    void setPictureCacheMb(int mb) { p.edit().putInt("picCacheMb", mb).apply(); }

    /**
     * This TV's own RomM token for a server, or null: from "sign in with a code", or the one it approved itself with
     * its web sign-in (Auth.ensureToken).
     */
    String token(String serverId) { return p.getString("token_" + serverId, null); }
    /** Only Auth.replace writes it (rule 2). commit: a profile switch or sign-out ends this process soon after. */
    void setToken(String serverId, String token) {
        if (token == null) p.edit().remove("token_" + serverId).commit(); else p.edit().putString("token_" + serverId, token).commit();
    }
    /**
     * The first-run step still owed on this device (FirstRun: NONE, CHECK, YOURS or TOUR). An owed step, not a done one:
     * an install from before the first run has none, so it never sees it. The device's, not a person's or a server's;
     * Reset empties it with the main file. commit: the app may be closed the moment a step is reached.
     */
    int firstRunOwed() { return p.getInt("firstRunOwed", 0); }
    void setFirstRunOwed(int step) { p.edit().putInt("firstRunOwed", step).commit(); }
    /** The sign-in (SavePictureUpload.signInKey) the "too old to add pictures" note was shown for: once per sign-in. */
    String oldSignInTold() { return p.getString("oldSignInTold", ""); }
    void setOldSignInTold(String key) { p.edit().putString("oldSignInTold", key).apply(); }
    /** The first run was finished or skipped on this device once: it is never owed again (until a Reset). */
    boolean firstRunDone() { return p.getBoolean("firstRunDone", false); }
    void setFirstRunDone() { p.edit().putBoolean("firstRunDone", true).commit(); }
    /** Recent library searches, newest first. */
    java.util.List<String> recentSearches() {
        java.util.List<String> out = new java.util.ArrayList<>();
        try {
            org.json.JSONArray a = new org.json.JSONArray(p.getString("recentSearches", "[]"));
            for (int i = 0; i < a.length(); i++) out.add(a.getString(i));
        } catch (Exception ignored) { }
        return out;
    }
    void addRecentSearch(String q) {
        java.util.List<String> l = recentSearches();
        l.remove(q);
        l.add(0, q);
        org.json.JSONArray a = new org.json.JSONArray();
        for (int i = 0; i < l.size() && i < 6; i++) a.put(l.get(i));
        p.edit().putString("recentSearches", a.toString()).apply();
    }
    /** What opens when Yosemite Arcade starts: 0 its own library, 1 RomM, 2 the settings home screen. */
    int startScreen() { return p.getInt("startScreen", 0); }
    void setStartScreen(int i) { p.edit().putInt("startScreen", i).apply(); }

    /**
     * A phone or tablet's game screen, per controller family (DS, 3DS): the lower screen is touched by finger on the
     * picture, and both screens show upright. Off by default: upright shows the top screen only.
     */
    boolean gameTouch(String fam) { return p.getBoolean("gameTouch." + fam, false); }
    void setGameTouch(String fam, boolean on) { p.edit().putBoolean("gameTouch." + fam, on).apply(); }
    /**
     * The on-screen controller's comfort on this device (TouchFace.LIFT_DP, BUZZ_NAMES, SEE): how high the upright
     * face sits (0 as drawn, 1, 2 higher), how strongly a press buzzes (0 off, 1 light, 2 strong) and how see-through
     * the sideways face is over the game (0 faint, 1 normal, 2 solid). As before when nothing was chosen.
     */
    int padLift() { return Math.max(0, Math.min(2, p.getInt("padLift", 0))); }
    void setPadLift(int i) { p.edit().putInt("padLift", i).apply(); }
    int padBuzz() { return Math.max(0, Math.min(2, p.getInt("padBuzz", 1))); }
    void setPadBuzz(int i) { p.edit().putInt("padBuzz", i).apply(); }
    int padSee() { return Math.max(0, Math.min(2, p.getInt("padSee", 1))); }
    void setPadSee(int i) { p.edit().putInt("padSee", i).apply(); }
    /** Held upright, where the game's picture is in the room above the controller (CameraPlace.AT_NAMES: 0 top, 1 middle, 2 bottom; a controller setting, TouchFace.setPref "pic"). */
    int picPlace() { return Math.max(0, Math.min(2, p.getInt("picPlace", 0))); }
    void setPicPlace(int i) { p.edit().putInt("picPlace", i).apply(); }
    /** How bright the on-screen controller is drawn on this device (TouchFace.DIM_NAMES: 0 bright, 1 dim, 2 dimmer). */
    int padDim() { return Math.max(0, Math.min(2, p.getInt("padDim", 0))); }
    void setPadDim(int i) { p.edit().putInt("padDim", i).apply(); }
    /** How far in from the edges a touch controller's buttons sit (TouchFace.SPREAD_NAMES; pad_touch.js PadTouch.place). */
    int padSpread() { return Math.max(0, Math.min(TouchFace.SPREAD_NAMES.length - 1, p.getInt("padSpread", 1))); }
    void setPadSpread(int i) { p.edit().putInt("padSpread", i).apply(); }
    /** How big the touch controller's buttons are (TouchFace.SIZE: 0 smaller, 1 normal, 2 bigger; pad_touch.js PadTouch.SIZE). */
    int padSize() { return Math.max(0, Math.min(2, p.getInt("padSize", 1))); }
    void setPadSize(int i) { p.edit().putInt("padSize", i).apply(); }
    /** The touch controller is the default pad, not the console's own look (as the phone page's Controller choice). */
    boolean padPlain() { return p.getBoolean("padPlain", false); }
    void setPadPlain(boolean on) { p.edit().putBoolean("padPlain", on).apply(); }
    /** The on-screen keyboard's height on this device, in dp, as last seen (the chat's quick pad is as tall); 0 = not seen yet. */
    int padKeyboard() { return p.getInt("padKeyboard", 0); }
    void setPadKeyboard(int dp) { p.edit().putInt("padKeyboard", dp).apply(); }

    /** Debug mode: computer inspection of the TV's WebView + presses/page changes in the log. */
    boolean debug() { return p.getBoolean("debug", false); }
    void setDebug(boolean on) {
        SharedPreferences.Editor e = p.edit().putBoolean("debug", on);
        // Debug's one-minute "still playing?" test ends with Debug mode, rather than coming back with it (ST-C5)
        if (!on && p.getInt("stillPlayingMin", -1) == 1) e.remove("stillPlayingMin");
        e.apply();
        PadBridge.fakePads = on;
        ArcadeApp.strict(on);
        bump();
    }

    /** Frees a player seat without forgetting the controller's options (its entry stays, with no seat). */
    void freeSeat(String descriptor) {
        try {
            JSONObject all = players();
            JSONObject o = all.optJSONObject(descriptor);
            if (o == null) return;
            o.put("slot", -1);
            p.edit().putString("players", all.toString()).apply();
        } catch (Exception ignored) { }
    }

    /** Early versions: this device is also offered pre-releases (off unless switched on; the device's, not a person's). */
    boolean earlyUpdates() { return p.getBoolean("earlyUpdates", false); }
    void setEarlyUpdates(boolean on) { p.edit().putBoolean("earlyUpdates", on).apply(); }
    long lastUpdateCheck() { return p.getLong("updCheck", 0); }
    void setLastUpdateCheck(long t) { p.edit().putLong("updCheck", t).apply(); }
    /** Not before this time does the app look for an update by itself again (a look that got no answer). */
    long updateRetryAt() { return p.getLong("updRetryAt", 0); }
    void setUpdateRetryAt(long t) { p.edit().putLong("updRetryAt", t).apply(); }

    /** Bumped on any change the website view must rebuild its page for. */
    int revision() { return p.getInt("rev", 0); }
    /** Asks the website view to rebuild its page when it next comes back (e.g. after signing out). */
    void touch() { bump(); }
    private void bump() { p.edit().putInt("rev", revision() + 1).apply(); }


    static int indexOf(int[] arr, int v, int fallback) {
        for (int i = 0; i < arr.length; i++) if (arr[i] == v) return i;
        return fallback;
    }
}
