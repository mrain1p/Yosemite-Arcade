package com.yosemite.arcade;

import android.content.Intent;

import org.json.JSONObject;

/**
 * The start of your own game, from the start that was picked to a console that is claimed and ready: one per
 * StreamActivity (rule 8 of docs/architecture.md for the saves it touches). In order:
 *   the memory card that goes with a picked save or save state (startWithSave, cardForState, makeRestored), asked about
 *   before anything is claimed when it can't be set (cardFailed, cardRefused, savesAsk);
 *   a game this app just ended on the console is waited out (settle);
 *   the claim, asked again while the console only lets its last game go (claim, waitFreeing), each answer told apart by
 *   ClaimAnswer; then the wait for the game's room with a heartbeat every 15 s, one more claim when RomM gave up right
 *   after an end here (claimOnceMore), and the word when it never started (notStarted).
 * What each way out leaves on the server. Before the claim's own answer nothing is claimed, so every question and
 * wait before it holds no console. After it: Back while the claim was on its way gives the console back here, a
 * stopped wait for a spot gives it back in StreamSpotWait.came, a start RomM gave up on has let the console go
 * already, and a start that never came up is freed by StreamActivity.giveUp. Every problem page's Try again and Back
 * end in StreamActivity.endSession, which frees whatever is still claimed. A new way out says here which of these
 * it is.
 * The decisions are plain Java (ClaimAnswer, Lockout, SaveArchives); this is their order, the waits and the words.
 * Work thread unless said; what it shows goes through the screen's main thread. Every wait and every reading of the
 * time goes through clock, so the order is tested with a scripted server and no real waiting (tests/unit/StartRig).
 */
final class StreamStart {
    private final StreamActivity a;

    StreamStart(StreamActivity a) { this.a = a; }

    /** The time and the waits of a start: the device's own (REAL); a test's runs at once. */
    interface Clock {
        long now();
        void sleep(long ms) throws InterruptedException;
    }

    static final Clock REAL = new Clock() {
        @Override public long now() { return System.currentTimeMillis(); }
        @Override public void sleep(long ms) throws InterruptedException { Thread.sleep(ms); }
    };

    /** This start's clock (REAL but in a test). */
    Clock clock = REAL;

    /**
     * The in-game save filed at the same quit as this state (RomM writes the state, then the save archive a few
     * seconds later). Without it RomM restores the NEWEST in-game save, and a state older than that save leaves
     * the game with a stale picture of its memory card: GameCube games (Pikmin 2) then hang on their next save.
     */
    private Integer pairedSave(int stateId, org.json.JSONArray saves) {
        JSONObject sv = SaveArchives.pairedWith(a.session.state(stateId), saves);
        return sv == null ? null : sv.optInt("id");
    }

    /**
     * GameCube and other consoles without a save picker: RomM boots a state with the NEWEST save archive, and it
     * files one on every quit (also "Quit without saving"). A state then runs with a memory card from later on,
     * and the game freezes on its next card read or write (Pikmin 2, 2026-12-03). So the archive filed with this
     * state is made the one RomM restores (makeRestored). Upstream: romm#5847.
     */
    private int cardForState(int stateId) {
        org.json.JSONArray saves = a.session.savesRead();
        JSONObject state = a.session.state(stateId);
        // not read is not "no card goes with it": booting the state with the newest card is the very mismatch this
        // guards against, so the player is asked (Try again, Start anyway) as for a card that couldn't be set
        // (review 2026-12-24, 30)
        if (saves == null || state == null) return CARD_FAILED;
        JSONObject paired = SaveArchives.pairedWith(state, saves);
        if (paired == null) return CARD_OK;
        return makeRestored(paired, saves, "state " + stateId, "Getting the memory card that goes with this save state");
    }

