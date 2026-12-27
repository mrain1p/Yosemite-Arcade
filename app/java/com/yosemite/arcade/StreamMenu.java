package com.yosemite.arcade;

import android.widget.TextView;

import org.json.JSONObject;

/**
 * The game menu on the game screen, one per StreamActivity: the sidebar over the running game (a sheet in the
 * controller's place on a phone held upright) with its two tabs, Game and Party, and what their rows do: save states,
 * discs, the emulator's own menu, who may join, the party's next game, leaving. The menu itself is a PlayMenu
 * (StreamActivity.panel); its settings panels are StreamMenuPanels. Main thread unless said.
 */
final class StreamMenu {
    private final StreamActivity a;

    StreamMenu(StreamActivity a) { this.a = a; }

    /**
     * The game menu (boards GameMenu, GameMenuGuest): a sidebar over the game with only what this game's emulator
     * supports (RomM's stream config and the stream server's session context), and panels beside it (MenuSound,
     * MenuPlayers, MenuLinks). The game keeps running: RomM has no pause.
     */
    void openMenu() {
        if (a.panel != null) { closeMenu(); return; }
        if (a.game.ending()) return; // saving to reopen the game, or quitting: nothing in the menu applies any more
        showMenu();
    }

    /**
     * Home on a touch controller (this device's own, a phone on this TV's page, a phone that scanned this TV's code):
     * the game menu opens, or closes when it is open. Home never reaches the game. Main thread.
     */
    void homePressed() {
        if (!a.game.ran() || a.game.ending() || !a.inFront) return; // loading, quitting, or another of our screens is over the game
        DebugLog.add(a, DebugLog.EVENT, "Game menu: Home on a touch controller");
        openMenu();
    }

    private void showMenu() {
        if (a.panel != null || a.game.ending()) return;
        a.stopProbe("a menu opened");
        a.savePicture.take(); // what the player saw before the menu: the picture for a Save and quit or Quit without saving
        StreamInput held = a.input;
        if (held != null) held.releaseRemote(); // the menu takes the remote's key-ups from here
        final PlayMenu m = newMenu();
        a.panel = m;
        a.statsShown();
        final boolean host = !a.guest();
        // a message or someone asking to join is why the menu was opened: start on the Party tab, on the answer
        // (a chat line only when it is recent: an old one leaves the dot, not the opening tab)
        boolean fresh = unreadFrom || System.currentTimeMillis() - a.chat.chatAt < 120_000;
        menuTab = unread && fresh || host && !a.asking.isEmpty() ? 1 : 0;
        a.pads.setSuspended(true);
        fillMenu(m);
        m.show(a.root);
        a.placing.placePicture();
    }

    /** A game menu for the way the screen is held now (upright on a phone or tablet: the sheet), its closing wired. */
    private PlayMenu newMenu() {
        final PlayMenu m = new PlayMenu(a);
        m.compact();
        // a phone or tablet held upright: the menu is a sheet in the controller's place, the picture above it
        if (Device.touch(a) && a.root.getHeight() > a.root.getWidth()) m.sheet(menuHeight());
        m.onClose = () -> { if (a.panel == m) a.panel = null; a.statsShown(); a.panels.rowsGone(); micRow = null; camRow = null; a.pads.setSuspended(false); a.root.requestFocus(); a.placing.placePicture(); };
        m.onSide = this::peopleChanged; // (back from Add player: a phone took the seat meanwhile)
        return m;
    }

    /**
     * The phone turned with the game menu open: the menu is made again for the new way up (the sheet, or the sidebar),
     * on the same tab, in place of the old one. The old one goes without its closing (onClose): the controllers stay
     * held back, no seat or press is let go, and the picture is placed once for the new menu. The game runs on.
     */
    void reopenMenuIfTurned() {
        PlayMenu old = a.panel;
        if (old == null || a.root == null || !old.isOpen() || old.sheet() == a.root.getHeight() > a.root.getWidth()) return; // done already
        reopenMenu();
    }

    void reopenMenu() {
        menuResized = false;
        PlayMenu old = a.panel;
        if (old == null || a.game.ending() || !Ui.alive(a)) return;
        old.onClose = null;
        old.close();
        PlayMenu m = newMenu();
        a.panel = m;
        fillMenu(m);
        m.show(a.root);
        DebugLog.add(a, DebugLog.EVENT, "Game menu: made again for the phone turned " + (m.sheet() ? "upright" : "sideways"));
        a.placing.placePicture();
    }

