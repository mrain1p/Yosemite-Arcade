package com.yosemite.arcade;

import android.content.Intent;

import org.json.JSONObject;

/**
 * Other Yosemite Arcade devices on the server during a game (the hangout), one per StreamActivity: what they send
 * here ("can I join?", a message, an answer, an invite, a game that ended or moved), letting someone in, and opening
 * or closing a running game to others (RomM decides that at the start, so it is a save and a restart). An ask that
 * comes while a phone's player is away is answered from Android's notification (Notify.askToJoin, StreamAway).
 * Main thread unless said.
 */
final class StreamHangout {
    private StreamActivity a; // (not final: a listener below is made before the constructor sets this, and reads it only when it runs)

    StreamHangout(StreamActivity a) { this.a = a; }

    /** Allow, in front again: the same as the menu's "Let them in" (a closed game saves and opens to others). */
    void allowFromNotification(String name) {
        if (!a.phase().inGame() || !Ui.alive(a)) return;
        String asked = asked(name);
        if (asked == null) return; // answered meanwhile (the menu, Not now) or no longer waiting
        DebugLog.add(a, DebugLog.EVENT, "Allow from a notification: " + asked);
        letIn(asked);
    }

    /** The name a "can I join?" waits under, as it was asked (the last one that matches, any case); null when none. */
    private String asked(String name) {
        String asked = null;
        for (String n : a.asking) if (n.equalsIgnoreCase(name)) asked = n;
        return asked;
    }

    /** Not now on that notification (NotifyReceiver): they hear so, and the game stops waiting on them. Main thread. */
    void notNow(String name) {
        String asked = asked(name);
        if (asked == null) return;
        a.asking.remove(asked);
        Notify.askDone(a, asked);
        answer(asked, false, "can't let you in right now");
        DebugLog.add(a, DebugLog.EVENT, "Not now from a notification: " + asked);
    }

    /** What an asker hears when the phone's player is away and Android can't ask them (notifications off). */
    static final String AWAY_ANSWER = "is away from their game. They'll see your ask when they're back.";

    final Hangout.Listener hang = (type, from, m) -> {
        // a phone's player stepped away: it waits for them (an ask to join becomes a notification with Allow / Not now)
        // (a game gone on to another of my devices lets go here too, or the end of the wait would end it there)
        if (a.away() && !"game-over".equals(type) && !"ask".equals(type) && !"game-moved".equals(type) && !"game-ended".equals(type)) return false;
        String who = from.isEmpty() ? "Someone" : Hangout.shown(from); // (a friend on another server: without the "@host")
        switch (type) {
            case "ask":
                // not ours to open (or another game: one of my other devices runs the one asked for): they hear "not
                // now", unless that other device is in the hangout to answer itself (Hangout.deliver)
                if (a.guest() || !a.phase().inGame() || m.optInt("rom_id") != a.romId) return false;
                if (a.opennessUnknown) { // gone back into a game another device started: its joining can't be changed here
                    answer(from, false, "can't open this game to others right now");
                    DebugLog.add(a, DebugLog.EVENT, who + " asks to join (started on another device)");
                    Overlays.person(a, a.root, who, who + " asks to join  ·  this game was started on another device, so it can't be opened to others from here");
                    return true;
                }
                if (!a.openToOthers && !a.session.liveStates) { // opening a running game = save state, quit, start from it: not on this console
                    answer(from, false, "can't open this game to others while it runs");
                    DebugLog.add(a, DebugLog.EVENT, who + " asks to join (this console can't open a running game)");
                    Overlays.person(a, a.root, who, who + " asks to join  ·  this console can't open a game that is already running. To let people in, start it with Others can join on.");
                    return true;
                }
                if (!a.asking.contains(from)) a.asking.add(from);
                DebugLog.add(a, DebugLog.EVENT, who + " asks to join");
                if (a.away()) { // (a phone, the game waiting for its player): Android's notification asks them
                    if (Notify.askToJoin(a, from, a.gameName, a.openToOthers, a.party.roomHasOthers())) return true;
                    // notifications are off for the app: nobody can be asked now. They hear so at once (never left
                    // waiting), and the ask stays: the game's card and menu offer it when the player is back, and a
                    // yes then lets them in by themselves (later: their ask still stands)
                    try {
                        Hangout.send("answer", new JSONObject().put("rom_id", a.romId).put("ok", false).put("later", true)
                                .put("text", AWAY_ANSWER), from);
                    } catch (Exception ignored) { }
                    DebugLog.add(a, DebugLog.EVENT, who + " asks to join: notifications are off, told they're seen on return");
                    return true;
                }
                // (an ask can reach an open game: the asker's list of joinable games lags behind its start)
                a.card("ASK TO JOIN", who, who + " asks to join", a.openToOthers ? "Others can join your game" : "Your game is closed to others",
                        "Open the game menu to let them in", 12_000);
                return true;
            case "msg":
                a.chat.lastFrom = from;
                a.chat.lastText = m.optString("text");
                a.chat.talk.add(new String[]{from, a.chat.lastText});
                a.menu.unread = true;
                a.menu.unreadFrom = true;
                if (a.notes != null) a.notes.message(who, a.chat.lastText); // (a phone: the strip; the bar's chat answers)
                else PlayingWatch.gameCard(a, "MESSAGE", who, who, Messages.shown(a.chat.lastText), "Open the game menu to reply",
                        10_000 + 50L * Math.max(0, a.chat.lastText.length() - 60)); // (long enough to read it all)
                if (a.panel != null && a.panel.top() == null) { // the menu is open: the Party tab shows it, or gets a dot
                    if (a.menu.menuTab == 1) { a.menu.fillMenu(a.panel); a.panel.ready(); } else a.panel.dot(true);
                }
                return true;
            case "answer":
                Overlays.person(a, a.root, who, who + (m.optBoolean("ok") ? " said yes" : " " + m.optString("text", "can't let you in right now")));
                return true;
            case "invite":
                a.card("INVITE", who, who + " invites you to play", m.optString("rom_name", "A game"), "It waits for you after this game", 10_000);
                return false; // the card comes up again on the next of our screens
            case "friend-invite": // (from a friend on another server, by its link)
                a.card("INVITE  ·  OTHER SERVER", who, who + " invites you to play",
                        m.optString("rom_name", "A game"), "It waits for you after this game", 10_000);
                return false;
            case "party-invite":
                a.card("PARTY", who, who + " invites you to a party", "", "It waits for you after this game", 10_000);
                return false;
            case "game-over": return a.gameOver.hostSaysOver(from, m); // the host of the game we joined ended it
            case "game-moved": return a.gameOver.moved(from, m); // I went back into this game on another of my devices
            case "game-ended": return a.gameOver.savedOnAnother(from, m); // I saved and quit it on another of my devices
            default:
                return false;
        }
    };
    void answer(String to, boolean ok, String text) {
        try {
            JSONObject b = new JSONObject().put("rom_id", a.romId).put("ok", ok);
            if (text != null) b.put("text", text);
            Hangout.send("answer", b, to);
        } catch (Exception ignored) { }
    }

