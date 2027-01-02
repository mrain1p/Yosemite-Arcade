package com.yosemite.arcade;

import android.content.Intent;
import android.view.View;

import org.json.JSONObject;

/**
 * A game of yours that RomM still runs on this console, one per StreamActivity. It is found before anything is
 * claimed (checkRunning: this device's note says it claimed one and RomM says it still runs) or by the claim's own
 * "busy" answer (StreamStart), and is offered back instead of the console being "in use" by your own game:
 *   the busy page (showRunning): go back in, save and quit it, or Back, which leaves the running game alone;
 *   going back in (reattach): one heartbeat at once, then the room as after a claim; a game gone meanwhile leads to
 *   the start screen;
 *   "Save and quit it" (saveQuitRunning): StreamSession.end decides (rule 8). It is not this screen's session, so Back
 *   meanwhile only leaves and the save goes on.
 * A save and quit still under way, or a game still starting, has nothing to offer back yet (stillSaving,
 * stillStarting). What RomM's answers mean is plain Java (Lockout, ClaimAnswer); this is the page, the waits and the
 * words. The claim note it reads and the letting go of a game gone back into stay with the screen
 * (StreamActivity.writeNote, clearNote, detach).
 */
final class StreamRunning {
    private final StreamActivity a;

    StreamRunning(StreamActivity a) { this.a = a; }

    /** A game of yours RomM still runs on this console, as the busy screen and going back in need it. */
    private static final class Running {
        String claimedAt, container, name = "";
        int romId;            // the running game (0: not known)
        boolean same, here;   // it is this game; this device started it (its note says so)
        boolean open;         // started with Others can join on (known only when this device started it)
        int disc = 1;
        int startSave = SavePicture.START_UNKNOWN; // the in-game save its claim named (0 none), known when this device started it
        int[] tvs;            // this device's numbers for it (RoomLink.numbers) when it started it, else null
        JSONObject marks;     // what the phones in its room had said (RoomLink.marks), when this device started it
        long since;
    }

    /**
     * Before anything is claimed. A save and quit of a game on this console still under way is waited for. Then a
     * game of yours still running here is offered back (this device's note says it claimed one and RomM says it
     * still runs), instead of the console being "in use" by your own game. True when that took over.
     */
    boolean checkRunning() {
        if (Lockout.waitFor(a.session.platform, 0)) {
            a.main.post(() -> a.launch.setSub("Saving your last game first"));
            if (Lockout.waitFor(a.session.platform, 40_000)) DebugLog.add(a, DebugLog.ERROR, "Native stream: the last game's save and quit is still going after 40 s");
        }
        a.noteWho = Presence.me(a.apiOrigin);
        JSONObject note = a.noteWho.isEmpty() ? null : a.store.streamClaim(a.serverId(), a.noteWho);
        String back = a.getIntent().getStringExtra(StreamActivity.EXTRA_REATTACH);
        if (back != null) { // "Go back to that game" on another game's screen (or Try again after going back in)
            a.getIntent().removeExtra(StreamActivity.EXTRA_REATTACH);
            if (Lockout.isEnding(back)) { stillSaving(); return true; } // its save and quit outlasted the wait
            StreamSession.Own own = a.session.ownSession(a.session.platform, back);
            if (own.state == Lockout.MINE) {
                Running g = running(back, "", note);
                g.same = true; g.romId = a.romId;
                a.main.post(() -> a.launch.setSub("Going back into your game"));
                reattach(g);
                return true;
            }
            if (own.state == Lockout.STARTING) { stillStarting(); return true; }
            if (own.state == Lockout.ENDED) {
                DebugLog.add(a, DebugLog.EVENT, "Native stream: the game to go back into had ended (RomM saves it): a normal start");
                a.clearNote(back);
            } else DebugLog.add(a, DebugLog.ERROR, "Native stream: no answer about the game to go back into: a normal start (its note kept)");
            return false;
        }
        // a note about another console: nothing in the way here (RomM saves and ends that game by itself)
        if (note == null || !(a.session.platform.equals(note.optString("platform")) || note.optInt("romId") == a.romId)) return false;
        String at = note.optString("claimedAt");
        // still being saved and quit after the wait (an end can take a minute when the server is in trouble):
        // RomM still calls it active, but it is not a game to offer back
        if (Lockout.isEnding(at)) { stillSaving(); return true; }
        StreamSession.Own own = a.session.ownSession(a.session.platform, at);
        if (own.state == Lockout.ENDED) { a.clearNote(at); return false; }
        if (own.state == Lockout.STARTING) { stillStarting(); return true; } // the app closed while it started
        if (own.state != Lockout.MINE) { // nothing known: the note stays, and a claim finds out
            DebugLog.add(a, DebugLog.ERROR, "Native stream: no answer about your game claimed at " + at + ": a normal start (its note kept)");
            return false;
        }
        DebugLog.add(a, DebugLog.EVENT, "Native stream: your game claimed at " + at + " still runs on " + a.session.platform
                + (note.optInt("pid") == android.os.Process.myPid() ? " (left running by this run)" : " (the app closed during it)"));
        showRunningSoon(running(at, "", note));
        return true;
    }

