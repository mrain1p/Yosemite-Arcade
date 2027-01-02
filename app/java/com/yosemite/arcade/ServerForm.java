package com.yosemite.arcade;

import android.app.Activity;

import java.net.HttpURLConnection;
import java.net.URL;
import java.util.List;

/**
 * Adding a server, one way for both screens that do it: the first-run screen (StartActivity) and Settings' Add a
 * server (ServersActivity). Typed addresses are checked (check: each one's Result), then what saving them means is
 * decided (decide: refuse, use a server already saved, link to one that is the same RomM, or a new one), and carried
 * out the same way (merge, create, and the dialogs refuse / askSame). Plain Java but for check (network) and the dialogs.
 */
final class ServerForm {
    private ServerForm() { }

    /** An address's scheme switch: index 0 http, 1 https. */
    static final String[] SCHEMES = {"http://", "https://"};

    // ---- checking an address ------------------------------------------------------------------------------------

    /** One address's answer. */
    static final class Result {
        String typed;          // the address as it is saved when RomM didn't answer there (always with a scheme)
        String base;           // where RomM really answered (after redirects), or null
        String version = "", fingerprint = "", error;
        int ms = -1, consoles = -1;
        Romm.Probe probe;      // the heartbeat's answer

        boolean ok() { return base != null; }

        /** A server found on the network (Discovery): RomM, at the address it answered on. */
        static Result of(Romm.Probe p) {
            Result r = new Result();
            r.probe = p;
            r.typed = p.base;
            if (!p.isRomm) { r.error = p.error == null ? "nothing answered" : p.error; return r; }
            String old = Romm.tooOld(p.version);
            if (old != null) { r.version = p.version; r.error = old; return r; } // (L5: refused here, said plainly)
            r.base = p.base;
            r.version = p.version;
            r.fingerprint = p.fingerprint;
            return r;
        }
    }

    /**
     * The address to save for what was typed when RomM doesn't answer there: as typed with its scheme, else with
     * scheme (one of SCHEMES), else the first one tried (Romm.candidates: http at home, https on the internet).
     * null when nothing was typed.
     */
    static String address(String typed, String scheme) {
        String t = typed == null ? "" : typed.trim();
        if (t.isEmpty()) return null;
        if (Romm.hasScheme(t)) return Romm.clean(t);
        if (scheme != null) return Romm.clean(scheme + t);
        List<String> c = Romm.candidates(t);
        return c.isEmpty() ? null : c.get(0);
    }

    /**
     * Background: is it RomM, how quickly does it answer, how many consoles has it. scheme: one of SCHEMES, or null
     * for "try both" (an address typed without one, the switch untouched). null when nothing was typed.
     */
    static Result check(String typed, String scheme) {
        String at = address(typed, scheme);
        if (at == null) return null;
        boolean both = scheme == null && !Romm.hasScheme(typed.trim());
        Romm.Probe p = both ? Romm.resolve(typed) : Romm.probe(at, 8000); // (also opens the connection: the timed call below is fair)
        Result r = Result.of(p);
        r.typed = at;
        if (!r.ok()) return r;
        HttpURLConnection c = null;
        try {
            long t = android.os.SystemClock.elapsedRealtime();
            c = (HttpURLConnection) new URL(p.base + "/api/heartbeat").openConnection();
            c.setConnectTimeout(4000);
            c.setReadTimeout(4000);
            c.setRequestProperty("Accept", "application/json");
            if (c.getResponseCode() == 200) {
                org.json.JSONObject hb = new org.json.JSONObject(Romm.read(c.getInputStream()));
                r.ms = (int) Math.max(1, android.os.SystemClock.elapsedRealtime() - t);
                int n = Romm.consoles(hb);
                if (n >= 0) r.consoles = n;
            }
        } catch (Exception ignored) {
            // it answered the probe: the numbers are just left out
        } finally {
            if (c != null) c.disconnect();
        }
        return r;
    }

    // ---- what saving means ----------------------------------------------------------------------------------------

    /** Refused: home and away answer as two different RomM servers. */
    static final int CLASH = 1;
    /** Neither address answers: adding refuses (it can't tell it's RomM); an edit may save anyway. */
    static final int NONE = 2;
    /** Already on this device under one of these addresses: use it (merge what the form adds). */
    static final int KNOWN = 3;
    /** The same RomM as a saved server by its mark (version and consoles, so not certain): ask whether it is. */
    static final int SAME = 4;
    /** Save: a new server, or the one edited. */
    static final int SAVE = 5;

    static final class Decision {
        int kind;
        Store.Server server;          // KNOWN, SAME: the saved one
        String local, remote;         // what is saved: an address that answered as RomM reported it, the other as typed
        String fingerprint = "";
        final java.util.Set<String> consoles = new java.util.TreeSet<>(); // what it answered with (Store.Server.consoles)
        Result home, away;
    }

    /** Home and away both answer, as two different RomM servers (by their marks). */
    static boolean clash(Result home, Result away) {
        return home != null && home.ok() && away != null && away.ok() && !home.fingerprint.isEmpty()
                && !away.fingerprint.isEmpty() && !home.fingerprint.equals(away.fingerprint);
    }