    /** An invite to this game; auto: they asked, so their TV joins without asking them again. */
    private void inviteTo(java.util.List<String> names, boolean auto) {
        if (names.isEmpty()) return;
        try {
            JSONObject b = new JSONObject().put("rom_id", a.romId).put("rom_name", a.gameName).put("platform", a.session.platform)
                    .put("container", a.session.container).put("host", Hangout.me()).put("auto", auto);
            Hangout.send("invite", b, names);
        } catch (Exception ignored) { }
    }

    /** Someone asked to join: open the game to others if it isn't yet (a quick save and restart), then let them in. */
    void letIn(String name) {
        a.asking.remove(name);
        Notify.askDone(a, name); // (a phone: its "can I join?" notification goes)
        if (a.opennessUnknown) {
            answer(name, false, "can't open this game to others right now");
            Overlays.notice(a, a.root, "Started on another device: Others can join can't be changed here");
            return;
        }
        if (!a.openToOthers && !a.session.liveStates) { // (see the "ask" handler: it would start the game from boot)
            answer(name, false, "can't open this game to others while it runs");
            Overlays.notice(a, a.root, "This console can't reopen a running game. Start it with Others can join on.");
            return;
        }
        DebugLog.add(a, DebugLog.EVENT, "Letting " + name + " in");
        answer(name, true, null);
        if (a.openToOthers) {
            a.menu.closeMenu();
            inviteTo(java.util.Collections.singletonList(name), true);
            Overlays.notice(a, a.root, "Letting " + name + " in…");
            return;
        }
        java.util.ArrayList<String> in = new java.util.ArrayList<>(a.asking);
        in.add(0, name);
        a.asking.clear();
        a.getIntent().putStringArrayListExtra(StreamActivity.EXTRA_LET_IN, in);
        reopenForOthers();
    }

    /** The game is up (the loading screen just went away). */
    void gameRuns() {
        if (a.guest()) return;
        if (a.partyGame && Party.hosting) Party.started(a.romId, a.gameName, a.session.platform, a.session.container);
        java.util.ArrayList<String> waitingIn = a.getIntent().getStringArrayListExtra(StreamActivity.EXTRA_LET_IN);
        if (waitingIn != null && a.openToOthers) {
            a.getIntent().removeExtra(StreamActivity.EXTRA_LET_IN); // once
            inviteTo(waitingIn, true);
            Overlays.notice(a, a.root, "Letting " + android.text.TextUtils.join(", ", waitingIn) + " in…");
        }
        if (a.getIntent().getBooleanExtra(StreamActivity.EXTRA_RESEAT, false)) { // phones that played from the old code scan the new one
            a.getIntent().removeExtra(StreamActivity.EXTRA_RESEAT); // once
            if (a.inFront && a.panel == null) { a.menu.openMenu(); a.party.showInvites(); }
        }
    }

