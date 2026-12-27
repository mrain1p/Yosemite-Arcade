package com.yosemite.arcade;

import org.json.JSONObject;

/**
 * How a game ends for this screen when this screen didn't end it, one per StreamActivity (review 2026-12-08, SM-K1:
 * the game-over watch). The ways in: a guest hears the host's word (the room's frame, the hangout's "game-over"), the
 * room's session_ended, or RomM and the seat asked after a drop (ask); your own game is found over by a heartbeat's
 * 404 or an ask (own), or my other device's word that it saved and quit it ("game-ended") or went back into it on
 * itself ("game-moved"). GameEnd decides (once, whichever comes first, and the one end that waits for its word); this
 * clears the screen, says it, and finishes. Also the host's own word to the room as it ends (word). Main thread unless
 * said.
 */
final class StreamGameOver {

    private final StreamActivity a;
    /** How the game came to be over (GameEnd: one state, plain Java). */
    private final GameEnd end = new GameEnd();

    StreamGameOver(StreamActivity a) { this.a = a; }

    /** Over, however it was found: no reconnects, no "Connection lost", nothing more asked. */
    boolean over() { return end.over(); }

    /** A guest: what the host said with its FRAME_END (its party), or null. */
    JSONObject hostWord() { return (JSONObject) end.hostWord(); }

    /** Nothing of the game left in the way: the game menu, "Connection lost", "Are you still playing?". */
    private void clearScreen() {
        a.menu.closeMenu();
        a.dismissLost();
        a.idle.dismiss();
    }

    /** The host's word to the room as it ends the game: its party, when it is in one (PlayedWith's "Join the party"). */
    JSONObject word() {
        JSONObject w = new JSONObject();
        try {
            String pid = Party.id;
            if (pid != null) w.put("pid", pid).put("party_host", Party.host).put("party_game", a.partyGame);
            // RomM had ended it, not me (on another of my devices: savedElsewhere): the guests are not told I did
            // (PlayedWith.hostEnded)
            if (a.game.endedByRomm() && !end.savedElsewhere()) w.put("server", true);
        } catch (Exception ignored) { }
        return w;
    }

    // ---- the hangout's words about this game ----------------------------------------------------------------------

    /** "game-over": the host of the game we joined ended it: leave now instead of trying to reconnect. True: heard. */
    boolean hostSaysOver(String from, JSONObject m) {
        if (!a.guest() || a.game.ending() || m.optInt("rom_id") != a.romId
                || !from.equalsIgnoreCase(a.getIntent().getStringExtra(StreamActivity.EXTRA_JOIN_HOST))) return false;
        hostOver("its word in the hangout", m.optJSONObject("word"), true); // (its party, as the room's frame says it)
        return true;
    }

    /** "game-moved": I went back into this game on another of my devices: let go of it, without ending it. */
    boolean moved(String from, JSONObject m) {
        if (a.game.ending() || !Lockout.aboutMyGame(a.guest(), a.session.claimedAt, m.optString("claimed_at"), from, Hangout.me())) return false;
        DebugLog.add(a, DebugLog.EVENT, "Native stream: the game moved to another of your devices"
                + (a.away() ? " (while it waited here)" : ""));
        a.stepAway.stop(); // (away: no save and quit at the end of the wait, the game keeper lets go)
        if (Device.touch(a)) PartyService.dropGame(a);
        // this device is out of the game (the party's voice call comes back here); Party.game stays while it
        // runs on my other device, and goes when that one ends it (Party.message, "game-over")
        if (a.partyGame && Party.hosting) Party.leftGame();
        a.partyGame = false; // never Party.ended(): the party's members stay in the game
        a.clearNote(a.session.claimedAt);
        clearScreen();
        a.detach("Moved to another device");
        Toasts.show(a.getApplicationContext(), "Your game moved to another device", Toasts.INFO, 4000);
        a.finish();
        return true;
    }