    /**
     * Upright: the game menu sheet's height in px (GameLayout.menuHeight): the controller's room, shown or hidden; on
     * a tablet up to half the screen, out of the empty room under the picture as it stands. The picture at the top
     * never moves. With the controller up its bar stays, on top of the sheet: the sheet leaves it its room.
     */
    private int menuHeight() {
        return GameLayout.menuHeight(a.placing.layoutIn(a.root.getWidth(), a.root.getHeight()));
    }

    int menuTab;       // the game menu's open tab: 0 Game, 1 Party
    boolean unread;    // a message came in that the Party tab hasn't shown yet
    PlayMenu.Row micRow; // the Party tab's microphone switch (Y flips it)
    PlayMenu.Row camRow; // the Party tab's camera switch

    /** LB / RB, or OK on a tab. */
    void menuTab(int tab, boolean onTab) {
        PlayMenu m = a.panel;
        if (m == null || m.top() != null || tab == menuTab || tab < 0 || tab > 1) return;
        menuTab = tab;
        fillMenu(m);
        if (onTab) m.focusTab(); else m.ready();
    }

    /** The sidebar for the open tab. Game: this game and its picture. Party: who is here, talking, the party. */
    void fillMenu(final PlayMenu m) {
        final boolean host = !a.guest();
        String other = a.getIntent().getStringExtra(StreamActivity.EXTRA_JOIN_HOST);
        if (other == null || other.isEmpty()) other = a.inviteHost;
        // (no name: neutral, as the host may be anyone on this server; "friend" is for other servers)
        final String whose = other == null || other.isEmpty() ? "the host" : other;
        final String owner = whose.equals("the host") ? "the host's" : whose + "'s";
        m.clear();
        a.panels.rowsGone();
        micRow = null;
        camRow = null;
        if (menuTab == 1) { unread = false; if (a.notes != null) a.notes.read(); } // (the tab shows the lines)
        m.tabs(new String[]{"Game", "Party"}, menuTab, unread, i -> menuTab(i, true));
        m.setCover(a.coverArt);
        if (menuTab == 1) { partyTab(m, host, owner); return; }

        // a short header: the game and two short lines (the cover and a row of faces took a fifth of the panel)
        long now = System.currentTimeMillis();
        String time = a.gameRunsAt <= 0 ? "Starting" : !host ? "you joined " + StreamScreens.duration(now - a.gameRunsAt) + " ago"
                : StreamScreens.duration(now - a.gameRunsAt) + StreamScreens.partOfDay(now);
        // the console and whose game on the first line, the time on the second (a long console name was cut off)
        m.header("", a.gameName.isEmpty() ? "Game menu" : a.gameName,
                StreamScreens.joinWords(BrowseUi.plainConsoleName(a.platformName), !host ? "in " + owner + " game" : null),
                time + (host && a.lastSavedAt > 0 ? " · saved " + StreamScreens.clock(a.lastSavedAt) : ""));

        m.resume(this::closeMenu);
        boolean states = a.game.ran() && a.session.liveStates && host;
        final org.json.JSONArray discs = a.discFiles();
        boolean emu = "retroarch".equalsIgnoreCase(a.session.emulator) && a.roomUserToken != null && host;
        // RomM's swap-disc only where it says so; a multi-disc RetroArch game without it (Amstrad, PlayStation) still
        // changes discs in RetroArch's own menu, so the row is there and opens it
        boolean disc = host && discs.length() > 1 && (a.session.discSwap || a.session.manualDiscSwap || emu);
        if (states || disc || emu) m.head("Game");
        if (states) {
            m.row(Icons.I.SAVE, "Save state", "RomM keeps it", a.session.maxSlots > 0, LibraryUi.ROW_PLAIN, () -> stateAction(true));
            m.row(Icons.I.LOAD, "Load save state", a.lastSavedAt > 0 ? StreamScreens.clock(a.lastSavedAt)
                            : a.startStateAt > 0 ? StreamActivity.lower(StreamScreens.when(a.startStateAt)) : null,
                    a.session.maxSlots > 0, LibraryUi.ROW_PLAIN, () -> stateAction(false));
        }
        if (disc) {
            if (a.session.discSwap) m.row(Icons.I.DISC, "Swap disc", "Disc " + Math.min(a.currentDisc, discs.length()) + " of " + discs.length(),
                    true, LibraryUi.ROW_PLAIN, () -> showDiscs(discs));
            else if (emu) m.row(Icons.I.DISC, "Swap disc", "in the emulator menu", true, LibraryUi.ROW_PLAIN,
                    () -> { if (a.emuMenuOpen) { closeMenu(); Overlays.notice(a, a.root, DISC_CONTROL); } else emulatorMenu(DISC_CONTROL); });
            else m.row(Icons.I.DISC, "Swap disc", "in the emulator", false, LibraryUi.ROW_PLAIN,
                    () -> Overlays.notice(a, a.root, "This emulator changes discs from its own menu"));
        }
        if (emu) {
            m.row(Icons.I.MENU, a.emuMenuOpen ? "Close emulator menu" : "Emulator menu", a.emuMenuOpen ? "open now" : "RetroArch",
                    false, LibraryUi.ROW_PLAIN, this::emulatorMenu);
        }

        a.panels.soundRow(m, !host);
        // a phone or tablet: the controller on the screen (hide or show it: its bar has no Hide upright; its comfort)
        if (a.touchPad != null) a.panels.controllerRow(m, a.touchPad);

        if (!host) {
            m.head("You are a guest");
            java.util.Set<Integer> seats = a.input == null ? new java.util.HashSet<>() : a.input.heldSlots();
            int seat = 0;
            for (int s : seats) if (seat == 0 || s < seat) seat = s;
            m.note("Saving, discs and opening to others are " + owner + ". "
                    + (seats.size() > 1 ? "Your controllers are " + RoomLink.playerWords(new java.util.ArrayList<>(new java.util.TreeSet<>(seats))) + "."
                    : seat > 0 ? "Your controller is player " + seat + "." : a.watch.watching() ? "You're watching. Take a seat on the Party tab."
                    : a.input != null && a.input.seats() == 0
                    ? "You're watching until " + whose + " gives you a seat."
                    : "You have a player seat." + (Device.tv(a) ? " " + a.nobodyWords() + "." : "")));
            m.whiteButton(Party.in() ? "Leave…" : "Leave " + owner + " game", a::leaveAsk);
            m.hints("OK", "Choose", "LB RB", "Game / Party", "Back", "Resume");
        } else {
            // in a party the host's quit takes everyone back to the party room: the button says so
            boolean room = a.partyGame && Party.in() && Party.hosting;
            if (room) m.bottomNote("Back to the party: saves, and everyone comes with you");
            else if (a.chat.roomTalk()) m.bottomNote("Quitting ends the game for everyone in it");
            m.whiteButton(room ? "Back to the party" : "Save and quit", a::saveAndQuit);
            m.quietDanger(room ? "Quit" : "Quit without saving", a::askQuit);
            m.hints("OK", "Choose", "LB RB", "Game / Party", "Back", "Resume");
        }
    }