    /**
     * RomM decides "others can join" when a game starts and can't change it afterwards. So opening a running game
     * to others is: quick save, end, and the same game again from that save with joining on. A few seconds.
     */
    void reopenForOthers() { restartJoinable(true); }

    /**
     * Others can join, Open or Closed, on a running game: RomM decides it at the claim, so save, quit and start
     * again from that save with joining on (open) or off (closed: the people who joined drop out).
     */
    void restartJoinable(final boolean open) {
        if (a.game.ending() || a.guest() || a.session.claimedAt == null || !a.session.liveStates) return;
        a.menu.closeMenu();
        a.game.end(a.phase());
        a.stats.summary(open ? "Reopening for others, saved" : "Closing to others, saved");
        if (!open && a.openToOthers) { // the people who joined leave at once (else they retry a while)
            try { Hangout.sendEach("game-over", new JSONObject().put("rom_id", a.romId)); } catch (Exception ignored) { }
        }
        // everyone seated through the stream room (phones on the server's page, links) loses that seat with this
        // session: they hear why, and the new code is on screen once the game is back (EXTRA_RESEAT)
        boolean dropsRoom = open && a.party.roomHasOthers();
        if (dropsRoom && a.party.room != null) {
            a.party.room.chat("The game restarts to let someone in: scan its code again in a few seconds.");
            // a guest TV in the room hears it is a restart, not the end (no "<host> ended the game" card)
            try { a.party.room.sayEnding(a.gameOver.word().put("restart", true)); } catch (Exception ignored) { }
        }
        a.teardown(false); // (the game starts again in this screen: its decoders are let go first)
        // said on the screen until the game is back (the save can take a while: a toast went and left a dead screen)
        Overlays.notice(a, a.root, open ? "Saving, then opening your game to others. It starts again by itself…"
                : "Saving, then closing your game to others. It starts again by itself…", 180_000);
        final StreamSession s = a.session;
        final String at = s.claimedAt;
        Lockout.ending(at, s.platform);
        new Thread(() -> {
            final StreamSession.End e = a.endOnServer(s, true);
            final boolean saved = e.saved;
            // "start from the newest save" is read from RomM's list at the next start: wait until the state just made
            // is on it, or the game would quietly start from the one before (review 2026-12-26, 4)
            if (StreamSession.waitsForTheList(saved, e.byList, e.noStates, e.before) && !s.listedSince(e.before))
                DebugLog.add(a.getApplicationContext(), DebugLog.EVENT, "Reopen: RomM saved, but the new state isn't on its list after 5 s; starting from what it lists");
            final String notSaved = StreamSession.notSaved(true, e);
            a.main.post(() -> {
                // this game only: the setting for future games (Settings > Streaming) stays as it is
                // start from that save: whatever the first launch was told to start from no longer applies
                Intent again = new Intent(a.getIntent()).putExtra(StreamActivity.EXTRA_NEWEST, saved).putExtra(StreamActivity.EXTRA_OPEN, open).putExtra(StreamActivity.EXTRA_CLOSED, !open).putExtra(StreamActivity.EXTRA_SAME_GAME, true);
                again.removeExtra(StreamActivity.EXTRA_STATE);
                again.removeExtra(StreamActivity.EXTRA_SAVE);
                again.removeExtra(StreamActivity.EXTRA_FRESH);
                again.removeExtra(StreamActivity.EXTRA_PICK);
                if (saved) again.removeExtra(StreamActivity.EXTRA_DISC); // (not saved: it starts over, on the disc that was picked)
                if (!open) again.removeExtra(StreamActivity.EXTRA_LET_IN);
                if (dropsRoom) again.putExtra(StreamActivity.EXTRA_RESEAT, true); else again.removeExtra(StreamActivity.EXTRA_RESEAT);
                if (!Ui.alive(a) || a.stopped) { a.finish(); return; } // they left meanwhile (Home): saved, and it stays quit
                if (notSaved != null) {
                    // not saved: starting again would quietly begin from an older save. Say so and leave the choice
                    // of where to start to the player, on the game's page.
                    Toasts.show(a.getApplicationContext(), notSaved + " Your latest progress may not be stored. The game was not started again.", Toasts.WARN, 6000);
                    a.finish();
                    return;
                }
                a.restarting = true;
                a.finish();
                a.startActivity(again);
            });
        }, "arcade-stream-reopen").start();
    }
}