    /** "game-ended": I saved and quit this game from another of my devices: it is over, nothing is left to end here. */
    boolean savedOnAnother(String from, JSONObject m) {
        if (!Lockout.aboutMyGame(a.guest(), a.session.claimedAt, m.optString("claimed_at"), from, Hangout.me())) return false;
        // this screen ending the game itself hears nothing more; one that found it over first (a heartbeat or a
        // drop, own, even its "Session ended" already up) says now what really happened
        if (!Ui.alive(a) || !end.savedOnAnother(Lockout.heedEnded(a.game.ending(), a.game.endedByRomm()))) return false;
        Runnable later = end.takeWaiting(); // ("Session ended", waiting for this word: never shown)
        if (later != null) a.main.removeCallbacks(later);
        DebugLog.add(a, DebugLog.EVENT, "Native stream: your game was saved and quit on another of your devices"
                + (a.away() ? " (while it waited here)" : ""));
        a.game.rommEnded(); // no heartbeat, save or release goes to RomM for it any more (endSession)
        a.clearNote(a.session.claimedAt);
        clearScreen();
        if (a.away()) PartyService.gameEnded(a, "Your game was saved and quit on another device");
        PlayedWith.Card card = a.endCard.hostCard(); // (before the end: who was in it)
        // the game really ended: the party hears it (onDestroy's Party.ended), unlike game-moved
        a.endSession(false, "Saved and quit on another device");
        Toasts.show(a.getApplicationContext(), "Your game was saved and quit on another device", Toasts.INFO, 5000);
        if (!a.endCard.show(card)) a.finish();
        return true;
    }

    // ---- a guest: the host's game is over -------------------------------------------------------------------------

    /**
     * A guest: the host's game is over. Its word in the room (FRAME_END, with its party) or in the hangout
     * ("game-over"), the room's session_ended, or RomM and the seat asked after a drop (ask). No retries, no
     * Reconnect, nothing to save (the game and its saves are the host's): "<host> ended the game" when the host's app
     * said so (fromHost), else "The game has ended" (PlayedWith.ended), then back to where the game was started, with
     * PlayedWith's card first when People were in it. word: the host's word, else null.
     */
    void hostOver(String how, JSONObject word, boolean fromHost) {
        if (!a.guest() || !Ui.alive(a)) return;
        switch (end.hostOver(word, fromHost, PlayedWith.hostEnded(fromHost, word != null && word.optBoolean("server")), a.game.ending())) {
            case NOW: { // already ending, waiting a moment for the host's word: here it is
                Runnable r = end.takeWaiting();
                if (r != null) { a.main.removeCallbacks(r); r.run(); }
                return;
            }
            case NOTHING: return; // (left already, or heard)
            default: break;
        }
        final boolean hostSaid = end.hostSaid();
        String host = a.hostName();
        DebugLog.add(a, DebugLog.EVENT, "Native stream: " + (host.isEmpty() ? "the host's" : host + "'s") + " game is over ("
                + how + (hostSaid ? ", the host's app said it ended it" : fromHost ? ", the host's app said the server ended it"
                : ", the server said so") + ")");
        a.stopReconnecting();
        clearScreen();
        if (a.away()) PartyService.gameEnded(a, PlayedWith.ended(host, hostSaid));
        // the host's word comes through the room and says which party is its own; the hangout's word or the room's end
        // can come first: a moment for it, unless nothing would come of it (the party's own members, away, no room)
        boolean waitForWord = end.waitForHostWord(!a.away() && !(a.partyGame && Party.in()) && a.party.room != null && a.party.room.up());
        Runnable r = this::endedByHost;
        if (!waitForWord) { r.run(); return; }
        end.waitWith(r);
        a.main.postDelayed(r, GameEnd.HOST_WORD_MS);
    }

