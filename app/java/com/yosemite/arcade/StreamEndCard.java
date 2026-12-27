package com.yosemite.arcade;

import org.json.JSONObject;

/**
 * The card at the end of a game others were in (PlayedWith.Card), one per StreamActivity: who you played with, "Stay
 * together" or "Join the party", "Message <name>" / "Message the group". A corner card on a TV, a sheet upright on a
 * phone, over the game's art. On a TV, Back (first and focused) or CARD_MS with no key pressed goes back to where the
 * game was started. On a phone or tablet it stays until Back, a choice, or leaving the app (the screen going off is
 * leaving: the screen sleeps as usual while it is up), and a tap on the dark around it does nothing. On both, a press
 * that began before the card had settled (Hands.settled) is let go. PlayedWith decides the card; this shows it and
 * does what it offers. Main thread.
 */
final class StreamEndCard {
    private static final long CARD_MS = 10_000; // a TV only

    private final StreamActivity a;
    private Dlg dlg;
    private String closedBy = "Back"; // for the event log; set before the card is closed (its dismiss is posted)
    private final Runnable idle = () -> {
        Dlg d = dlg;
        if (d != null) { closedBy = "by itself after " + CARD_MS / 1000 + " s"; d.cancel(); }
    };

    StreamEndCard(StreamActivity a) { this.a = a; }

    /** One of the People: someone on this server with Yosemite Arcade open now, not hidden (Hangout.names). */
    private static boolean isPerson(String name) {
        for (String n : Hangout.names()) if (n.equalsIgnoreCase(name)) return true;
        return false;
    }

    private static java.util.List<String> myParty() {
        return Party.in() ? new java.util.ArrayList<>(Party.members) : new java.util.ArrayList<>();
    }

    /** The host's card after Save and quit or Quit without saving, or null (alone, or the party's game). */
    PlayedWith.Card hostCard() {
        if (a.guest() || a.party == null) return null;
        java.util.List<String> people = PlayedWith.people(a.party.met(), Hangout.me(), StreamEndCard::isPerson);
        return PlayedWith.decide(false, null, false, a.partyGame && Party.in(), people, myParty(), false, false, a.gameRunsAt != 0);
    }

    /**
     * A guest's card when the host's game ended: host, whether the host's app said it ended it, whether this device is
     * in the party whose game it was, and the host's word (its party) or null.
     */
    PlayedWith.Card guestCard(String host, boolean hostSaid, boolean member, JSONObject word) {
        // a friend's game from an invite link is on their server: nobody in it is one of my People, whatever their name
        java.util.List<String> names = new java.util.ArrayList<>();
        if (!a.role().byInvite()) { names.add(host); names.addAll(a.party.met()); }
        java.util.List<String> people = PlayedWith.people(names, Hangout.me(), StreamEndCard::isPerson);
        return PlayedWith.decide(true, host, hostSaid, member, people, myParty(),
                word != null && word.optBoolean("party_game"), hostParty() != null, a.gameRunsAt != 0);
    }

    /** The host's party as it said with its word ({pid, its host}), or, without one, its open party if listed; else null. */
    private String[] hostParty() {
        JSONObject w = a.gameOver.hostWord();
        String pid = w == null ? "" : w.optString("pid"), by = w == null ? "" : w.optString("party_host");
        if (a.role().byInvite()) return null; // (a party on a friend's server is not one to join from here)
        if (!pid.isEmpty() && !by.isEmpty()) return new String[]{pid, by};
        JSONObject open = Party.openParties.get(a.hostName().toLowerCase(java.util.Locale.ROOT));
        if (open != null && !open.optString("pid").isEmpty()) return new String[]{open.optString("pid"), a.hostName()};
        return null;
    }

    /**
     * The card over the game's art. Its other buttons go on to a party or a message. False when there is none to show
     * (then finish).
     */
    boolean show(final PlayedWith.Card c) {
        if (c == null || !Ui.alive(a) || a.stepAway.endedAway()) return false;
        if (dlg != null) return true; // (one up already: a Save and quit here as the word came that another device did)
        if (a.launch != null) a.launch.backdrop();
        final boolean[] chose = {false};
        final boolean touch = Device.touch(a);
        closedBy = "Back";
        Dlg.Builder b = Ui.dialog(a, c.title).setSubtitle(c.line).setCorner(true).setSettle(true).setOutsideCloses(!touch);
        final String partyWord = c.partyLabel();
        if (c.backAlone()) b.setPositiveButton("Back", null);
        else {
            b.setNegativeButton("Back", null);
            android.content.DialogInterface.OnClickListener toParty = (d, w) -> { chose[0] = true; closedBy = partyWord; partyAfterGame(c); };
            android.content.DialogInterface.OnClickListener toMessage = (d, w) -> { chose[0] = true; closedBy = c.message; messageAfterGame(c); };
            if (partyWord != null) {
                b.setPositiveButton(partyWord, toParty);
                if (c.message != null) b.setNeutralButton(c.message, toMessage);
            } else b.setPositiveButton(c.message, toMessage);
        }
        if (!touch) b.setOnKeyListener((d, k, e) -> { a.main.removeCallbacks(idle); a.main.postDelayed(idle, CARD_MS); return false; });
        b.setOnDismissListener(d -> {
            a.main.removeCallbacks(idle);
            dlg = null;
            DebugLog.add(a, DebugLog.EVENT, "Game end card closed: " + closedBy);
            if (!chose[0]) a.finish(); // Back, a TV's 10 s, or the screen going
        });
        DebugLog.add(a, DebugLog.EVENT, "Game end card: " + c.title + (c.line == null ? "" : " · " + c.line)
                + (partyWord == null ? "" : " · " + partyWord) + (c.message == null ? "" : " · " + c.message)
                + (touch ? " (stays until a choice)" : ""));
        dlg = b.show();
        // the game is over: the phone sleeps as usual (that is leaving: Back)
        if (touch) a.getWindow().clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        else a.main.postDelayed(idle, CARD_MS);
        return true;
    }