    /**
     * Starts with one in-game save picked on the game page or the start screen. With a save picker RomM boots it
     * itself (save_id); elsewhere (GameCube, Wii U) the game starts fresh with that save made the one RomM restores.
     */
    void startWithSave(int saveId) {
        if (a.game.ending()) return; // Back already: nothing is rewritten or claimed
        if (a.session.savePicker) { claim(null, saveId, null); return; }
        if (a.cardAnyway) { claim(null, null, null); return; } // "Start anyway": with the card RomM restores
        org.json.JSONArray saves = a.session.savesRead();
        // not read is not "this save is gone": the game would start with whatever RomM restores, without a word, so
        // the player is asked as for a card that couldn't be set (review 2026-12-24, 30)
        if (saves == null) {
            DebugLog.add(a, DebugLog.ERROR, "Native stream: the in-game saves couldn't be read, asked before starting with in-game save " + saveId);
            cardFailed(() -> startWithSave(saveId), () -> claim(null, null, null));
            return;
        }
        JSONObject sv = SaveArchives.byId(saves, saveId);
        // (only an archive can be made the one RomM restores; such a console never boots a bare save)
        int card = sv != null && SaveArchives.isArchive(sv) ? makeRestored(sv, saves, "in-game save " + saveId, "Getting your in-game save ready") : CARD_OK;
        if (card == CARD_REFUSED) { cardRefused(() -> claim(null, null, null)); return; }
        if (card == CARD_FAILED) { cardFailed(() -> startWithSave(saveId), () -> claim(null, null, null)); return; }
        claim(null, null, null);
    }

    /**
     * RomM restores the archive written last (updated_at). Writing this one back onto itself (same bytes) makes it
     * that one; skipped when it already is, or when the one RomM would restore holds the same game save files.
     * CARD_REFUSED when RomM refused it (401 / 403: a sign-in without the right to write saves, e.g. a code sign-in made
     * before 0.26.7 asked for it), CARD_FAILED when it could not be done for any other reason (no answer, a server
     * error): either way the game would start with a newer memory card, so the player is asked first (rule 8).
     */
    private int makeRestored(JSONObject want, org.json.JSONArray saves, String why, String sub) {
        int pid = want.optInt("id");
        JSONObject now = SaveArchives.restored(saves, StreamActivity.str(want, "emulator"));
        if (now == null || now.optInt("id") == pid) return CARD_OK;
        if (SaveArchives.sameCard(a.apiOrigin, want, now)) return CARD_OK;
        a.main.post(() -> { if (a.launch != null) a.launch.setSub(sub); });
        long t0 = android.os.SystemClock.elapsedRealtime();
        RommApi.Reply r = a.session.rewriteSave(pid, StreamActivity.str(want, "file_name"), new java.io.File(a.getCacheDir(), "card-" + pid + ".zip"));
        DebugLog.add(a, r.ok() ? DebugLog.EVENT : DebugLog.ERROR, "Native stream: " + why + ": made in-game save " + pid
                + " the one RomM restores (was " + now.optInt("id") + ") -> " + r.code
                + " in " + (android.os.SystemClock.elapsedRealtime() - t0) + " ms");
        return r.ok() ? CARD_OK : r.code == 401 || r.code == 403 ? CARD_REFUSED : CARD_FAILED;
    }

    /** What makeRestored found. */
    private static final int CARD_OK = 0, CARD_REFUSED = 1, CARD_FAILED = 2;
    /** "Start anyway" after the save states could not be read: this start goes on as if there were none. */
    volatile boolean statesAnyway;
    /** The same for the game's own saves on a console with a save picker (savesUnread). */
    volatile boolean savesAnyway;

    /**
     * A console with a save picker (N64, PlayStation, ...): RomM didn't answer for the game's own saves. Starting would
     * offer no newer save and pair a save state with none: Try again, Start anyway (as if there were none), Back.
     */
    void savesUnread(Runnable again, Runnable go) {
        savesAsk("Couldn't read this game's saves", "Your server didn't hand over this game's saves, so a newer save may be missing here.",
                again, () -> { savesAnyway = true; go.run(); });
    }

    /**
     * The save's own memory card could not be set (not a refusal), or the in-game saves it is found among could not be
     * read: Try again, Start anyway (with the card RomM restores), Back.
     */
    void cardFailed(Runnable again, Runnable go) {
        savesAsk("Couldn't get this save ready", "Your server didn't answer when the app set the memory card that goes with this "
                + "save. Starting anyway uses a newer card, and the game may freeze when it saves.",
                again, () -> { a.cardAnyway = true; go.run(); });
    }