    /**
     * The Party tab: the people side of a game in one place. Who holds which seat (the seats the stream really
     * gave), the last thing said with its answer, the party's next game, your mic, and who may join.
     */
    private void partyTab(final PlayMenu m, final boolean host, String owner) {
        java.util.List<StreamParty.Person> here = a.party.whoIsHere();
        java.util.List<String> others = partyOthers(here);
        partyShown = StreamParty.shownAs(here, others);
        if (Party.in()) {
            int n = Party.members.size();
            m.header("", n <= 1 ? "Your party" : "Party of " + n, (Party.hosting ? "You host" : Party.host + " hosts") + " · " + (Party.open ? "open" : "invite only"), null);
        } else {
            m.header("", others.isEmpty() ? "Just you" : others.size() == 1 ? "You and " + others.get(0) : "You and " + others.size() + " others",
                    !host ? "In " + owner + " game" : a.openToOthers ? "Others can join your game" : "Your game is closed to others", null);
        }

        if (host) { // who may join: right under the line that says it (the list below scrolls)
            final PlayMenu.Row open = m.switchRow(Icons.I.PEOPLE, "Others can join", "Open", "Closed", a.openToOthers, null);
            open.view.setOnClickListener(v -> othersCanJoin());
        }

        PlayMenu.Row start = null;
        if (!a.asking.isEmpty() && host) {
            final String who = a.asking.get(0);
            start = m.row(Icons.I.PEOPLE, "Let " + who + " in", a.asking.size() > 1 ? "+" + (a.asking.size() - 1) + " more asking" : "asks to join",
                    false, PlayMenu.ROW_GREEN, () -> a.hangout.letIn(who));
            m.row(Icons.I.CLOCK, "Not now", "tells " + who, false, LibraryUi.ROW_PLAIN,
                    () -> { a.asking.remove(who); Notify.askDone(a, who); a.hangout.answer(who, false, "can't let you in right now"); closeMenu(); });
        }

        // always four lines, seat first: who holds it and with what, or a free seat (OK adds a player there)
        m.head("Seats");
        final boolean canWrite = Messages.canWrite(a.apiOrigin);
        for (StreamParty.Person x : here) if (x.seat <= 0) seatLine(m, 0, x, canWrite); // watching or talking: no seat number
        // this device's own choice, any time: its seat for someone else, or back into the game
        if (a.watch.watching()) m.row(Icons.I.PAD, "Take a seat", host ? "play again" : "asks " + owner.replaceAll("'s?$", "") + " for one", false, PlayMenu.ROW_GREEN,
                () -> { closeMenu(); a.seating.takeSeat(false); });
        java.util.List<Integer> free = a.party.freeSeats(here);
        for (int n = 1; n <= 4; n++) {
            StreamParty.Person at = null;
            for (StreamParty.Person x : here) if (x.seat == n && at == null) at = x;
            final int seat = n;
            if (at != null) seatLine(m, n, at, canWrite);
            else if (free.contains(n)) m.seat(n, 0, null, n == free.get(0) ? "controller, phone or someone" : null, true, () -> a.party.addPlayer(seat));
        }
        // under the seats: this device's own seat for someone else (only when it holds one, and not while phones play here)
        if (!a.watch.watching() && a.seating.canWatch() && StreamActivity.playsHere(here) && (!host || !others.isEmpty() || a.openToOthers)) m.row(Icons.I.TV, "Just watch",
                "gives your seat to someone else", false, LibraryUi.ROW_PLAIN, () -> { closeMenu(); a.seating.justWatch(); });
        // the conversation as it went: the party's chat, else this game's (the room, and what was written to you)
        final boolean room = a.chat.roomTalk();
        m.head(a.chat.partyTalk() ? "Chat · the party" : room ? "Chat · everyone in this game" : "Chat");
        final String me = Hangout.me();
        java.util.List<String[]> lines = a.chat.partyTalk() ? Party.chat : a.chat.talk;
        for (int i = Math.max(0, lines.size() - 4); i < lines.size(); i++) {
            String from = lines.get(i)[0];
            boolean mine = from == null || "You".equals(from) || me != null && from.equalsIgnoreCase(me);
            m.bubble(from, StreamChat.said(from, lines.get(i)[1]), mine);
        }
        if (lines.isEmpty()) m.note(a.chat.partyTalk() || a.chat.roomChat() ? "Nothing said yet." : "Messages from people on your server show here.");
        if (a.chat.lastFrom != null && canWrite) {
            final String who = a.chat.lastFrom;
            PlayMenu.Row reply = m.row(Icons.I.CHAT, "Reply to " + who, null, false, LibraryUi.ROW_PLAIN,
                    () -> { closeMenu(); Messages.reply(a, a.apiOrigin, who); });
            if (start == null && unreadFrom) start = reply;
        }
        unreadFrom = false;
        final boolean group = a.chat.partyTalk() || a.chat.roomChat(); // the party, or everyone in this game (on a phone alone too)
        final String groupName = a.chat.partyTalk() ? "the party" : "everyone in this game";
        // where it lands, said plainly: a phone alone in its game is told nobody else is here yet (GameChat.roomName)
        final String groupTo = a.chat.partyTalk() ? groupName : GameChat.roomName(a.party.roomHasOthers());
        if (group || canWrite) {
            m.row(Icons.I.CHAT, "Message", group ? (canWrite ? groupName + " or one person" : groupTo) : "someone on your server", true,
                    LibraryUi.ROW_PLAIN, () -> {
                        final Runnable toGroup = () -> { closeMenu(); Messages.pickText(a, "Say what to " + groupName + "?", a.chat::chatSay); };
                        final Runnable toOne = () -> { closeMenu(); Messages.compose(a, a.apiOrigin, null); };
                        if (!group) toOne.run();
                        else if (!canWrite) toGroup.run();
                        else Ui.dialog(a, "Message who?").setItems(new String[]{a.chat.partyTalk() ? "The party" : "Everyone in this game", "One person…"},
                                    new Icons.Icon[]{Icons.I.PEOPLE, Icons.I.USER}, (d, w) -> (w == 0 ? toGroup : toOne).run()).show();
                    });
        }
        final String to = group ? null : a.chat.lastFrom; // one press: to the party or this game, else to who wrote last
        if (group || to != null && canWrite) {
            m.quick(Messages.REACTIONS, i -> {
                String r = Messages.REACTIONS[i];
                if (to == null) a.chat.chatSay(r);
                else { Messages.sendTo(a, a.apiOrigin, to, r); a.chat.talk.add(new String[]{"You", r}); }
                Overlays.notice(a, a.root, "Sent " + r + " to " + (to == null ? groupTo : to));
                a.chat.redrawChat(); // the chat list above shows it now, the focus kept on the reaction
            });
            m.note("One press sends it to " + (to == null ? groupTo : to) + ".");
        }

        // talking out loud and being seen: one place (it was the Party tab, Players & invites and Picture & sound)
        m.head("Voice & camera");
        final boolean mic = LocalMedia.hasMic(a), cam = LocalMedia.hasCamera(a);
        if (mic) {
            final PlayMenu.Row[] r = new PlayMenu.Row[1];
            r[0] = m.switchRow(Icons.I.MIC, "Your mic", "On", "Off", a.mineOn(false), () -> a.toggleMine(false));
            micRow = r[0];
        }
        if (cam) {
            final PlayMenu.Row[] r = new PlayMenu.Row[1];
            r[0] = m.switchRow(Icons.I.CAMERA, "Your camera", "On", "Off", a.mineOn(true), () -> a.toggleMine(true));
            camRow = r[0];
        }
        final String[] friends = { "Off", "Voices", "Cameras", "Voices + cameras" };
        final PlayMenu.Row fm = m.row(Icons.I.PEOPLE, Device.tv(a) ? "People on the TV" : "People on " + Device.here(a), friends[a.store.roomMedia()], false, LibraryUi.ROW_PLAIN, null);
        fm.view.setOnClickListener(v -> {
            int was = a.store.roomMedia(), next = was == 3 ? 1 : was == 1 ? 2 : was == 2 ? 0 : 3;
            a.store.setRoomMedia(next);
            if (a.party.roomMedia != null) a.party.roomMedia.setMode(next);
            fm.value.setText(friends[next]);
        });
        // where their cameras go and how see-through over the game (CameraPlace), on this device
        a.panels.camerasRow(m);
        // only the phone page on the stream server's https address has Talk, mic and camera; this TV's own page plays
        final boolean talkPage = a.party.phonePage != null;
        if (!mic && !cam) m.note(Device.tv(a) ? "This TV has no microphone or camera." + (talkPage ? " Scan the code below to talk from your phone." : "")
                : Device.hereCap(a) + " has no microphone or camera." + (talkPage ? " Scan the code below to talk from another phone." : ""));

        // the phone code, always here: a phone that lost its page scans again
        final String link = a.party.phoneLink();
        if (link != null) m.add(m.qrBlock(Ui.qr(link, 360), "Phones", talkPage ? "Scan to play or talk" : "Scan to play", "Lost the page? Scan again.",
                () -> PlayMenu.bigQr(a, talkPage ? "Scan to play or talk from a phone" : "Scan to play from a phone", link)));
        // (drawn again when the check finds a code, or the page that can talk)
        if (!a.party.phoneProbed) Work.NET.execute(() -> { a.party.findPhonePage(); a.main.post(() -> {
            if (a.panel == m && m.top() == null && menuTab == 1 && (link == null ? a.party.phoneLink() != null : a.party.phonePage != null)) { fillMenu(m); m.ready(); } }); });

        m.head("More");
        m.row(Icons.I.PEOPLE, "Players & invites", null, true, LibraryUi.ROW_PLAIN, a.party::showInvites);
        if (Party.in()) {
            m.row(Icons.I.PLAY, Party.hosting ? "Pick the next game" : "Suggest the next game",
                    Party.hosting ? "up next once this one ends" : "the host picks", false, LibraryUi.ROW_PLAIN,
                    () -> { closeMenu(); nextGame(); });
            m.row(Icons.I.PLUS, "Invite to the party", null, true, LibraryUi.ROW_PLAIN,
                    () -> { closeMenu(); PartyActivity.pickInvite(a); });
        }
        if (start != null) m.startOn(start);

        if (!host) m.whiteButton(Party.in() ? "Leave…" : "Leave " + owner + " game", a::leaveAsk);
        else if (Party.in()) m.quietDanger(Party.hosting ? "End the party" : "Leave the party", () -> leaveParty(host));
        if (mic) m.hints("OK", "Choose", "Y", "Mic", "LB RB", "Game / Party", "Back", "Resume");
        else m.hints("OK", "Choose", "LB RB", "Game / Party", "Back", "Resume");
    }