    /** Works out which game runs and where it was started (work thread: may ask RomM's activity). */
    Running running(String at, String name409, JSONObject note) {
        Running g = new Running();
        g.claimedAt = at;
        g.since = StreamScreens.isoTime(at);
        g.here = note != null && at.equals(note.optString("claimedAt"));
        g.name = name409 == null ? "" : name409;
        if (g.here) {
            g.romId = note.optInt("romId");
            g.container = note.optString("container");
            g.open = note.optBoolean("open");
            g.disc = Math.max(1, note.optInt("disc", 1));
            g.startSave = note.optInt("save");
            if (g.name.isEmpty()) g.name = note.optString("romName");
            org.json.JSONArray tv = note.optJSONArray("tvs");
            if (tv != null) { g.tvs = new int[tv.length()]; for (int i = 0; i < g.tvs.length; i++) g.tvs[i] = tv.optInt(i); }
            g.marks = note.optJSONObject("phones");
        } else { // another device or a browser started it: RomM's activity says which game, and its container
            JSONObject act = a.session.myStream(a.noteWho);
            if (act != null) {
                g.romId = act.optInt("rom_id");
                g.container = StreamActivity.str(act, "device_id");
                if (g.name.isEmpty()) g.name = StreamActivity.str(act, "rom_name");
            }
        }
        g.same = g.romId > 0 ? g.romId == a.romId : !g.name.isEmpty() && g.name.equalsIgnoreCase(a.gameName);
        if (g.same) g.romId = a.romId;
        return g;
    }

    void showRunningSoon(Running g) { a.main.post(() -> showRunning(g)); }

    /** A save and quit of your game on this console is still under way: nothing to offer back or claim yet. */
    void stillSaving() {
        a.main.post(() -> a.problem("Your last game is still saving", "It frees the console in a moment. Try again then.", false));
    }

    /** Your game on this console is still starting (its room isn't ready): nothing to go back into yet. */
    void stillStarting() {
        a.main.post(() -> a.problem("The " + (a.platformName.isEmpty() ? "game" : a.platformName) + " console is in use",
                "Your game is still starting on it. Try again in a moment.", false));
    }