    /**
     * A save of the player's could not be read or made ready before the start: asked before anything is claimed, so
     * no console is held while this is up. again and go run on the work thread.
     */
    void savesAsk(String title, String text, final Runnable again, final Runnable go) {
        a.main.post(() -> {
            if (!Ui.alive(a) || a.game.ending()) return;
            if (a.launch != null) a.launch.asking();
            Ui.dialog(a, title)
                    .setMessage(text)
                    .setDisc(Dlg.DISC_WARN)
                    .setPositiveButton("Try again", (d, w) -> { if (!a.game.ending()) a.work.post(again); })
                    .setNeutralButton("Start anyway", (d, w) -> {
                        if (a.game.ending()) return;
                        DebugLog.add(a, DebugLog.EVENT, "Native stream: started anyway (" + title + ")");
                        a.work.post(go);
                    })
                    .setNegativeButton("Back", (d, w) -> a.leave())
                    .setOnCancelListener(d -> a.leave())
                    .setPrimaryFirst(true)
                    .show();
        });
    }

    /**
     * RomM refused to make the save's own memory card the one it restores. Asked before anything is claimed, so no
     * console is held while this is up. Start anyway goes on (work thread) as before; Sign in again leaves first.
     */
    private void cardRefused(final Runnable go) {
        a.main.post(() -> {
            if (!Ui.alive(a) || a.game.ending()) return;
            if (a.launch != null) a.launch.asking();
            Ui.dialog(a, "Sign in again to use this save")
                    .setMessage("RomM didn't let your sign-in here set the memory card that goes with this save. The game "
                            + "would start with a newer card and may freeze when it saves.")
                    .setDisc(Dlg.DISC_WARN)
                    .setPositiveButton("Sign in again", (d, w) -> {
                        Dlg q = Party.askFirst(a, "Signing in again", "sign in", () -> {
                            a.leave(); // nothing claimed yet: nothing to free
                            a.startActivity(new Intent(a, SignInActivity.class).putExtra(SignInActivity.EXTRA_BACK, "Not now"));
                        });
                        // stayed in the party: this question again (once left, cardRefused does nothing)
                        if (q != null) q.setOnDismissListener(x -> cardRefused(go));
                    })
                    .setNeutralButton("Start anyway", (d, w) -> {
                        if (a.game.ending()) return;
                        a.cardAnyway = true;
                        DebugLog.add(a, DebugLog.EVENT, "Native stream: started anyway with the memory card RomM restores");
                        a.work.post(go);
                    })
                    .setNegativeButton("Back", (d, w) -> a.leave())
                    .setOnCancelListener(d -> a.leave())
                    .setPrimaryFirst(true)
                    .show();
        });
    }

    /**
     * Under the start's steps once one has run long (Launch.LONG_WAIT, LAST_WAIT). Only what the app knows: it is still waiting
     * for the server, and the consoles whose starts are known to be long (the seats' Switch, Wii U, PS2 and PS3
     * emulators) say so. Never a cause it can't see.
     */
    private String longWaitText() {
        String slug = a.session == null || a.session.platform == null ? "" : a.session.platform;
        boolean slow = slug.equals("switch") || slug.equals("wiiu") || slug.equals("ps2") || slug.equals("ps3");
        String games = a.platformName.isEmpty() ? "Games on this console" : a.platformName + " games";
        return "Still waiting for " + a.serverName + ". "
                + (slow ? games + " can take a minute or more to start." : "Some games take longer to start.");
    }