    boolean unreadFrom; // the menu was opened for a message: it starts on Reply

    /** One seat line: "P2  Sam  on their own screen" (a TV or a phone of theirs). OK on someone else writes to them. */
    private void seatLine(PlayMenu m, int n, final StreamParty.Person x, boolean canWrite) {
        String v = x.value == null ? (x.you ? null : "on their own screen") : x.value;
        if (n > 0 && v != null && v.startsWith("player ")) { int dot = v.indexOf(" · "); v = dot < 0 ? null : v.substring(dot + 3); }
        // (a phone on this TV's Wi-Fi carries a name typed on it, not an account: nobody to write to)
        boolean phone = x.value != null && (x.value.equals("phone") || x.value.endsWith(" · phone"));
        Runnable write = x.you || !canWrite || x.local || phone ? null
                : () -> { closeMenu(); Messages.message(a, a.apiOrigin, x.name); };
        if (n > 0) m.seat(n, x.color, x.name, v, false, write);
        else { PlayMenu.Row r = m.seat(0, x.color, x.name, v, false, write); ((android.widget.TextView) r.view.getChildAt(0)).setText("–"); }
    }

    /** From the Party tab. The host ends it for everyone; a member in the party's game leaves that game with it. */
    void leaveParty(final boolean host) {
        if (!Party.in()) return;
        final boolean hosting = Party.hosting, out = a.partyGame && !host;
        Dlg.confirm(a, hosting ? "End the party for everyone?" : "Leave the party?",
                hosting ? "Everyone in it goes back to their own screens" + (a.partyGame ? ", out of this game too" : "") + ". Your game keeps running."
                        : out ? "You leave " + Party.host + "'s game too. The party goes on without you."
                        : "It goes on without you. Your game keeps running.",
                "Stay in the party", hosting ? "End the party" : "Leave the party", true, () -> {
                    closeMenu();
                    Party.leave();
                    Party.gameScreenOut(a); // (a guest's hooks)
                    Party.leftGame();          // (and the host's game: out of it too)
                    a.partyGame = false; // nothing of the party's to tidy when this game ends
                    DebugLog.add(a, DebugLog.EVENT, "Native stream: " + (hosting ? "party ended" : "party left") + " from the game menu");
                    if (out) { a.endSession(false, "Left the party"); a.finish(); }
                });
    }

