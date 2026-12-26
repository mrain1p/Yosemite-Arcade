package com.yosemite.arcade;

/**
 * The conversation during a game, one per StreamActivity: what was written to you here, the party's chat or the
 * game's own (its stream room), who a line goes to, and the lines as the game menu's Party tab and a phone's
 * controller bar (StreamTouchPad) show them. On the host's TV in a party's game it is the one link between the party's
 * chat and the game's room. Main thread unless said.
 */
final class StreamChat {
    private StreamActivity a; // (not final: a listener below is made before the constructor sets this, and reads it only when it runs)

    StreamChat(StreamActivity a) { this.a = a; }

    /** Party chat during the game: a notice over the picture (the game menu's Party button answers). */
    final Party.Lines partyLines = (from, text) -> {
        a.card("PARTY", from.isEmpty() ? null : from, from.isEmpty() ? "Party" : from, text, StreamActivity.partyHint(a.panel != null, a.menu.menuTab == 1), 8000);
        if (from.isEmpty()) return; // news like "Sam joined the party"
        // the party's game on the host's TV: the game's room reads the party too (not a line that came from it)
        if (!this.bridgingIn && bridgesParty()) toRoom(from + ": " + text); // (this.: declared below)
        a.main.post(() -> chatIn(from));
    };

    private long chatDrawnAt;      // when chatIn last filled the open Party tab again
    private boolean chatDrawWaits; // a refill is posted for after the 1.5 s gap
    long chatAt;           // when the last chat line from someone else came in

    /**
     * A chat line from someone else (the party, or everyone in this game): like a message for the tab, but the focus
     * stays put. Menu closed: the next one opens on Party. Open on Game: a dot on Party. Open on Party: the line
     * shows, the focus where it was. A phone with its chat open shows the line there: seen, so nothing to open on.
     * Main thread.
     */
    private void chatIn(String from) {
        String me = Hangout.me();
        if (from == null || from.isEmpty() || "You".equals(from) || me != null && from.equalsIgnoreCase(me)) return;
        if (a.touchPad != null && a.touchPad.chatOpen()) { if (a.menu.menuTab == 1) redrawChat(); return; } // (read where it came in)
        a.menu.unread = true; // (unreadFrom stays: the menu starts on "Reply to" only for a private message)
        chatAt = System.currentTimeMillis();
        redrawChat();
    }

    void redrawChat() {
        PlayMenu m = a.panel;
        if (m == null || m.top() != null) return;
        if (a.menu.menuTab != 1) { m.dot(true); return; }
        long now = System.currentTimeMillis();
        if (now - chatDrawnAt < 1500) { // a busy chat: one refill after the gap, not one per line
            if (!chatDrawWaits) { chatDrawWaits = true; a.main.postDelayed(() -> { chatDrawWaits = false; redrawChat(); }, 1500 - (now - chatDrawnAt)); }
            return;
        }
        chatDrawnAt = now;
        PlayMenu.Spot spot = m.focusSpot();
        a.menu.fillMenu(m);
        m.ready(spot);
    }

    String lastFrom; // who wrote last (the menu offers a reply)

    String lastText;   // what lastFrom wrote
    /** What was written to you in this game (and the reactions you sent back): the Chat when you are not in a party. */
    final java.util.List<String[]> talk = new java.util.ArrayList<>();
    /** The conversation as the menu's Party tab shows it, last lines: [[from, text, mine]...]. Main thread. */
    String chatLines() {
        org.json.JSONArray out = new org.json.JSONArray();
        String me = Hangout.me();
        // (asked from the page's thread while the main thread adds lines: a copy; one that fails is asked again)
        java.util.List<String[]> lines = new java.util.ArrayList<>(partyTalk() ? Party.chat : talk);
        for (int i = Math.max(0, lines.size() - 8); i < lines.size(); i++) {
            String from = lines.get(i)[0];
            boolean mine = from == null || "You".equals(from) || me != null && from.equalsIgnoreCase(me);
            out.put(new org.json.JSONArray().put(from == null ? "You" : from).put(said(from, lines.get(i)[1])).put(mine));
        }
        return out.toString();
    }