    void claim(final Integer stateId, Integer pickedSave, String cardImport) {
        if (a.game.ending()) return; // Back in the first seconds: the console is never asked for
        a.step(0, null);
        a.openToOthers = a.getIntent().getBooleanExtra(StreamActivity.EXTRA_OPEN, false)
                || (a.store.playWithOthers() && !a.getIntent().getBooleanExtra(StreamActivity.EXTRA_CLOSED, false));
        // only where RomM lets a game boot from a chosen save: elsewhere (GameCube) it refuses save_id with a 400
        if (stateId != null && pickedSave == null && a.session.savePicker) {
            // (the start screen read them a moment ago; a read that fails only now is asked about just the same)
            org.json.JSONArray saves = savesAnyway ? a.session.savesList() : a.session.savesRead();
            if (saves == null) {
                DebugLog.add(a, DebugLog.ERROR, "Native stream: the in-game saves couldn't be read, asked before starting from state " + stateId);
                savesUnread(() -> claim(stateId, null, cardImport), () -> claim(stateId, null, cardImport));
                return;
            }
            pickedSave = pairedSave(stateId, saves);
            if (pickedSave != null) DebugLog.add(a, DebugLog.EVENT, "Native stream: state " + stateId + " starts with the in-game save " + pickedSave + " from the same quit");
        }
        int card = stateId != null && pickedSave == null && !a.session.savePicker && !a.cardAnyway ? cardForState(stateId) : CARD_OK;
        // asked before the claim: no console held meanwhile
        if (card == CARD_REFUSED) { cardRefused(() -> claim(stateId, null, cardImport)); return; }
        if (card == CARD_FAILED) { cardFailed(() -> claim(stateId, null, cardImport), () -> claim(stateId, null, cardImport)); return; }
        final Integer saveId = pickedSave;
        if (a.game.ending()) return; // (Back while the memory card was being made ready)
        settle(); // a game this app just ended on this console: until its seat has let it go
        if (a.game.ending()) return;
        // a multi-disc game: the disc picked for this start, or the disc this save state was made on
        a.session.startDisc = stateId == null ? a.pickedDisc : a.discOfState(stateId);
        // from here the app waits on the server (not before: a question above waits on the player)
        final String longWait = longWaitText();
        a.main.post(() -> { if (a.launch != null) a.launch.longWait(longWait); });
        RommApi.Reply first;
        do {
            first = a.session.claim(stateId, saveId, cardImport, a.openToOthers);
            if (ClaimAnswer.withoutDisc(first.code, a.session.startDisc, first.body)) {
                // "File is not a disc of this ROM": the game's files changed since the disc was picked or remembered
                DebugLog.add(a, DebugLog.EVENT, "Native stream: RomM refused disc file " + a.session.startDisc + ", starting without one");
                a.session.startDisc = 0;
                first = a.session.claim(stateId, saveId, cardImport, a.openToOthers);
            }
            if (ClaimAnswer.withoutSave(first.code, saveId != null, stateId != null)) {
                // "This emulator always restores the newest save": start from the state alone, as before 0.24.4
                DebugLog.add(a, DebugLog.EVENT, "Native stream: RomM refused the in-game save with the state (" + first.code + "), starting from the state alone");
                first = a.session.claim(stateId, null, cardImport, a.openToOthers);
            }
        } while (first.code == 409 && waitFreeing(first)); // the console still letting a game go: claimed again
        final RommApi.Reply r = first;
        final int answer = ClaimAnswer.of(r);
        if (answer == ClaimAnswer.BUSY) {
            if (a.game.ending()) return; // Back while it waited: nothing was claimed
            JSONObject b = r.json();
            JSONObject d = b.optJSONObject("detail") != null ? b.optJSONObject("detail") : b;
            String other = StreamActivity.str(d, "rom_name"), heldAt = StreamActivity.str(d, "claimed_at"), why = StreamActivity.str(d, "message");
            final boolean draining = d.optBoolean("draining");
            // (said once: while waiting for a free spot the same answer comes every few seconds)
            if (!a.game.waitingForSpot()) DebugLog.add(a, DebugLog.EVENT, "Native stream: console busy (409): " + why + (other.isEmpty() ? "" : " (" + other + ")"));
            int busy = ClaimAnswer.busy(draining, heldAt, why, !draining && !heldAt.isEmpty() && Lockout.isEnding(heldAt));
            // only a game RomM's status calls ours is offered back (never another player's, admin or not).
            // (Known limit: your own game of another console holding the only free seat isn't recognised.)
            if (busy == ClaimAnswer.ASK_WHOSE) busy = ClaimAnswer.busyHeldBy(a.session.ownSession(a.session.platform, heldAt).state);
            if (busy == ClaimAnswer.STILL_SAVING) { a.ownGame.stillSaving(); return; } // a game of ours being saved and quit right now: not one to offer back
            if (busy == ClaimAnswer.OFFER_BACK) {
                JSONObject note = a.noteWho == null || a.noteWho.isEmpty() ? null : a.store.streamClaim(a.serverId(), a.noteWho);
                a.ownGame.showRunningSoon(a.ownGame.running(heldAt, other, note));
                return;
            }
            if (busy == ClaimAnswer.STILL_STARTING) { a.ownGame.stillStarting(); return; } // ours, its room not ready yet (or two of our claims at once)
            // someone else's game holds every console that runs this one: the game the 409 names, and who RomM's
            // activity says plays it (never someone hidden), with the console's other streamed games; nothing more
            // when the 409 names none or the console is only letting its last game go.
            // (no memory-card answer carried along: the spot that frees up may hold another card, asked about then.
            // Each look is a claim of its own: its own wait for a console that is still letting a game go)
            String held = "";
            if (!draining && !other.isEmpty()) { // (asked on each look too: the choices come back when a wait stops)
                try { held = ClaimAnswer.holders(other, a.romJson == null ? "" : StreamActivity.str(a.romJson, "platform_slug"), Presence.everyone(a.apiOrigin)); }
                catch (Exception e) { held = ClaimAnswer.holders(other, "", null); } // (RomM's activity not read: the game alone)
            }
            final String holders = held;
            final Runnable again = () -> { freeingSince = 0; claim(stateId, saveId, null); };
            a.main.post(() -> a.spots.none(draining, holders, again));
            return;
        }
        if (answer == ClaimAnswer.MEMORY_CARD) { // RomM found a memory card on the console: keep it or start with a fresh one
            a.main.post(() -> {
                if (!Ui.alive(a) || a.game.ending() || a.spots.stopped()) return; // (the waiting was stopped while this look was out: nothing was claimed, nothing is asked)
                a.launch.asking();
                Ui.dialog(a, "A memory card is already in this console")
                        .setMessage("It belongs to an earlier session of another game. Import it into your library, "
                                + "or erase it and start with yours.")
                        .setDisc(Dlg.DISC_WARN)
                        .setPositiveButton("Import it", (d, w) -> { a.launch.step(0, null); a.work.post(() -> claim(stateId, saveId, "adopt")); })
                        .setNeutralButton("Erase it", (d, w) -> { a.launch.step(0, null); a.work.post(() -> claim(stateId, saveId, "discard")); })
                        .setDanger(android.content.DialogInterface.BUTTON_NEUTRAL)
                        .setNegativeButton("Back", (d, w) -> a.leave())
                        .setOnCancelListener(d -> a.leave())
                        .setPrimaryFirst(true)
                        .show();
            });
            return;
        }
        if (answer == ClaimAnswer.CSRF) { // refused at RomM's CSRF check: no token went, and the website sign-in's CSRF cookie here
            // didn't do even after RommApi mended it and asked again once
            a.main.post(() -> a.fail("RomM didn't accept the start", "The sign-in on " + Device.here(a)
                    + " is incomplete. Sign in again (Settings › Server & sign-in), then try again."));
            return;
        }
        if (answer == ClaimAnswer.FORBIDDEN) { // signed in, but this account (or this sign-in's scopes) may not stream
            final String said = StreamActivity.shortBody(RommApi.str(r.json(), "detail", r.body)).replaceAll("[.\\s]+$", "");
            a.main.post(() -> a.fail("RomM didn't let you start this game", (said.isEmpty() ? "" : "RomM said \"" + said + "\". ")
                    + "Sign in again (Settings › Server & sign-in), or ask whoever runs your RomM."));
            return;
        }
        if (answer == ClaimAnswer.SIGNED_OUT) {
            a.main.post(() -> a.fail("Signed out of RomM", "Sign in again (Settings › Server & sign-in), then try again."));
            return;
        }
        if (answer == ClaimAnswer.NO_ANSWER) { a.main.post(a::unreachable); return; } // no answer at all: this device is offline, or the server is
        if (answer == ClaimAnswer.FAILED) {
            a.main.post(() -> a.fail("The game didn't start", "RomM couldn't start the game (" + r.code + " " + StreamActivity.shortBody(r.body) + ")."));
            return;
        }
        if (a.game.ending()) { a.endLateClaim(); return; } // Back while the claim was on its way: free the console as every claimed end does
        if (!a.spots.came()) return; // (the waiting was stopped while this look was on its way: given back)
        DebugLog.add(a, DebugLog.EVENT, "Native stream: claimed " + a.session.platform + " (" + a.session.label + ") for " + a.gameName
                + " in container " + a.session.container + " at " + a.session.claimedAt
                + (a.session.startDisc > 0 ? " on disc " + a.discNumber(a.session.startDisc) : "")
                + (freeingSince > 0 ? ", after " + (clock.now() - freeingSince) / 1000 + " s waiting for the console to free up" : "")
                + (a.session.configMissed.isEmpty() ? "" : "; " + a.session.configMissed + ": its autosave slot, live states and disc swap are the defaults"));
        // the game is on that disc from now on; any start that names no disc puts it back on its first
        if (a.session.startDisc > 0) a.currentDisc = Math.max(1, a.discNumber(a.session.startDisc));
        if (a.session.startDisc == 0) a.store.setStreamDisc(a.serverId(), a.noteWho, a.romId, 0, 0);
        else if (stateId == null) a.store.setStreamDisc(a.serverId(), a.noteWho, a.romId, a.session.startDisc, StreamScreens.isoTime(a.session.claimedAt));
        RoomLink.keep(null); // a game of this run: its phones scan this run's number
        a.keptMarks = null;
        a.writeNote(a.currentDisc); // until it ends cleanly: a note still here later means the app closed during it
        a.step(1, "Usually about 20 seconds");
        long until = clock.now() + 120_000;
        // the claim goes stale without heartbeats (status doesn't count): one every 15 s while the room starts too.
        // Its answer is not read here (it may not say "active" yet); the status below decides.
        long nextBeat = clock.now() + 15_000;
        boolean beatFailLogged = false;
        int lastCode = -1, refusedInARow = 0; // (review L2: a refused or unanswered status waited the full 2 minutes)
        while (!a.game.ending() && clock.now() < until) {
            if (clock.now() >= nextBeat) {
                nextBeat += 15_000;
                if (a.session.heartbeat() == null && !beatFailLogged) {
                    beatFailLogged = true;
                    DebugLog.add(a, DebugLog.NETWORK, "Native stream: a heartbeat while " + a.gameName + " starts failed (no answer or refused)");
                }
                if (a.game.ending()) break;
            }
            RommApi.Reply sr = a.session.statusReply();
            lastCode = sr.code;
            refusedInARow = StreamSession.refused(sr.code) ? refusedInARow + 1 : 0;
            if (refusedInARow >= 4) { // refused for 2 s: the sign-in, not a slow start (the console is given back unsaved)
                a.main.post(() -> a.giveUp("The game didn't start", "RomM no longer accepts " + Device.here(a) + "'s sign-in. Sign in again, then start the game."));
                return;
            }
            JSONObject s = sr.ok() ? sr.json() : null; // no answer or a server error: keep waiting
            String host = s == null ? "" : StreamActivity.str(s, "host"); // JSON null while the room is still starting
            String t = StreamSession.token(host);
            int now = ClaimAnswer.starting(sr.code, s != null, t != null, s == null ? "" : StreamActivity.str(s, "status"),
                    s != null && s.has("termination") && !s.isNull("termination"));
            if (now == ClaimAnswer.GAVE_UP) { // no game of ours with this claim any more (404), or "ended": it's over
                String how = sr.code == 404 ? "404" : "ended";
                if (!claimOnceMore(how, stateId, saveId, cardImport)) notStarted(how);
                return;
            }
            if (now == ClaimAnswer.READY) { a.token = t; a.station = StreamSession.station(host); break; }
            if (now == ClaimAnswer.STOPPED) {
                a.main.post(() -> a.fail("The game didn't start", StreamActivity.endedText(s.optJSONObject("termination"),
                        "The server stopped the game before it started.")));
                return;
            }
            if (s != null) a.step(1, ClaimAnswer.startingNote(StreamActivity.str(s, "extraction_phase")));
            try { clock.sleep(500); } catch (InterruptedException e) { return; }
        }
        if (a.game.ending()) return;
        // the console is given back too (no game ran: nothing to save): left claimed, nobody could use it while this
        // page stayed open, and Try again only met "your game is still starting"
        final String late = notInTimeWords(lastCode);
        if (a.token == null) { a.main.post(() -> a.giveUp("The game didn't start", late)); return; }
        a.work.postDelayed(a.heartbeat, 15_000);
        a.work.post(a.party::loadRoomContext);
        a.step(2, null);
        // nobody can be in a game just started before the room lists them (CodecChoice); a game reopened to let
        // someone in, or to seat again those it dropped, is not a game played alone
        a.freshStart = !a.getIntent().hasExtra(StreamActivity.EXTRA_LET_IN) && !a.getIntent().getBooleanExtra(StreamActivity.EXTRA_RESEAT, false);
        a.main.post(a::connect);
    }