    /** Others can join: a running game opens only by saving and starting again (RomM decides it at the start). */
    private void othersCanJoin() {
        if (a.opennessUnknown) {
            Overlays.notice(a, a.root, "Started on another device: Others can join can't be changed here");
            return;
        }
        if (a.openToOthers && a.partyGame) {
            Overlays.notice(a, a.root, "A party game stays open to the party");
            return;
        }
        if (!a.session.liveStates) {
            Overlays.notice(a, a.root, a.openToOthers ? "This console can't restart a running game. Quit, then start it with Others can join off."
                    : "This console can't reopen a running game. Start it with Others can join on.");
            return;
        }
        if (a.openToOthers) {
            Dlg.confirm(a, "Close your game to others?",
                    "Yosemite Arcade saves, then starts the game again with joining off. It takes about 10 seconds, and the people who joined drop out.",
                    "Not now", "Save and restart", false, () -> a.hangout.restartJoinable(false));
            return;
        }
        Dlg.confirm(a, "Open your game to others?",
                "Yosemite Arcade saves, then starts the game again with joining on. It takes about 10 seconds"
                        + (a.party.roomHasOthers() ? ", and phones playing from its code scan the new one." : "."),
                "Not now", "Save and restart", false, a.hangout::reopenForOthers);
    }