    /**
     * The busy screen for a game of yours (instead of "in use"): go back in, save and quit it, or Back. Back leaves
     * the running game alone. No game names in the buttons; elsewhere Back comes first (going back in takes the
     * game away from the other device), and a party launch never goes back into a running game.
     */
    private void showRunning(final Running g) {
        if (!Ui.alive(a) || a.game.ending()) return;
        a.game.stopWaiting(); // (found while waiting for a free spot: a game of our own has its own page)
        boolean party = a.getIntent().getBooleanExtra(StreamActivity.EXTRA_PARTY, false);
        int[] cs = Lockout.choices(g.same, g.here, party, g.romId > 0);
        boolean goBack = cs[0] == Lockout.GO_BACK || cs.length > 1 && cs[1] == Lockout.GO_BACK;
        String console = a.platformName.isEmpty() ? "your console" : "your " + a.platformName + " console";
        String since = g.since > 0 ? " (since " + StreamActivity.lower(StreamScreens.when(g.since)) + ")" : "";
        String name = !g.name.isEmpty() ? g.name : g.same ? a.gameName : "Another game of yours";
        String heading, msg = name + " is still running on " + console + since
                + (g.here ? "." : ", started on another device or in a browser.");
        if (g.same) {
            heading = g.here ? "Your game is still running" : "Your game is running on another device";
            if (party) msg += " Save and quit it to start it again for the party.";
            else if (g.here) msg += " Go back in where you left off, or save and quit it.";
            else msg += " Going back in moves it to " + Device.here(a) + ", and the other device stops showing it. Save and quit it ends it there too.";
        } else {
            heading = g.here ? "Your other game is still running" : "Your other game is running on another device";
            // (read as "one game per console on the server" before: it is per person, docs/stream-protocol.md)
            msg += " You can have one game running on each console at a time; other people's games don't count.";
            if (goBack && !g.here) msg += " Going back to it moves it to " + Device.here(a) + ".";
        }
        String[] labels = new String[cs.length];
        Runnable[] actions = new Runnable[cs.length];
        for (int i = 0; i < cs.length; i++) {
            labels[i] = Lockout.label(cs[i], g.same);
            actions[i] = cs[i] == Lockout.GO_BACK ? (g.same ? () -> { a.launch.step(2, null); a.launch.setSub("Going back into your game"); a.work.post(() -> reattach(g)); }
                    : () -> backToOther(g))
                    : cs[i] == Lockout.SAVE_QUIT ? () -> saveQuitRunning(g) : (Runnable) a::leave;
        }
        DebugLog.add(a, DebugLog.EVENT, "Native stream: offered your running game (" + (g.same ? "this game" : "game " + g.romId)
                + ", " + (g.here ? "started here" : "started elsewhere") + (party ? ", party launch" : "") + ")");
        a.launch.setVisibility(View.VISIBLE);
        // no note about this game's start from here: what follows is going back in, or saving the other game
        // (a start again is a new screen, which says it again)
        a.launch.longWait(null);
        a.launch.showProblem(heading, msg, labels, actions);
    }