    /** Why a claimed game didn't start in 2 minutes, by RomM's last answer to its status (review L2). Plain logic. */
    static String notInTimeWords(int lastCode) {
        if (lastCode == 0) return "Your server stopped answering while the game was starting. Try again once it answers.";
        if (lastCode >= 500) return "Your server had a problem while the game was starting (" + lastCode + "). Try again in a moment.";
        return "The game didn't start in time.";
    }
    /** This screen has waited for the console's last game to close (once per screen). Work thread. */
    private boolean settled;

    /**
     * This app ended a game on this console under 30 s ago (save and quit, a release, Try again, Others can join):
     * RomM answered that end before its seat had quite let the game go. So before the claim, RomM's status for that
     * game is asked once a second, up to 20 s, until it calls it over, then 2 s more for the seat. "Closing <game>"
     * beside the first step meanwhile. Nothing is claimed while it waits; Back leaves at once. Work thread.
     */
    private void settle() {
        if (settled) return;
        settled = true;
        Lockout.Over last = Lockout.recent(a.session.platform, clock.now(), 30_000);
        if (last == null) return;
        a.stepWaits(0, "Closing " + (last.name.isEmpty() ? "your last game" : last.name));
        long t0 = clock.now();
        boolean over = false;
        while (!a.game.ending() && clock.now() - t0 < 20_000) {
            if (a.session.ownSession(last.platform, last.claimedAt).state == Lockout.ENDED) { over = true; break; }
            try { clock.sleep(1000); } catch (InterruptedException e) { return; }
        }
        if (a.game.ending()) return;
        DebugLog.add(a, over ? DebugLog.EVENT : DebugLog.ERROR, "Native stream: " + (last.name.isEmpty() ? "the last game" : last.name)
                + " (claimed " + last.claimedAt + ") " + (over ? "was over on the server after " : "still wasn't over on the server after ")
                + (clock.now() - t0) / 1000 + " s; claiming in 2 s");
        try { clock.sleep(2000); } catch (InterruptedException e) { return; }
        a.step(0, "");
    }