    /** From the game: the party's next game. The host picks (suggestions first), anyone else suggests. */
    private void nextGame() {
        final java.util.List<Library.Game> games = new java.util.ArrayList<>();
        final java.util.List<String> names = new java.util.ArrayList<>();
        if (Party.hosting) for (org.json.JSONObject o : Party.suggested) {
            games.add(Party.gameOf(o));
            names.add(o.optString("rom_name") + "  ·  suggested by " + Party.byLine(o));
        }
        LibraryActivity.Data d = LibraryActivity.lastData();
        if (d != null) {
            java.util.List<Library.Game> all = new java.util.ArrayList<>(d.played);
            all.addAll(d.favorites);
            for (Library.Game g : all) {
                if (games.size() >= 16) break;
                if (!Library.isStreamed(g.platform) || g.id == a.romId) continue;
                boolean dup = false;
                for (Library.Game x : games) dup |= x.id == g.id;
                if (dup) continue;
                games.add(g);
                names.add(g.name + (Party.isSuggested(g.id) ? "  ·  suggested by " + Party.byLine(Party.suggestion(g.id)) : ""));
            }
        }
        if (games.isEmpty()) { Overlays.notice(a, a.root, "No streamed games to pick from yet: use the party screen after this game"); return; }
        Ui.dialog(a, Party.hosting ? "Next game for the party" : "Suggest the next game")
                .setItems(names.toArray(new String[0]), (dl, w) -> {
                    Library.Game g = games.get(w);
                    if (Party.hosting) { Party.pick(g); Overlays.notice(a, a.root, g.name + " is up next for the party"); }
                    else { Party.suggest(g); Overlays.notice(a, a.root, "Suggested " + g.name + " to " + Party.host); }
                }).show();
    }