    /** RomM answered at this address (not one saved as typed: Store.Server.unsure). */
    static boolean answered(Result r) { return r != null && r.ok(); }

    /** What an address is saved as: where RomM answered, else as typed; null for none. */
    static String saved(Result r) { return r == null ? null : r.ok() ? r.base : r.typed; }

    /**
     * What saving home and away (either may be null: not filled in) means, given the servers saved on this device.
     * adding: a new server is being added (an edit only refuses a clash, and asks when neither answers).
     * One address that answers is enough: the other is saved as typed and tried again later.
     */
    static Decision decide(Result home, Result away, List<Store.Server> savedServers, boolean adding) {
        // an internet address typed as the home one, the away one left empty: it is the away address (adding only)
        if (adding && away == null && home != null && !Romm.isLocalUrl(saved(home))) { away = home; home = null; }
        Decision d = new Decision();
        d.home = home;
        d.away = away;
        d.local = saved(home);
        d.remote = saved(away);
        boolean hOk = home != null && home.ok(), aOk = away != null && away.ok();
        Result any = hOk ? home : aOk ? away : null;
        if (any != null) d.fingerprint = any.fingerprint;
        if (any != null && any.probe != null) d.consoles.addAll(any.probe.consoles);
        if (clash(home, away)) {
            d.kind = CLASH;
            return d;
        }
        if (any == null) { d.kind = NONE; return d; }
        if (!adding) { d.kind = SAVE; return d; }
        Store.Server known = hOk ? Store.byAddress(savedServers, home.base) : null;
        if (known == null && aOk) known = Store.byAddress(savedServers, away.base);
        if (known != null) { d.kind = KNOWN; d.server = known; return d; }
        Store.Server same = any.probe != null ? Store.byAnswer(savedServers, any.probe) : Store.byFingerprint(savedServers, d.fingerprint);
        if (same != null) {
            d.kind = SAME;
            d.server = same;
            return d;
        }
        d.kind = SAVE;
        return d;
    }

    /** KNOWN and SAME linked: into gets the addresses it hasn't got yet, and the name when one was typed. Saved. */
    static Store.Server merge(Store store, Store.Server into, Decision d, String typedName) {
        into.readdress(into.local != null ? into.local : d.local, into.remote != null ? into.remote : d.remote,
                into.local == null && answered(d.home), into.remote == null && answered(d.away));
        if (typedName != null && !typedName.trim().isEmpty()) into.name = typedName.trim();
        store.save(into);
        return into;
    }

    /** SAVE (or SAME, "a different server"): a new server with the decided addresses. Saved. */
    static Store.Server create(Store store, Decision d, String name) {
        Store.Server s = store.newServer(name == null || name.trim().isEmpty() ? "RomM" : name.trim());
        s.readdress(d.local, d.remote, answered(d.home), answered(d.away));
        s.fingerprint = d.fingerprint;
        s.consoles.addAll(d.consoles);
        store.save(s);
        return s;
    }

    // ---- the dialogs (main thread) ----------------------------------------------------------------------------------

    /** CLASH or NONE when adding: why nothing was saved. */
    static void refuse(Activity a, Decision d) {
        String why;
        if (d.kind == CLASH) {
            why = "The home and away addresses answer as two different RomM servers. Add one now and the other as a server of its own.";
        } else {
            StringBuilder b = new StringBuilder("Neither address answers, so Yosemite Arcade can’t tell it’s RomM. "
                    + "Check the address and that the server is on.");
            for (Result r : new Result[]{d.home, d.away}) {
                if (r != null) b.append("\n\n").append(Romm.shortForm(r.typed)).append(": ").append(r.error == null ? "nothing answered." : r.error);
            }
            why = b.toString();
        }
        Ui.dialog(a, "Not saved").setMessage(why).setPositiveButton("OK", null).show();
    }

    /** SAME and linked: what it would add to the saved server (an address in a slot it has free). */
    static boolean adds(Decision d) {
        Store.Server s = d.server;
        return s != null && ((d.local != null && s.local == null) || (d.remote != null && s.remote == null));
    }

    /** SAME: "Same server?" link uses it (with what it adds, merge); the other answer saves it as another server. */
    static void askSame(Activity a, Decision d, Runnable link, Runnable another) {
        Store.Server same = d.server;
        boolean adds = adds(d);
        // review X6: anything on the network can answer with a server's public version and consoles, so "looks like" is
        // not proof, and adding it sends that server's sign-in there. Said plainly; the safe choice is the main one
        String at = Romm.shortForm(d.local != null ? d.local : d.remote);
        Ui.dialog(a, "Is this your server?")
                .setMessage("Something at " + at + " answers like " + same.displayName() + ", already on " + Device.here(a)
                        + ", but Yosemite Arcade can't check that it is the same server. "
                        + (adds ? "Add it only if you set up this address yourself: " : "Use it only if you set up this address yourself: ")
                        + same.displayName() + "'s sign-in will be sent there.")
                .setDisc(Dlg.DISC_WARN)
                .setPositiveButton("Save as another server", (dlg, w) -> another.run())
                .setNegativeButton(adds ? "It's mine: add it" : "It's mine: use it", (dlg, w) -> link.run())
                .setPrimaryFirst(true)
                .show();
    }
}