    /**
     * Goes back into your running game (work thread): one heartbeat at once (it may be near RomM's 3 minutes
     * without one), then the room as after a claim. Gone meanwhile (RomM saved and ended it): the start screen.
     */
    private void reattach(Running g) {
        if (a.game.ending()) return;
        a.partyGame = false; // never the party's game: a party launch doesn't come here
        a.reattached = true; // (first: Back from now on saves and quits it)
        a.session.container = g.container;
        a.session.claimedAt = g.claimedAt;
        a.session.startSave = g.startSave; // (its in-game save's picture compares with the save it started with)
        JSONObject beat = a.session.heartbeat(); // (null: no answer to it, which says nothing: the status decides)
        boolean over = beat != null && !"active".equals(beat.optString("status", "active"));
        StreamSession.Own own = over ? null : a.session.ownSession(a.session.platform, g.claimedAt);
        int state = over ? Lockout.ENDED : own.state;
        if (a.game.ending()) return;
        if (state == Lockout.NO_ANSWER || state == Lockout.STARTING) { // not known to be over: left running, Try again goes back in
            DebugLog.add(a, DebugLog.ERROR, "Native stream: going back into your game: " + (state == Lockout.STARTING ? "its room isn't ready" : "no answer from RomM"));
            a.main.post(() -> {
                if (!Ui.alive(a) || a.game.ending()) return;
                if (state == Lockout.STARTING) a.giveUp("Your game is still starting", "Try again in a moment.");
                else a.giveUp("Couldn't reach your game", "The server didn't answer, so nothing was ended. Try again in a moment.");
            });
            return;
        }
        JSONObject now = own == null ? null : own.status;
        if (state == Lockout.ENDED || now == null) {
            DebugLog.add(a, DebugLog.EVENT, "Native stream: the game to go back into had just ended (RomM saves it): to the start screen");
            a.reattached = false;
            a.session.claimedAt = null;
            a.main.post(() -> {
                if (!Ui.alive(a) || a.game.ending()) return;
                Toasts.show(a.getApplicationContext(), "Your game ended meanwhile and was saved. Pick where to start.", Toasts.INFO, 5000);
                startAgain(null);
            });
            return;
        }
        a.token = StreamSession.token(StreamActivity.str(now, "host"));
        a.station = StreamSession.station(StreamActivity.str(now, "host"));
        a.openToOthers = g.open;
        a.opennessUnknown = !g.here;
        a.currentDisc = g.disc;
        // the phones that scanned this device's code before the app closed still carry its number, and the room
        // won't tell the new run what they asked for: both come from the note
        RoomLink.keep(g.tvs);
        a.keptMarks = g.marks;
        a.writeNote(a.currentDisc); // it is this device's game now
        DebugLog.add(a, DebugLog.EVENT, "Native stream: went back into " + a.gameName + " (claimed " + g.claimedAt + ", started "
                + (g.here ? "on this device" : "elsewhere") + ")");
        // another device of mine showing it lets go (privately, to my own name's other connections: rule 11). Also
        // when this device's note says it started here: another device may have gone back into it since.
        try { Hangout.send("game-moved", new JSONObject().put("platform", a.session.platform).put("claimed_at", g.claimedAt), Hangout.me()); }
        catch (Exception e) { DebugLog.add(a, DebugLog.ERROR, "Native stream: game-moved not sent: " + e); }
        a.work.postDelayed(a.heartbeat, 15_000);
        a.work.post(a.party::loadRoomContext);
        a.step(2, null);
        a.main.post(a::connect);
    }

    /** "Go back to that game": that game's own screen, which goes straight back in (EXTRA_REATTACH). */
    private void backToOther(Running g) {
        Store.Server s = a.store.active();
        if (s == null || g.romId <= 0) { a.leave(); return; }
        Intent other = Library.streamIntent(a, s, g.romId, a.apiOrigin).putExtra(StreamActivity.EXTRA_REATTACH, g.claimedAt)
                .putExtra(StreamActivity.EXTRA_SAME_GAME, true); // (straight from this game's screen: mic and camera as they are)
        a.partyGame = false;
        a.restarting = true;
        a.endSession(false, "Back to your other game"); // nothing is claimed on this screen: only the screen goes
        a.finish();
        a.startActivity(other);
    }