    /** People on your server: an invite to this game (opens it to others first when it isn't). */
    void invitePeople() {
        if (!a.openToOthers) { othersCanJoin(); return; }
        Messages.Invite v = new Messages.Invite();
        v.romId = a.romId;
        v.game = a.gameName == null || a.gameName.isEmpty() ? "a game" : a.gameName;
        v.platform = a.session.platform;
        v.container = a.session.container;
        closeMenu();
        Messages.compose(a, a.apiOrigin, v);
    }

    /** The game menu on its Party tab (an ask to join is answered there). */
    void toPartyTab() {
        if (!a.phase().inGame()) return;
        if (a.panel == null) openMenu(); // (it opens on Party for an ask, or a fresh message)
        else menuTab(1, false);
    }

    /**
     * Save / load state. RomM's own page uses the container's autosave slot (the "quick save", kept in your
     * library); the emulator also has numbered slots (capabilities.max_slots), offered in a panel after it.
     */
    private void stateAction(boolean save) {
        final PlayMenu m = a.panel;
        if (m != null && a.session.maxSlots > 0) {
            PlayMenu.Panel p = m.panel(save ? "Save state" : "Load save state", "The game keeps running.");
            p.hints("OK", save ? "Save" : "Load", "Back", "Game menu");
            p.row(save ? Icons.I.SAVE : Icons.I.LOAD, "Quick save", "RomM keeps it", false, LibraryUi.ROW_PLAIN,
                    () -> stateSlot(save, a.session.autosaveSlot));
            for (int i = 1; i <= a.session.maxSlots; i++) {
                final int slot = i;
                p.row(save ? Icons.I.SAVE : Icons.I.LOAD, "Slot " + i, null, false, LibraryUi.ROW_PLAIN, () -> stateSlot(save, slot));
            }
            m.push(p);
            return;
        }
        stateSlot(save, a.session.autosaveSlot);
    }

    private void stateSlot(boolean save, int slot) {
        if (save) { stateSlotNow(true, slot); return; }
        // loading throws away what was played since: one press on the row under "Save state" did it without a word
        Dlg.confirm(a, "Load this state?", "The game jumps back to where the state was saved. What you played since then is lost.",
                "Cancel", "Load state", true, () -> stateSlotNow(false, slot));
    }

    /** A save or load of a state is asked or on its way (main thread). */
    private boolean stateBusy;

    /**
     * One state call at a time. Each waits up to 30 s on the game's one work thread, where the keep-alive also runs:
     * a few presses queued against a slow server held it back for minutes, and RomM ends a game it doesn't hear from
     * (review 2026-12-26, 15). A press while one is on its way says so and asks nothing.
     */
    static boolean takesStatePress(boolean busy) { return !busy; }

    private void stateSlotNow(boolean save, int slot) {
        closeMenu();
        if (!takesStatePress(stateBusy)) { Overlays.notice(a, a.root, "Still working on the last state. Try again in a moment."); return; }
        stateBusy = true;
        Overlays.notice(a, a.root, save ? "Saving state…" : "Loading state…");
        a.work.post(() -> {
            RommApi.Reply r = save ? a.session.saveState(slot) : a.session.loadState(slot);
            DebugLog.add(a, DebugLog.EVENT, "Native stream: " + (save ? "save" : "load") + " state slot " + slot + " -> " + r.code);
            a.main.post(() -> {
                stateBusy = false;
                if (save && r.ok()) a.lastSavedAt = System.currentTimeMillis();
                // no answer is not a refusal (Reach): the seat may well have done it, so it isn't called a failure
                Overlays.notice(a, a.root, r.ok() ? (save ? "State saved" : "State loaded")
                        : r.code == 0 ? "Your server didn't answer. The state may still have been " + (save ? "saved." : "loaded.")
                        : (save ? "The state couldn't be saved" : "The state couldn't be loaded") + " (" + r.code + ")");
            });
        });
    }