    /** Leaving the app with the card up is Back (onStop). */
    void leaving() {
        Dlg card = dlg;
        if (card != null && !a.isFinishing()) { closedBy = "left the app"; card.cancel(); }
    }

    /** The screen goes (onDestroy). */
    void gone() {
        Dlg card = dlg;
        dlg = null;
        if (card != null) { closedBy = "the screen closed"; try { card.dismiss(); } catch (Exception ignored) { } }
    }

    /** "Stay together" or "Join the party", then the party screen. */
    private void partyAfterGame(PlayedWith.Card c) {
        final String[] theirs = a.guest() ? hostParty() : null;
        if (c.party == PlayedWith.JOIN && theirs != null) {
            final Runnable join = () -> {
                if (Party.in()) Party.leave();
                Party.join(a, theirs[0], theirs[1]);
                Toasts.show(a.getApplicationContext(), "Joining " + theirs[1] + "'s party", Toasts.INFO, 3000);
                a.startActivity(Party.screen(a));
                a.finish();
            };
            // in another party: leaving it is asked first (a host's leaving ends it for everyone)
            if (Party.askFirst(a, "Joining " + theirs[1] + "'s party", "join", join) != null) afterDialogs();
            return;
        }
        java.util.List<String> to = new java.util.ArrayList<>(), old = new java.util.ArrayList<>();
        for (String n : c.people) {
            if (Party.has(n)) continue;
            if (Hangout.tooOld(n)) old.add(n); else to.add(n);
        }
        String said;
        int how = PlayedWith.stayHow(Party.in(), theirs != null);
        if (how == PlayedWith.JOIN_HOSTS) {
            Party.join(a, theirs[0], theirs[1]);
            said = "Joining " + theirs[1] + "'s party";
        } else {
            if (how == PlayedWith.NEW_PARTY) {
                // one of them pressed it first: their party invite waits here, and is the party to join (never two)
                java.util.List<Object[]> waits = Hangout.waitingNow();
                java.util.List<String> types = new java.util.ArrayList<>(), froms = new java.util.ArrayList<>();
                for (Object[] w : waits) { types.add((String) w[0]); froms.add((String) w[1]); }
                int i = PlayedWith.inviteToTake(types, froms, c.people, a.guest() ? a.hostName() : null);
                JSONObject inv = i < 0 ? null : (JSONObject) waits.get(i)[2];
                if (inv != null && !inv.optString("pid").isEmpty()) {
                    String by = (String) waits.get(i)[1];
                    Hangout.takeFrom("party-invite", by);
                    String ih = inv.optString("host", by), ik = Party.inviteHostKey(ih, by, inv.optString("fromKey"));
                    if (ik.isEmpty()) Party.join(a, inv.optString("pid"), ih); else Party.join(a, inv.optString("pid"), ih, ik);
                    Toasts.show(a.getApplicationContext(), "Joining " + by + "'s party", Toasts.INFO, 3000);
                    a.startActivity(Party.screen(a));
                    a.finish();
                    return;
                }
                if (!Hangout.on()) { // nobody to have a party with until this device is in the hangout (the card is gone)
                    Toasts.show(a.getApplicationContext(), "Still connecting to the others on your server  ·  "
                            + "start a party from Play together in a moment", Toasts.WARN, 4000);
                    a.finish();
                    return;
                }
                Party.create(a);
            }
            if (!to.isEmpty()) Party.invite(to); // everyone who played and isn't in it yet
            said = to.isEmpty() ? "" : "Invited " + PlayedWith.names(to) + " to your party";
        }
        if (!old.isEmpty()) said = (said.isEmpty() ? "" : said + ". ") + Messages.needsUpdate(old);
        if (!said.isEmpty()) Toasts.show(a.getApplicationContext(), said, Toasts.INFO, old.isEmpty() ? 3000 : 3500);
        a.startActivity(Party.screen(a));
        a.finish();
    }

    /** "Message Sam" (a phone: their conversation) or "Message the group"; back where the game started once sent. */
    private void messageAfterGame(PlayedWith.Card c) {
        if (c.people.size() == 1 && Device.touch(a)) {
            ChatActivity.open(a, c.people.get(0));
            a.finish();
            return;
        }
        if (c.people.size() == 1) Messages.message(a, a.apiOrigin, c.people.get(0));
        else Messages.group(a, a.apiOrigin, c.people);
        afterDialogs();
    }

    /** Back where the game was started once no dialog of this screen is up any more (a message sent or let go). */
    private void afterDialogs() {
        a.main.postDelayed(new Runnable() {
            @Override public void run() {
                if (!Ui.alive(a)) return;
                if (Dlg.topFor(a) != null) { a.main.postDelayed(this, 400); return; }
                a.finish();
            }
        }, 400);
    }
}