    /** A guest, the host ended the game: the card, or (none to show) back where the game was started. */
    private void endedByHost() {
        end.waited();
        if (!Ui.alive(a) || a.game.ending()) return;
        final boolean hostSaid = end.hostSaid();
        String host = a.hostName();
        JSONObject w = hostWord();
        String pid = w == null ? "" : w.optString("pid");
        // in the party whose game it was: everyone goes back to the party screen together, no card
        boolean member = a.partyGame && Party.in() || Party.in() && !pid.isEmpty() && pid.equals(Party.id) && w.optBoolean("party_game");
        PlayedWith.Card card = a.endCard.guestCard(host, hostSaid, member, w);
        if (w != null && w.optBoolean("restart")) { // not over: the host restarts it to let someone in (restartJoinable)
            a.endSession(false, "The host restarts the game");
            String who = host.isEmpty() ? "The host" : host;
            if (!a.stepAway.endedAway()) Toasts.person(a, who + " restarts the game to let someone in. Ask "
                    + (host.isEmpty() ? "them" : host) + " for the new link to join again.", who, Look.face(who));
            a.finish();
            return;
        }
        a.endSession(false, hostSaid ? "The host ended the game" : "The server ended the game");
        if (card == null || a.stepAway.endedAway()) {
            String words = PlayedWith.ended(host, hostSaid);
            if (!a.stepAway.endedAway()) {
                if (hostSaid) { String who = host.isEmpty() ? "The host" : host; Toasts.person(a, words, who, Look.face(who)); }
                else Toasts.show(a, words, Toasts.INFO);
            }
            a.finish();
            if (member && a.backToParty()) a.startActivity(Party.screen(a));
            return;
        }
        if (!a.endCard.show(card)) a.finish();
    }

    // ---- your own game is over on the server ----------------------------------------------------------------------

    /**
     * Your own game is over on the server and this screen didn't end it: a heartbeat's 404, or the picture dropped,
     * and RomM's status calls it over. Another of my devices that saved and quit it sends its word ("game-ended") only
     * once RomM has answered it, a moment after RomM already calls it over here: so this waits OWN_WORD_MS for that word
     * ("Your game was saved and quit on another device") before it says "Session ended". No reconnects meanwhile, and
     * nothing more goes to RomM for it.
     */
    void own(String how) {
        if (a.guest() || !Ui.alive(a) || !end.ownOver(a.game.ending())) return;
        a.game.rommEnded();
        DebugLog.add(a, DebugLog.EVENT, "Native stream: RomM's status says your game is over (" + how + ")");
        a.stopReconnecting();
        final String at = a.session.claimedAt;
        a.work.post(() -> a.clearNote(at));
        clearScreen();
        Runnable r = () -> {
            end.waited();
            if (!Ui.alive(a) || a.game.ending()) return;
            if (a.away()) PartyService.gameEnded(a, "Your game ended on the server");
            a.fail("Your game ended", "Your game ended on the server.");
        };
        end.waitWith(r);
        a.main.postDelayed(r, GameEnd.OWN_WORD_MS);
    }

    // ---- your own game's emulator stopped on the seat ------------------------------------------------------------

    /** The problem page's words when the game's emulator stopped on the seat. */
    static final String STOPPED_HEADING = "The game stopped";
    static final String STOPPED_WORDS = "The game stopped on your server. A save was tried: if it worked, Resume has it; if not, you go on from your last save.";

    /**
     * Your own game's emulator stopped on the seat (EmulatorStop: no picture and no sound for a while, the connection
     * up). RomM still calls the game running and the seat tells nobody, so this screen ends it: a save and quit would
     * wait for an emulator that is gone ("The emulator didn't confirm the save."), so the console is freed without a
     * save state (what the game wrote itself before it stopped is kept: RomM files the save files on every end), and
     * the problem page says so, with its next steps. quietMs: how long nothing came; moved: the game had shown.
     */
    void stopped(long quietMs, boolean moved) {
        if (a.guest() || !Ui.alive(a) || !end.stopped(a.game.ending())) return;
        DebugLog.add(a, DebugLog.ERROR, "Native stream: no picture and no sound for " + quietMs / 1000
                + " s while the seat kept the connection (" + (moved ? "after the game showed" : "since its first picture")
                + ", emulator " + (a.session.emulator.isEmpty() ? "?" : a.session.emulator) + "): the game stopped on the server");
        a.stopReconnecting();
        clearScreen();
        a.stoppedOnServer(STOPPED_HEADING, STOPPED_WORDS);
    }