    /** This screen already claimed once more after RomM gave up on a launch (Lockout.claimOnceMore). Work thread. */
    private boolean claimedOnceMore;

    /**
     * RomM gave up on the launch (how: "ended" or "404") within a minute of this app ending a game on this console:
     * the seat was likely still closing that one. RomM has let the console go already, so this holds nothing: after
     * 5 s the game is claimed once more, the steps staying up. False: answer it as before (notStarted). Work thread.
     */
    private boolean claimOnceMore(String how, Integer stateId, Integer saveId, String cardImport) {
        Lockout.Over last = Lockout.recent(a.session.platform, clock.now(), Lockout.ABORT_AFTER_END_MS);
        if (a.game.ending() || !Lockout.claimOnceMore(claimedOnceMore, last, false)) return false;
        JSONObject rom = a.session.rom(); // RomM may have noticed the file is gone by now: then that is the answer
        if (!Lockout.claimOnceMore(claimedOnceMore, last, rom != null && rom.optBoolean("missing_from_fs"))) return false;
        claimedOnceMore = true;
        DebugLog.add(a, DebugLog.EVENT, "Native stream: RomM gave up on starting " + a.gameName + " (session " + how + ") "
                + (clock.now() - last.at) / 1000 + " s after " + (last.name.isEmpty() ? "the last game" : last.name)
                + " ended on " + a.session.platform + ": claiming once more in 5 s");
        a.clearNote(a.session.claimedAt); // RomM ended that claim: nothing of it is left to end
        a.session.claimedAt = null;
        a.session.container = null;
        a.step(1, "Trying once more");
        try { clock.sleep(5000); } catch (InterruptedException e) { return true; }
        freeingSince = 0; // a new claim: its own 45 s to wait out the console letting the aborted launch go
        if (!a.game.ending()) claim(stateId, saveId, cardImport);
        return true;
    }