    private void showDiscs(org.json.JSONArray discs) {
        final PlayMenu m = a.panel;
        if (m == null) return;
        PlayMenu.Panel p = m.panel("Swap disc", "Save in the game first: the game keeps running.");
        p.hints("OK", "Swap", "Back", "Game menu");
        for (int i = 0; i < discs.length(); i++) {
            final JSONObject f = discs.optJSONObject(i);
            final int disc = i + 1;
            p.row(Icons.I.DISC, StreamActivity.str(f, "file_name"), "Disc " + disc + (disc == a.currentDisc ? " · in now" : ""), false, LibraryUi.ROW_PLAIN, () -> {
                closeMenu();
                Overlays.notice(a, a.root, "Swapping disc…");
                a.work.post(() -> {
                    RommApi.Reply r = a.session.swapDisc(f.optInt("id"));
                    // set here, on the work thread, before the note: a phone's note queued behind names the new disc (SS-D4)
                    if (r.ok()) { a.currentDisc = disc; a.writeNote(disc); } // going back in later names the right disc
                    a.main.post(() -> {
                        Overlays.notice(a, a.root, r.ok() ? "Disc swapped"
                                : "The disc swap failed: the console may still be mid-swap, try again");
                    });
                });
            });
        }
        m.push(p);
    }

    /** Where RetroArch's menu changes discs (its Disc Control). */
    private static final String DISC_CONTROL = "Disc Control: Eject Disc, pick the disc in Current Disc Index, Insert Disc. Back closes the menu.";

    /** RetroArch's own menu, opened (or closed) by the stream server. */
    void emulatorMenu() { emulatorMenu("Back closes the emulator's menu"); }

    /** opened: what to say once it is open (where to go in it). */
    private void emulatorMenu(final String opened) {
        closeMenu();
        final boolean opening = !a.emuMenuOpen;
        if (!opening && a.input != null) a.input.releaseRemoteMenuKeys();
        a.work.post(() -> {
            String r = a.party.roomCall("POST", a.station + "/api/session/menu", null);
            DebugLog.add(a, DebugLog.EVENT, "Native stream: emulator menu " + (opening ? "open" : "close")
                    + (r == null ? " refused" : " ok " + StreamActivity.shortBody(r)));
            a.main.post(() -> {
                if (r == null) Overlays.notice(a, a.root, opening ? "The emulator's menu didn't open" : "The emulator's menu didn't close");
                else {
                    a.emuMenuOpen = opening;
                    if (opening) Overlays.notice(a, a.root, opened);
                }
            });
        });
    }

    /** Back in the menu: leave a sub-view, else close it. */
    void closePanel() {
        if (a.panel != null && !a.panel.back()) a.panel.close();
    }

    /** The window changed size with the game menu open: placePicture makes it again (reopenMenu) for the new size. */
    boolean menuResized;

    void closeMenu() {
        if (a.panel != null) a.panel.close();
    }

    /** Who the Party tab showed when it was last drawn (StreamParty.shownAs; null: not drawn since the menu opened). */
    private String partyShown;

    /** The Party tab header's others: the party's people in a party, else the people in this game who aren't here. */
    private java.util.List<String> partyOthers(java.util.List<StreamParty.Person> here) {
        java.util.List<String> others = new java.util.ArrayList<>();
        if (Party.in()) others.addAll(Party.others());
        else for (StreamParty.Person p : here) if (!p.you && !p.local && !others.contains(p.name)) others.add(p.name);
        return others;
    }

    /**
     * Who is here may have changed (the room's people, a seat, a controller or phone): the game menu's Party tab, open
     * now with nothing over it, is drawn again when what it shows changed (it said "Just you" with a phone in the game
     * until it was opened again), the focus kept where it was. Main thread.
     */
    void peopleChanged() {
        PlayMenu m = a.panel;
        if (m == null || !m.isOpen() || m.top() != null || menuTab != 1 || a.game.ending()) return;
        java.util.List<StreamParty.Person> here = a.party.whoIsHere();
        if (StreamParty.shownAs(here, partyOthers(here)).equals(partyShown)) return;
        PlayMenu.Spot spot = m.focusSpot();
        fillMenu(m);
        m.ready(spot);
    }
}