    // ---- the ask after a drop -------------------------------------------------------------------------------------

    /**
     * The picture dropped: is the game still running? A guest: is the host's? RomM's list of games open to others (a
     * joined player's game is one; a friend's invite link has no RomM here) and the seat, asked about our own place in
     * it (HostCheck decides); over: hostOver. Your own game: RomM's status for its claim (another of your devices
     * may have saved and quit it, its word in the hangout still on its way); over: own. Running, or no answer:
     * nothing here, the reconnect path goes on. At most one ask at a time and one every 5 s. True while an ask is
     * under way.
     */
    boolean ask() {
        // (an invite's guest is joined too: prepareInvite)
        GameEnd.Act ask = end.ask(android.os.SystemClock.elapsedRealtime(), a.game.ending());
        if (ask != GameEnd.Act.START) return ask == GameEnd.Act.NOW;
        if (!a.guest()) {
            final String platform = a.session.platform, at = a.session.claimedAt;
            new Thread(() -> {
                int state = a.session.ownSession(platform, at).state;
                // (a phone that changed Wi-Fi can find another server's 404 at the old address: asked where RomM answers now)
                if (state == Lockout.ENDED && a.apiElsewhere()) state = a.session.ownSession(platform, at).state;
                final int own = state;
                a.main.post(() -> {
                    end.answered();
                    if (own == Lockout.ENDED) own("asked after the picture dropped");
                    else if (a.store.debug()) DebugLog.add(a, DebugLog.EVENT, "Native stream: the picture dropped; RomM's status for your game: "
                            + (own == Lockout.NO_ANSWER ? "no answer" : "still yours"));
                });
            }, "arcade-own-check").start();
            return true;
        }
        final String host = a.hostName(), platform = a.getIntent().getStringExtra(StreamActivity.EXTRA_JOIN_PLATFORM),
                container = a.getIntent().getStringExtra(StreamActivity.EXTRA_JOIN_CONTAINER), origin = a.streamOrigin,
                path = a.station + "/api/session/context", seatToken = a.roomUserToken != null ? a.roomUserToken : a.token;
        final boolean viaRomm = !a.role().byInvite() && platform != null;
        new Thread(() -> {
            int romm = HostCheck.UNKNOWN;
            if (viaRomm) {
                RommApi.Reply r = a.session.joinableReply();
                boolean listed = false;
                org.json.JSONArray l = r.ok() ? r.json().optJSONArray("sessions") : null;
                for (int i = 0; l != null && i < l.length(); i++) {
                    JSONObject o = l.optJSONObject(i);
                    if (o != null && HostCheck.sameGame(host, platform, container, a.romId, RommApi.str(o, "host_username"),
                            RommApi.str(o, "platform"), RommApi.str(o, "container"), o.optInt("rom_id"))) listed = true;
                }
                romm = HostCheck.romm(r.ok() && l == null ? 0 : r.code, listed);
            }
            int seatCode = origin == null || seatToken == null ? 0 : StationApi.status(origin, seatToken, "GET", path);
            final int seat = HostCheck.seat(seatCode);
            final boolean over = HostCheck.over(romm, seat);
            final String said = "RomM " + (romm == HostCheck.RUNS ? "lists it" : romm == HostCheck.ENDED ? "doesn't list it" : viaRomm ? "didn't answer" : "not asked")
                    + ", the seat " + (seat == HostCheck.RUNS ? "still has us" : seat == HostCheck.ENDED ? "answered " + seatCode : "didn't answer");
            a.main.post(() -> {
                end.answered();
                if (over) hostOver("asked after the picture dropped: " + said, null, false);
                else if (a.store.debug()) DebugLog.add(a, DebugLog.EVENT, "Native stream: the picture dropped; the host's game: " + said);
            });
        }, "arcade-host-check").start();
        return true;
    }
}