    /** When this claim first found the console still letting a game go (0: it didn't; a claim once more starts again). Work thread. */
    private long freeingSince;

    /**
     * A 409 that only says the console is still letting a game go (Lockout.transitional: RomM says its seat is
     * draining, or the game it names is one this run just ended, or one of yours RomM's status already calls over):
     * says so beside the first step, waits 3 s and has the claim made again, for up to 45 s; then the 409 is
     * answered as before. A 409 claims nothing, so the wait holds nothing, and Back leaves at once. True: claim
     * again. Work thread.
     */
    private boolean waitFreeing(RommApi.Reply r) {
        JSONObject b = r.json();
        JSONObject d = b.optJSONObject("detail") != null ? b.optJSONObject("detail") : b;
        String heldAt = StreamActivity.str(d, "claimed_at");
        boolean draining = d.optBoolean("draining");
        // (a game of ours still being saved and quit is the claim's own case: "still saving")
        if (a.game.ending() || !draining && !heldAt.isEmpty() && Lockout.isEnding(heldAt)) return false;
        int own = draining || heldAt.isEmpty() ? Lockout.NO_ANSWER : a.session.ownSession(a.session.platform, heldAt).state;
        long now = clock.now();
        boolean freeing = Lockout.transitional(draining, heldAt, own, StreamActivity.str(d, "message").startsWith("You already have"),
                Lockout.endedRecently(heldAt, now, Lockout.KEPT_MS));
        if (!freeing) {
            if (freeingSince > 0) DebugLog.add(a, DebugLog.EVENT, "Native stream: after " + (now - freeingSince) / 1000
                    + " s the console is held by a game still running (409: " + StreamActivity.str(d, "message") + ")");
            return false;
        }
        if (freeingSince == 0) {
            freeingSince = now;
            DebugLog.add(a, DebugLog.EVENT, "Native stream: the console is still letting "
                    + (draining ? "its last game go (409, draining)" : "your game claimed at " + heldAt + " go (409: " + StreamActivity.str(d, "message") + ")")
                    + "; claiming again every 3 s for up to 45 s");
        } else if (now - freeingSince >= 45_000) {
            DebugLog.add(a, DebugLog.ERROR, "Native stream: the console still wasn't free after 45 s");
            return false;
        }
        a.stepWaits(0, "Waiting for the console to free up");
        try { clock.sleep(3000); } catch (InterruptedException e) { return false; }
        return !a.game.ending();
    }

    /**
     * RomM gave up on the launch and let the console go (status "ended", or a 404: no game of ours with this claim).
     * Its reason only goes out on the socket: e.g. the seat refused a file missing from the library folder, or the
     * stream server still ran an earlier game that never shut down. Work thread.
     */
    private void notStarted(String how) {
        JSONObject again = a.session.rom(); // RomM may have noticed the file is gone by now
        boolean missing = again != null && again.optBoolean("missing_from_fs");
        DebugLog.add(a, DebugLog.ERROR, "Native stream: RomM couldn't start " + a.gameName + " on " + a.session.platform
                + " (session " + how + " before the game ran" + (missing ? "; its file is missing from the library" : "") + ")");
        a.main.post(() -> {
            if (missing) a.fail("The game file is missing", missingText());
            else a.fail("The game didn't start", "The server couldn't start " + a.gameName + " on the "
                    + (a.platformName.isEmpty() ? "console" : a.platformName) + ". Its file may be missing from the library, "
                    + "or the console is still busy. Try again in a moment.");
        });
    }

    String missingText() {
        return a.gameName + " is listed on " + a.serverName + ", but its file isn't in the library folder any more. "
                + "Put the file back, or rescan the library in RomM.";
    }
}