    /** A chat line as shown: words in quotes, a reaction as it is, and the party's own news ("Sam joined") plain. */
    static String said(String from, String text) {
        return from != null && from.isEmpty() ? text : Messages.shown(text);
    }

    /** Someone is there to hear or see you: a party, or others in this game. Main thread. */
    boolean peopleHere() { return Party.in() || a.party.roomHasOthers(); }

    /**
     * There is someone to talk to (a phone's controller bar shows Chat then): people here, or someone who wrote and
     * can be written back. Alone, the bar stays quiet; the menu's Party tab has the chat all the same.
     */
    boolean chatSomeone() { return peopleHere() || lastFrom != null && Messages.canWrite(a.apiOrigin); }

    /** Who a line goes to, here and in the menu: the party, else everyone in this game (the stream room), else whoever
     *  wrote last; null = nobody yet. */
    String chatTo() {
        if (partyTalk()) return "the party";
        if (roomChat()) return GameChat.roomName(a.party.roomHasOthers()); // (alone: says nobody else is here yet)
        return lastFrom != null && Messages.canWrite(a.apiOrigin) ? lastFrom : null;
    }

    /** The game's room takes the chat (GameChat): someone else shares this game, or a phone has nobody else to write to. */
    boolean roomChat() {
        return GameChat.to(partyTalk(), a.party.room != null, a.party.roomHasOthers(),
                Device.touch(a), lastFrom != null && Messages.canWrite(a.apiOrigin)) == GameChat.ROOM;
    }

    /**
     * The conversation in this game is the party's: in a party, and this is the party's game, or nobody else shares
     * this one (a game of my own with a guest who came by link talks in its room).
     */
    boolean partyTalk() { return Party.in() && (a.partyGame || !a.party.roomHasOthers()); }

    /** Someone else shares this game and it isn't the party's: the game's own chat is the conversation. */
    boolean roomTalk() { return !partyTalk() && a.party.roomHasOthers(); }

    /**
     * This TV runs the party's game: it is the one link between the party's chat and the game's own (its stream
     * room: phones on the server's page, people who came by link; its own phones hear the party anyway). Only the
     * host's TV, so no line goes round between TVs.
     */
    boolean bridgesParty() { return a.partyGame && !a.guest() && Party.in(); }

    /** While a line from the room goes into the party's chat (it comes back as a party line: not sent to the room again). */
    private boolean bridgingIn;

    /** A party line to the game's room (the host's TV in the party's game). Main thread. */
    private void toRoom(String text) {
        RoomLink r = a.party.room;
        if (r != null && a.party.roomHasOthers()) r.chat(text);
    }

    /** Sends a line typed on the phone or picked in the menu, to whoever chatTo() names. Main thread. */
    void chatSay(String text) {
        text = text == null ? "" : text.trim();
        if (text.isEmpty()) return;
        if (partyTalk()) { Party.say(text); if (bridgesParty()) toRoom(text); }
        else if (roomChat()) { a.party.sayToRoom(text); talk.add(new String[]{"You", text}); }
        else if (chatTo() != null) { Messages.sendTo(a, a.apiOrigin, lastFrom, text); talk.add(new String[]{"You", text}); }
    }

    /** A line said in this game's room (another player, a phone): the conversation shows it. Main thread. */
    void heard(String from, String text) { heard(from, text, false); }

    /**
     * The same; phoneHere: written on a phone on this TV's Wi-Fi. In the party's game on the host's TV the party
     * reads it too (a party member's own lines reach the party themselves).
     */
    void heard(String from, String text, boolean phoneHere) {
        talk.add(new String[]{from, text});
        if (bridgesParty() && !Party.has(from)) {
            bridgingIn = true;
            try { if (phoneHere) Party.sayFromPhone(from, text); else Party.sayFromRoom(from, text); }
            finally { bridgingIn = false; }
            return; // (its party card is the notice)
        }
        chatIn(from);
    }
}