    /**
     * "Save and quit it": save and end the running game (StreamSession.end decides, rule 8), then the start
     * screen for this game, or for another game this game as Play was pressed. Not on this screen's session:
     * Back meanwhile only leaves, and the save goes on.
     */
    private void saveQuitRunning(Running g) {
        a.launch.step(0, null);
        a.launch.setSub("Saving your game first");
        final StreamSession s = new StreamSession(a.apiOrigin, g.romId > 0 ? g.romId : a.romId);
        s.platform = a.session.platform;
        s.container = g.container;
        s.claimedAt = g.claimedAt;
        s.autosaveSlot = a.session.autosaveSlot;
        s.noStates = a.session.noStates; // (the same console)
        final String who = a.noteWho, server = a.serverId(), oldName = !g.name.isEmpty() ? g.name : g.same ? a.gameName : "";
        Lockout.ending(g.claimedAt, s.platform);
        new Thread(() -> {
            StreamSession.End e = null;
            try {
                e = s.end(true);
                if (!e.held && who != null && !who.isEmpty()) a.store.clearStreamClaim(server, who, g.claimedAt);
                if (e.over) Lockout.over(g.claimedAt, s.platform, oldName, System.currentTimeMillis());
            } finally { Lockout.ended(g.claimedAt); }
            // whoever joined it leaves now (unknown elsewhere: told anyway). Said once RomM has answered, never before:
            // an end that was held back leaves the game running, and its guests would have been sent away (rule 11)
            if (!e.held && (g.open || !g.here) && g.romId > 0) {
                try { Hangout.sendEach("game-over", new JSONObject().put("rom_id", g.romId)); } catch (Exception ignored) { }
            }
            if (e.over) { // another device of mine still showing it lets go at once, with no call to RomM (rule 11: privately, to my own name)
                try { Hangout.send("game-ended", new JSONObject().put("platform", s.platform).put("claimed_at", g.claimedAt), Hangout.me()); }
                catch (Exception x) { DebugLog.add(a, DebugLog.ERROR, "Native stream: game-ended not sent: " + x); }
            }
            final StreamSession.End done = e;
            final int code = e.reply.code;
            final boolean lost = StreamSession.saveMayBeLost(true, done);
            if (StreamSession.checkFiled(true, done) && g.romId > 0) // (no picture: only whether the game's own save reached RomM; a game nobody could name can't be looked up)
                SavePictureUpload.after(a, s.api, s.romId, g.claimedAt, "", SavePicture.START_UNKNOWN, 0, null, a.notFiled(oldName));
            DebugLog.add(a, lost ? DebugLog.ERROR : DebugLog.EVENT, "Native stream: saved and quit your running game ("
                    + StreamSession.outcome(done) + "; container "
                    + (g.container == null || g.container.isEmpty() ? "not known" : g.container) + ", claimed at " + g.claimedAt + ")");
            a.main.post(() -> {
                if (!Ui.alive(a) || a.game.ending()) return; // Back meanwhile: it stays quit
                if (done.held) {
                    a.problem("Your game is still running", done.busy
                            ? "RomM was busy with your game, so nothing was ended. Try again in a moment, or go back in."
                            : done.kept
                            ? "The emulator didn't confirm the save, so nothing was ended. Try again in a moment, or go back in."
                            : StreamSession.refused(code)
                            ? "RomM no longer accepts your sign-in, so nothing was ended. Sign in again (Settings › Server & sign-in), then try again."
                            : (code == 404 ? "The server couldn't find it to save it" : "The server didn't answer the save")
                            + ", so nothing was ended. Try again in a moment.", false);
                    return;
                }
                // over before this end reached it (RomM's status calls a 404 over): ended, and saved, already
                if (lost) Toasts.show(a.getApplicationContext(), (done.reply.ok() ? "The emulator didn't confirm the save."
                        : "RomM couldn't save the game (" + code + ").") + " Your latest progress may not be stored.", Toasts.WARN, 5000);
                if (g.same) startAgain(null);
                else startAgain(new Intent(a.getIntent()));
            });
        }, "arcade-stream-end").start();
    }

    /** This game's screen again: the start screen (again null), or that intent. Main thread. */
    private void startAgain(Intent again) {
        if (again == null) {
            again = new Intent(a.getIntent()).putExtra(StreamActivity.EXTRA_PICK, true);
            for (String x : new String[]{StreamActivity.EXTRA_STATE, StreamActivity.EXTRA_SAVE, StreamActivity.EXTRA_FRESH, StreamActivity.EXTRA_NEWEST, StreamActivity.EXTRA_DISC, StreamActivity.EXTRA_LET_IN}) again.removeExtra(x);
        }
        again.removeExtra(StreamActivity.EXTRA_REATTACH);
        again.putExtra(StreamActivity.EXTRA_SAME_GAME, true);
        a.partyGame = false; // (the next screen is the party's game again when the intent says so)
        a.restarting = true;
        a.endSession(false, "Start again");
        a.finish();
        a.startActivity(again);
    }
}
