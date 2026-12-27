package com.yosemite.arcade;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * A party: people who meet before a game, pick one together, play it, and come back to the same place after it.
 * It lives in the hangout (Hangout): the host's TV keeps the list (who is in, who is ready, the game up next, the
 * game running) and sends it to the others whenever it changes; chat goes to everyone in the party.
 * Start for everyone: the host's TV starts the game open to others; once it runs, the others' TVs join it by
 * themselves (RomM's Join). When the host's game ends, the others' TVs leave it too and everyone is back in the
 * party screen.
 */
final class Party {

    private Party() { }

    static String id;              // null: not in a party
    static String host = "";
    static boolean hosting;
    static final List<String> members = new ArrayList<>();  // host first
    /**
     * The host has a controller or a phone pad on its TV, or is a phone or tablet (its own finger controller), so it
     * plays (player 1). The TV remote is never a player: a TV with no controller or phone watches and holds no seat,
     * alone in the party too, and the first member gets player 1: the party screen's seat chips say which it will be.
     */
    static boolean hostPlays = true;

    /** A controller or a phone pad is on this TV now, or this is a phone or tablet: it plays by finger (StreamTouchPad). */
    static boolean playsHere() {
        Context c = app;
        return PadBridge.connectedControllers() > 0 || !Phones.players().isEmpty() || c != null && Device.touch(c);
    }

    /** Phone controllers per TV: lower-case member name -> the names of the phones on that person's TV. The host
     *  keeps the map and sends it round (party-state); a member tells the host its own (party-phones). */
    static final java.util.Map<String, List<String>> phones = new java.util.LinkedHashMap<>();
    /** Who is on the host TV's player numbers, in order: "" = the host with a controller, else a phone's name. */
    static final List<String> hostSeats = new ArrayList<>();

    /** This TV's place in the seat order (Seats.arrange puts its own controllers and phones there): a host with no
     *  controller or phone watches and has none. A member's list has the host's players spelled out, see seatChips. */
    static List<String> seatOrder() {
        if (!hosting) return seatChips();
        return seatOrder(members, playsHere());
    }

    /** The host's seat order: the members, host first, without the host when nobody plays on its TV. */
    static List<String> seatOrder(List<String> members, boolean hostPlays) {
        List<String> out = new ArrayList<>(members);
        if (!hostPlays && !out.isEmpty()) out.remove(0);
        return out;
    }

    /** The seat chips: who gets player 1, 2, ... in the game. The host's TV seats every controller and phone it
     *  has ("Sam (phone)" for a phone); every other TV has the one seat the host gives it. */
    static List<String> seatChips() {
        if (hosting) hostSeatsNow();
        return seatChips(members, hostSeats);
    }

    /** The seat chips for these members (host first) and the host TV's players ("" = a controller, else a phone's
     *  name). A host with none watches: nobody holds a seat for it, alone in the party too. */
    static List<String> seatChips(List<String> members, List<String> hostSeats) {
        List<String> out = new ArrayList<>();
        for (int i = 0; i < members.size(); i++) {
            String m = members.get(i);
            if (i > 0) { out.add(m); continue; }
            for (String s : hostSeats) out.add(s.isEmpty() ? m : phoneName(s));
        }
        return out;
    }

    /** Host: reads who is on this TV's player numbers now. */
    private static void hostSeatsNow() {
        hostSeats.clear();
        if (app != null) for (Seats.Seat s : Seats.here(new Store(app))) if (s != null) hostSeats.add(s.phone ? s.name : "");
        if (hostSeats.isEmpty() && playsHere()) hostSeats.add(""); // a controller that has no number yet
    }

    /** The phones on this TV changed (one joined, left): the party hears it. Main thread. */
    static void phonesChanged() {
        if (id == null) return;
        List<String> mine = new ArrayList<>(Phones.players().values());
        String me = Hangout.me().toLowerCase(java.util.Locale.ROOT);
        if (mine.isEmpty()) phones.remove(me); else phones.put(me, mine);
        if (hosting) state();
        else try { to(host, "party-phones", new JSONObject().put("names", new JSONArray(mine))); } catch (Exception ignored) { }
        touch();
    }

    /** The phones on name's TV, as the party knows them (this TV's own: as they are now). */
    static List<String> phonesOf(String name) {
        if (name.equalsIgnoreCase(Hangout.me())) return new ArrayList<>(Phones.players().values());
        List<String> l = phones.get(name.toLowerCase(java.util.Locale.ROOT));
        return l == null ? new ArrayList<String>() : l;
    }

    private static List<String> names(JSONArray a) {
        List<String> out = new ArrayList<>();
        for (int i = 0; a != null && i < a.length() && out.size() < 4; i++) {
            String n = a.optString(i).replace('\n', ' ').replace('\r', ' ').trim();
            if (!n.isEmpty()) out.add(n.length() > 24 ? n.substring(0, 24) : n);
        }
        return out;
    }
    static final Set<String> ready = new HashSet<>();       // lower-case names
    static JSONObject next;        // the game up next: {rom_id, rom_name, platform}
    static JSONObject game;        // the game running: {rom_id, rom_name, platform, container, host}
    /** Games people in the party suggested (the host's TV keeps the list and sends it round), newest first:
     *  {rom_id, rom_name, platform, console, cover, by: [names]}. The host picks one to put it up next. */
    static final List<JSONObject> suggested = new ArrayList<>();
    private static final int MAX_SUGGESTED = 12;
    static final List<String[]> chat = new ArrayList<>();   // {from, text, when it was said here (ms): ChatLog.saidAgo}
    static boolean inGame;         // this TV is in the party's game right now
    private static Runnable gameOver; // a guest's game screen: the host's game ended (its one owner: gameScreenIn)
    static boolean missedGame;     // the host started the game while Yosemite Arcade was in the background
    static boolean open;           // an open party: listed for everyone on Yosemite Arcade, anyone may join (else invited only)
    /** Open parties of others: lower-case host -> {pid, host, count, next, at}. Main thread. */
    static final java.util.Map<String, JSONObject> openParties = new java.util.LinkedHashMap<>();
    private static Context app;

    private static final Hangout.Listener LISTENER = Party::message;
    private static final Runnable PEOPLE = Party::people;

    static boolean in() { return id != null; }

    /** Play together, told when the list of open parties changed (main thread). */
    static final Listeners<Runnable> openChanged = new Listeners<>();

    /** The party screen (and a phone's chat screen on the party's conversation), told when anything changed (main
     *  thread). While one listens, the party's lines show there, not as a notice or a corner card (shout). */
    static final Listeners<Runnable> changed = new Listeners<>();

    /** Players & controllers while it is up: its seat cards follow the party (main thread). */
    static final Listeners<Runnable> seatsChanged = new Listeners<>();

    private static void touch() {
        Listeners.run(changed);
        Listeners.run(seatsChanged);
    }

    static void hook(Context c) {
        app = c.getApplicationContext();
        Hangout.listen(LISTENER);
        Hangout.watch(PEOPLE);
    }

    static void create(Context c) {
        hook(c);
        reset();
        if (MediaStart.newParty(MediaStart.gameUp())) new Store(c).mediaOff(); // (before the call opens: it starts off)
        id = "p" + Lan.secret(8); // (not guessable: an invite-only party's id is not a way in either, TG-D1)
        host = Hangout.me();
        hosting = true;
        members.add(host);
        asKey = Hangout.myKey();
        stay(c);
        DebugLog.add(c, DebugLog.EVENT, "Party: started");
    }

    /** The party keeps the hangout, and Yosemite Arcade running (the TV's Home button), until it is over. */
    private static void stay(Context c) {
        Store.Server s = new Store(c).active();
        // a hangout that is up is kept as it is: starting it again would drop what is sent right after (the first invite)
        Hangout.hold(c, Party.class, Hangout.on() || s == null ? null : Library.known(s));
        PartyService.update(c);
        MAIN.removeCallbacks(ALONE);
        MAIN.postDelayed(ALONE, ALONE_CHECK_MS);
    }

    // ---- a party nobody else is in ends by itself (review S14: it kept a phone's service, socket and a request a
    // minute going for days in a pocket) ----

    /** How long a party may go with nobody else in it and no game before it ends by itself. */
    static final long ALONE_MS = 2 * 60 * 60_000L;
    private static final long ALONE_CHECK_MS = 60_000;
    private static long aloneSince; // elapsedRealtime; 0: someone else is in it, or a game is on

    private static final Runnable ALONE = () -> {
        if (id == null) return;
        long now = android.os.SystemClock.elapsedRealtime();
        aloneSince = aloneSince(aloneSince, !others().isEmpty() || game != null || inGame, now);
        if (endsAlone(aloneSince, now)) {
            if (app != null) DebugLog.add(app, DebugLog.EVENT, "Party: nobody else in it for 2 hours: ended by itself");
            toast("Party ended: nobody else was in it for 2 hours.");
            leave();
            return;
        }
        Party.MAIN.postDelayed(Party.ALONE, ALONE_CHECK_MS);
    };

    /** When the party has been alone since (0: it isn't), from the last value and whether anyone or a game is in it. */
    static long aloneSince(long since, boolean company, long now) {
        return company ? 0 : since == 0 ? now : since;
    }

    /** It has been alone ALONE_MS or more. Plain logic. */
    static boolean endsAlone(long since, long now) {
        return since > 0 && now - since >= ALONE_MS;
    }

    /** The party is over for this TV. */
    private static void over() {
        boolean was = id != null;
        String pid = id;
        reset();
        if (!was) return;
        Notify.partyOver(app, pid); // (a phone: its party notifications go)
        missedGame = false;
        PartyCall.end();
        Hangout.release(Party.class);
        Context c = app;
        if (c != null) PartyService.update(c);
    }

    /** Accepting an invite: the host's TV adds us and sends the party. */
    static void join(Context c, String pid, String from) {
        JSONObject listed = from == null ? null : openParties.get(from.toLowerCase(java.util.Locale.ROOT));
        String key = listed == null ? "" : listed.optString("fromKey");
        join(c, pid, from, listedHostKey(listed == null ? null : listed.optString("pid"), key, Hangout.alive(key), pid));
    }

    /**
     * The host's connection for a join that names none (an open party picked from the list, a game's end card, a
     * notification): the one its open-party listing came from, while that listing is this party's and the connection
     * is still here. Without it the first party-state under the host's name, a copied name's too, was taken for the
     * host's (review 2026-12-26, 7). "" when not known: then the first party-state says.
     */
    static String listedHostKey(String listedPid, String listedKey, boolean listedAlive, String pid) {
        if (pid == null || pid.isEmpty() || !pid.equals(listedPid)) return "";
        return listedKey != null && !listedKey.isEmpty() && listedAlive ? listedKey : "";
    }

    /** The same for an invite: the connection it came from, when the host itself sent it and is still on it. */
    static String inviteHostKey(String host, String from, String fromKey) {
        return host != null && host.equalsIgnoreCase(from) && fromKey != null && Hangout.alive(fromKey) ? fromKey : "";
    }

    /** fromKey: the host's connection, when the invite came from it (RomM named it): only it speaks for the party. */
    static void join(Context c, String pid, String from, String fromKey) {
        hook(c);
        reset();
        if (MediaStart.newParty(MediaStart.gameUp())) new Store(c).mediaOff();
        id = pid;
        host = from;
        hosting = false;
        hostKey = fromKey == null ? "" : fromKey;
        members.add(from);
        members.add(Hangout.me());
        stay(c);
        rejoin(); // (not in the hangout this moment: sent as soon as we are, see people())
        DebugLog.add(c, DebugLog.EVENT, "Party: joined " + from + "'s party");
        MAIN.removeCallbacks(PEOPLE);
        MAIN.post(PEOPLE); // a host who isn't there (an old invite): the party ends by itself after the usual wait
    }

    /** Host: open the party to everyone on Yosemite Arcade, or back to invite only. */
    static void setOpen(boolean on) {
        if (!hosting || id == null) return;
        if (!on && open) closedAd();
        open = on;
        lastAd = 0;
        advertise();
        state();
        touch();
    }

    private static long lastAd;
    private static final Runnable AD = Party::advertise;

    /** Host of an open party: tells everyone in the hangout it's there (now, then every minute). */
    private static void advertise() {
        MAIN.removeCallbacks(AD);
        if (!hosting || id == null || !open) return;
        long now = System.currentTimeMillis();
        if (now - lastAd < 10_000) { MAIN.postDelayed(AD, 10_000 - (now - lastAd)); return; }
        lastAd = now;
        try {
            JSONObject m = new JSONObject().put("pid", id).put("host", host).put("count", members.size());
            if (next != null) m.put("next", next.optString("rom_name"));
            if (game != null) m.put("playing", game.optString("rom_name"));
            Hangout.sendEach("party-open", m); // privately to each: RomM names us as its host (Kinds)
        } catch (Exception ignored) { }
        MAIN.postDelayed(AD, 60_000);
    }

    private static void closedAd() {
        try { Hangout.sendEach("party-closed", new JSONObject().put("pid", id)); } catch (Exception ignored) { }
    }

    /** Open parties others are hosting (not ours, not hidden people's), newest first. */
    static List<JSONObject> openList() {
        List<JSONObject> out = new ArrayList<>();
        long now = System.currentTimeMillis();
        for (java.util.Iterator<JSONObject> it = openParties.values().iterator(); it.hasNext(); ) {
            JSONObject p = it.next();
            if (now - p.optLong("at") > 150_000 || !Hangout.online(p.optString("host"))) { it.remove(); continue; }
            if (p.optString("pid").equals(id) || Hangout.hidden(p.optString("host"))) continue;
            out.add(0, p);
        }
        return out;
    }

    /**
     * Joining another party from an offer (an invite card, Play together, an open party): already in that one, its
     * screen; in another, the person is asked first (a host's leaving ends it for everyone). join does the joining.
     */
    static void switchTo(Activity a, String pid, String partyHost, Runnable join) {
        if (pid != null && pid.equals(id)) { a.startActivity(screen(a)); return; }
        if (!in()) { join.run(); return; }
        Dlg.confirm(a, hosting ? "End your party and join " + partyHost + "’s?" : "Leave your party and join " + partyHost + "’s?",
                hosting ? "Your party ends for everyone in it." : "Your party goes on without you.", "Stay", "Join", false, () -> { leave(); join.run(); });
    }

    /** Join an open party (no invite needed). */
    static void joinOpen(Context c, JSONObject p) {
        if (in()) leave();
        join(c, p.optString("pid"), p.optString("host"));
    }

    /**
     * Before something that changes who this TV is (profile switch, sign out, another server, reset): a party can't
     * come along. The host is told it ends the party for everyone, a member that they leave it; then runs only when
     * they say so (leaving is the caller's job, or happens by itself: see Profiles.sync). Not in a party: runs now.
     * doing: "Switching to Sam" (the sentence's subject), verb: "switch" (the button: "End party · switch").
     * Returns the question when one was shown (null: it ran at once).
     */
    static Dlg askFirst(Activity a, String doing, String verb, final Runnable then) {
        if (!in()) { then.run(); return null; }
        if (hosting) {
            return Dlg.confirm(a, "End the party for everyone?",
                    "You're hosting a party. " + doing + " ends it for everyone in it: they go back to their own "
                            + "screens and the party is gone.",
                    "Stay", "End party  ·  " + verb, true, then);
        } else {
            return Dlg.confirm(a, "Leave the party?",
                    "You're in a party. " + doing + " takes you out of it; it goes on without you.",
                    "Stay", "Leave  ·  " + verb, true, then);
        }
    }

    static void leave() {
        if (id == null) return;
        if (hosting && open) closedAd();
        if (hosting) {
            List<String> told = toldOfTheEnd(others(), invited, Hangout.me());
            // off the hangout this moment (the server is slow or away): the end is said when we are back, or the
            // members wait out the grace and the invited keep an invite to nothing (review 2026-12-26, 15)
            if (owesEnd(hosting, Hangout.on()) && !told.isEmpty()) {
                endOwedPid = id; endOwedTo = new ArrayList<>(told); endOwedAt = System.currentTimeMillis();
                Hangout.watch(END_OWED);
            } else to(told, "party-end", null);
        }
        else to(host, "party-leave", null);
        if (app != null) DebugLog.add(app, DebugLog.EVENT, hosting ? "Party: ended by us" : "Party: left");
        over();
        touch();
    }

    // a party ended by its host while off the hangout: who still has to hear it (main thread)
    private static String endOwedPid;
    private static List<String> endOwedTo;
    private static long endOwedAt;
    private static final Runnable END_OWED = Party::sayOwedEnd;

    /** Whether an end has to wait for the hangout: only a host's, and only while this device is off it. */
    static boolean owesEnd(boolean hosting, boolean on) { return hosting && !on; }

    /** An owed end is still worth saying for ten minutes; after that everyone's own wait has ended the party there. */
    static boolean owedStill(long since, long now) { return now - since < 10 * 60_000L; }

    private static void sayOwedEnd() {
        if (endOwedPid == null) { Hangout.unwatch(END_OWED); return; }
        boolean still = owedStill(endOwedAt, System.currentTimeMillis());
        if (still && !Hangout.on()) return; // (asked again at the next change in the hangout)
        if (still) {
            try { Hangout.send("party-end", new JSONObject().put("pid", endOwedPid), endOwedTo); } catch (Exception ignored) { }
            if (app != null) DebugLog.add(app, DebugLog.EVENT, "Party: back in the hangout, said the party ended");
        }
        forgetOwedEnd();
    }

    /** Another person or server: an end owed as the last one is not said as this one. */
    static void forgetOwedEnd() { endOwedPid = null; endOwedTo = null; endOwedAt = 0; Hangout.unwatch(END_OWED); }

    /**
     * Who the host tells that the party ended: everyone in it, and the people invited who never came in (or left).
     * Their invite would say "Join" for hours otherwise, with nothing to join.
     */
    static List<String> toldOfTheEnd(List<String> others, java.util.Collection<String> invited, String me) {
        List<String> out = new ArrayList<>(others);
        for (String n : invited) {
            boolean have = me != null && n.equalsIgnoreCase(me);
            for (String o : out) have |= o.equalsIgnoreCase(n);
            if (!have) out.add(n);
        }
        return out;
    }

    private static boolean synced; // a member: the host's first party-state arrived

    private static void reset() {
        synced = false;
        aloneSince = 0;
        MAIN.removeCallbacks(ALONE);
        invited.clear();
        MAIN.removeCallbacks(NO_ANSWER);
        touched = false;
        id = null;
        host = "";
        hosting = false;
        members.clear();
        ready.clear();
        phones.clear();
        hostSeats.clear();
        next = null;
        game = null;
        suggested.clear();
        chat.clear();
        missing.clear();
        conns.clear();
        at.clear();
        doubt.clear();
        dropped.clear();
        cameBackAt = 0;
        hostKey = "";
        endFrom = "";
        joinedLater.clear();
        owed.clear();
        owedFrom = 0;
        lastInvitedAt = 0;
        MAIN.removeCallbacks(OWED);
        asKey = "";
        open = false;
        MAIN.removeCallbacks(AD);
    }

    private static boolean touched; // something was done with this party (an invite, a line, a game, opening it)

    /** A party its host only looked at: alone, nothing invited, said or picked. Leaving the screen ends it. */
    static boolean untouched() { return id != null && hosting && !touched && members.size() == 1 && next == null && game == null && !open; }

    /** False: nothing went (no party, or a moment between connections, which it says itself). */
    static boolean invite(List<String> names) {
        if (id == null || names.isEmpty()) return false;
        touched = true;
        if (!Hangout.on()) { // between connections (SA-D2): it goes by itself once we are back (owed)
            for (String n : names) if (!owes(n)) owed.add(n);
            toast("Reconnecting to the others. The invite goes as soon as you're back.");
            return false;
        }
        allow(names); // (before the invite: the host knows them by the time they say yes)
        try { to(names, "party-invite", new JSONObject().put("host", host)); } catch (Exception ignored) { } // anyone in it may invite
        lastInvited = new ArrayList<>(names);
        lastInvitedAt = System.currentTimeMillis();
        return true;
    }

    // Invites that didn't go, or went into a connection that was lost in the same moment (RomM recycles a worker: the
    // invite of 2026-12-25 16:22 never arrived and nothing said so). They go once this device is back and that person
    // has a connection that spoke since the loss (the same recycle often takes both, and theirs may come back later
    // than ours: sent sooner, it reaches only the dead one RomM still lists). After a minute it goes regardless.
    private static final List<String> owed = new ArrayList<>(); // main thread
    private static List<String> lastInvited = new ArrayList<>();
    private static long lastInvitedAt;
    static final long OWED_WAIT_MS = 4000, OWED_STEP_MS = 2000, OWED_LAST_MS = 60_000, LOST_WITH_MS = 5000;
    private static long owedFrom; // main thread: when we were back with invites owed

    /** Plain rule (tested): an owed invite goes when that person was heard since the loss and we are a few seconds
     *  back, or as a last try after a minute. `waited`: since we were back. */
    static boolean owedGoes(boolean heardSince, long waited) { return heardSince && waited >= OWED_WAIT_MS || waited >= OWED_LAST_MS; }

    private static boolean owes(String n) {
        for (String o : owed) if (o.equalsIgnoreCase(n)) return true;
        return false;
    }

    /** Plain rule (tested): an invite sent at `sent` went down with a connection lost at `lost` (0: none lost). */
    static boolean lostWith(long sent, long lost) { return lost > 0 && sent > 0 && sent <= lost && lost - sent <= LOST_WITH_MS; }

    private static final Runnable OWED = Party::owedNow;

    private static void owedNow() {
        if (id == null || owed.isEmpty() || !Hangout.on()) return; // (still away: people() comes again when back)
        long waited = System.currentTimeMillis() - owedFrom, lost = Hangout.lostAt();
        List<String> names = new ArrayList<>();
        for (String n : owed) if (owedGoes(Hangout.heardSince(n, lost), waited)) names.add(n);
        if (!names.isEmpty()) {
            owed.removeAll(names);
            allow(names);
            try { to(names, "party-invite", new JSONObject().put("host", host)); } catch (Exception ignored) { }
            if (app != null) DebugLog.add(app, DebugLog.EVENT, "Party: sent " + names.size() + " invite" + (names.size() == 1 ? "" : "s") + " that waited for the connection");
        }
        if (!owed.isEmpty()) MAIN.postDelayed(OWED, OWED_STEP_MS); // (their connection isn't back yet)
    }

    /** Back in the hangout (people()): what is owed goes, and so does an invite the lost connection took with it. */
    private static void sendOwed() {
        if (lostWith(lastInvitedAt, Hangout.lostAt())) {
            for (String n : lastInvited) if (!owes(n) && !has(n)) owed.add(n);
            lastInvitedAt = 0;
        }
        if (owed.isEmpty()) return;
        if (owedFrom == 0 || owedFrom < Hangout.lostAt()) owedFrom = System.currentTimeMillis();
        MAIN.removeCallbacks(OWED);
        MAIN.postDelayed(OWED, OWED_STEP_MS);
    }

    // ---- who may come in -------------------------------------------------------------------------
    // An open party takes anyone; an invite-only one takes the people invited (by anyone in it), the people who
    // played the party's game with us, and members back after a drop. The host keeps the list: a member who invites
    // tells the host (party-invited), and the host says no to anyone else (party-refused). Review 2026-12-08, TG-D1.

    /** Host: lower-case names that may join while the party is invite-only. */
    private static final Set<String> invited = new HashSet<>();
    private static final int MAX_INVITED = 64;

    /** These people may join (an invite, or a game played together). A member tells the host. Main thread. */
    static void allow(java.util.Collection<String> names) {
        if (id == null || names == null || names.isEmpty()) return;
        if (hosting) { for (String n : names) admit(n); return; }
        try { to(host, "party-invited", new JSONObject().put("names", new JSONArray(names))); } catch (Exception ignored) { }
    }

    private static void admit(String n) {
        if (n == null || n.trim().isEmpty() || n.length() > 64 || invited.size() >= MAX_INVITED) return;
        invited.add(n.trim().toLowerCase(java.util.Locale.ROOT));
    }

    /** Host: may this person (not in the party) join it now? */
    static boolean mayJoin(String n) {
        if (open) return true;
        String k = n.toLowerCase(java.util.Locale.ROOT);
        if (invited.contains(k)) return true;
        for (String d : dropped.keySet()) if (d.equalsIgnoreCase(n)) return true; // (back after a drop)
        return false;
    }

    /** False: the line went nowhere (no party, or a moment between connections, which it says itself). */
    static boolean say(String text) {
        if (id == null || text.isEmpty()) return false;
        text = ChatLog.cut(text); // (every way in: the party screen, the chat screen, a game's chat, a notification)
        if (!Hangout.on() && !others().isEmpty()) { // a moment between connections: it would go nowhere (SA-D2)
            toast("Not sent: reconnecting to the others. Try again in a moment.");
            return false;
        }
        touched = true;
        addChat(Hangout.me(), text);
        Phones.partyChat(Hangout.me(), text);
        try { to(others(), "party-chat", new JSONObject().put("text", text)); } catch (Exception ignored) { }
        touch();
        return true;
    }

    /** A phone that is a controller on this TV wrote in its chat between games: the party reads it under the
     *  phone player's name (the phones here already have it from the phone page). Main thread. */
    static void sayFromPhone(String name, String text) {
        if (id == null || text.isEmpty()) return;
        touched = true;
        shout(phoneName(name), text);
        try { to(others(), "party-chat", new JSONObject().put("text", text).put("by", name)); } catch (Exception ignored) { }
        touch();
    }

    /**
     * Someone in the party's game who isn't in the party (a phone on the stream server's page, a guest who came by
     * link) wrote in the game's chat: the host's TV passes it on to the party under their name. Main thread.
     */
    static void sayFromRoom(String name, String text) {
        if (id == null || text.isEmpty()) return;
        String n = clip(name);
        if (n.isEmpty()) return;
        touched = true;
        shout(n, text);
        Phones.partyChat(n, text);
        try { to(others(), "party-chat", new JSONObject().put("text", text).put("in", n)); } catch (Exception ignored) { }
        touch();
    }

    /** A name as the party's chat shows it: one line, at most 24 characters. */
    private static String clip(String name) {
        String n = Romm.plainName(name);
        return n.length() > 24 ? n.substring(0, 24) : n;
    }

    /** How a phone player is named in the party's chat. */
    static String phoneName(String name) {
        String n = Romm.plainName(name);
        return (n.length() > 24 ? n.substring(0, 24) : n) + " (phone)";
    }

    static boolean isReady(String name) { return ready.contains(name.toLowerCase(java.util.Locale.ROOT)); }

    static void setReady(boolean on) {
        if (id == null) return;
        String me = Hangout.me().toLowerCase(java.util.Locale.ROOT);
        if (on) ready.add(me); else ready.remove(me);
        if (hosting) state();
        else try { to(host, "party-ready", new JSONObject().put("on", on)); } catch (Exception ignored) { }
        touch();
    }

    /** Host: the game up next (it leaves the suggestions). */
    static void pick(Library.Game g) {
        if (!hosting) return;
        try {
            next = new JSONObject().put("rom_id", g.id).put("rom_name", g.name).put("platform", g.platform)
                    .put("console", g.platformName).put("cover", g.cover);
            JSONObject was = suggestion(g.id);
            if (was != null && was.optJSONArray("by") != null) next.put("by", was.optJSONArray("by")); // whose idea it was
        } catch (Exception ignored) { }
        for (java.util.Iterator<JSONObject> it = suggested.iterator(); it.hasNext(); ) if (it.next().optInt("rom_id") == g.id) it.remove();
        ready.clear(); // a new game: everyone says again whether they're ready
        state();
        touch();
    }

    /** Anyone: suggest a game. It goes on the party's Suggested list (and in the chat); the host picks from it. */
    static void suggest(Library.Game g) {
        if (id == null) return;
        touched = true;
        if (hosting) { addSuggestion(g.id, g.name, g.platform, g.platformName, g.cover, Hangout.me()); state(); touch(); return; }
        boolean again = suggestedBy(g.id, Hangout.me());
        try {
            to(host, "party-suggest", new JSONObject().put("rom_id", g.id).put("rom_name", g.name).put("platform", g.platform)
                    .put("console", g.platformName).put("cover", g.cover));
        } catch (Exception ignored) { }
        if (!again && !isSuggested(g.id)) say("How about " + g.name + "?"); // (a game already on the list: just one more for it)
        else if (!again) say("I'm in for " + g.name + " too");
    }

    /** From the library (a cover's menu, the game page): what choosing this game for the party says, or null when
     *  there's nothing to do (not in a party, not streamed, already up next, already suggested by us). */
    static String libraryLabel(Library.Game g) {
        if (id == null || g == null || !Library.isStreamed(g.platform)) return null;
        if (next != null && next.optInt("rom_id") == g.id) return null;
        if (hosting) return "Up next for the party";
        if (suggestedBy(g.id, Hangout.me())) return null;
        return isSuggested(g.id) ? "Suggest to the party (me too)" : "Suggest to the party";
    }

    /** Host, from the library: this game can start for the whole party right now (no party game running). */
    static boolean canStartNow(Library.Game g) {
        return id != null && hosting && game == null && g != null && Library.isStreamed(g.platform);
    }

    /** Host: put it up next and start it for everyone at once (the others follow by themselves). */
    static void startNow(android.app.Activity a, Library.Game g) {
        if (!canStartNow(g)) return;
        pick(g);
        start(a);
    }

    /** "everyone in the party joins" / "just you so far": what starting now means. */
    static String startNote() {
        int others = members.size() - 1;
        return others <= 0 ? "just you in the party so far" : others == 1 ? "1 other joins by themselves" : others + " others join by themselves";
    }

    /** The library's "Suggest to the party" / "Up next for the party". */
    static void fromLibrary(android.app.Activity a, Library.Game g) {
        if (libraryLabel(g) == null) return;
        if (hosting) { pick(g); Toasts.show(a, g.name + " is up next for the party", Toasts.OK, 3000); }
        else { suggest(g); Toasts.show(a, "Suggested " + g.name + " to " + host + ": they pick the next game", Toasts.OK, 3500); }
    }

    /** The suggestion for this game, or null. */
    static JSONObject suggestion(int romId) {
        for (JSONObject o : suggested) if (o.optInt("rom_id") == romId) return o;
        return null;
    }

    static boolean isSuggested(int romId) { return suggestion(romId) != null; }

    static boolean suggestedBy(int romId, String name) {
        JSONObject o = suggestion(romId);
        JSONArray by = o == null ? null : o.optJSONArray("by");
        for (int i = 0; by != null && i < by.length(); i++) if (by.optString(i).equalsIgnoreCase(name)) return true;
        return false;
    }

    /** Host: one more name for a game on the list (it moves to the front), or a new entry. */
    private static void addSuggestion(int romId, String name, String platform, String console, String cover, String who) {
        if (romId <= 0 || (next != null && next.optInt("rom_id") == romId)) return; // (already up next)
        try {
            JSONObject o = suggestion(romId);
            if (o == null) {
                o = new JSONObject().put("rom_id", romId).put("rom_name", name).put("platform", platform)
                        .put("console", console).put("cover", cover).put("by", new JSONArray());
            } else suggested.remove(o);
            suggested.add(0, o); // (first: suggestedBy reads the list)
            if (!suggestedBy(romId, who)) o.optJSONArray("by").put(who);
            while (suggested.size() > MAX_SUGGESTED) suggested.remove(suggested.size() - 1);
        } catch (Exception ignored) { }
    }

    /** "Alex" / "Alex and Sam" / "Alex, Sam and 2 more": who suggested it. */
    static String byLine(JSONObject o) {
        JSONArray by = o == null ? null : o.optJSONArray("by");
        List<String> n = new ArrayList<>();
        for (int i = 0; by != null && i < by.length(); i++) n.add(by.optString(i).equalsIgnoreCase(Hangout.me()) ? "you" : by.optString(i));
        if (n.isEmpty()) return "";
        if (n.size() == 1) return n.get(0);
        if (n.size() == 2) return n.get(0) + " and " + n.get(1);
        return n.get(0) + ", " + n.get(1) + " and " + (n.size() - 2) + " more";
    }

    /** A suggestion as a game for the covers. */
    static Library.Game gameOf(JSONObject o) {
        Library.Game g = new Library.Game();
        g.id = o.optInt("rom_id");
        g.name = o.optString("rom_name");
        g.platform = o.optString("platform");
        g.platformName = o.optString("console");
        g.cover = o.optString("cover");
        return g;
    }

    /** Host: start the game up next, open to others; the others follow once it runs (StreamActivity calls started()). */
    static void start(Activity a) {
        if (!hosting || next == null) return;
        Store.Server s = new Store(a).active();
        String base = s == null ? null : Library.known(s);
        if (base == null) return;
        a.startActivity(Library.streamIntent(a, s, next.optInt("rom_id"), base)
                .putExtra(StreamActivity.EXTRA_OPEN, true).putExtra(StreamActivity.EXTRA_PARTY, true));
    }

    /** Host: our game runs and can be joined now. */
    static void started(int romId, String name, String platform, String container) {
        if (!hosting || id == null) return;
        try {
            game = new JSONObject().put("rom_id", romId).put("rom_name", name).put("platform", platform)
                    .put("container", container).put("host", Hangout.me());
        } catch (Exception ignored) { }
        inGame = true;
        state();
        touch();
    }

    /**
     * A guest's game screen holds the party's game hooks (inGame, gameOver) while it runs, and only that screen lets
     * go of them: a "Try again" starts the next screen before the last one is destroyed, and the last one used to
     * clear the new one's hooks and switch the party call back on beside the game (review 2026-12-08, SS-D1, SS-C2).
     */
    private static Object gameScreen;

    static void gameScreenIn(Object screen, Runnable over) {
        gameScreen = screen;
        gameOver = over;
        inGame = true;
    }

    /** That screen goes (or leaves the party): out of the game, unless another screen holds the hooks now. */
    static void gameScreenOut(Object screen) {
        if (gameScreen != screen) return;
        gameScreen = null;
        gameOver = null;
        leftGame();
    }

    /** This TV is out of the party's game (its game screen went away, which is after the next screen showed): the
     *  party call takes over again. */
    static void leftGame() {
        inGame = false;
        PartyCall.refresh();
    }

    /** Host: our game ended: everyone back to the party. */
    static void ended() {
        leftGame();
        if (!hosting || id == null || game == null) return;
        game = null;
        ready.clear();
        state();
        touch();
    }

    /** The running game as the library's "someone is playing" entry, or null. */
    static LibraryActivity.Playing playing() {
        JSONObject g = game;
        if (g == null) return null;
        LibraryActivity.Playing p = new LibraryActivity.Playing();
        p.host = g.optString("host");
        p.game = g.optString("rom_name");
        p.romId = g.optInt("rom_id");
        p.platform = g.optString("platform");
        p.container = g.optString("container");
        p.joinable = true;
        p.streamed = true;
        return p;
    }

    /** Into the party's running game (from the party screen, or by itself when the host starts it). */
    static void follow(Activity a) {
        LibraryActivity.Playing p = playing();
        if (p == null || !Ui.alive(a) || inGame) return;
        Store.Server s = new Store(a).active();
        String base = s == null ? null : Library.known(s);
        if (base == null) return;
        inGame = true;
        PartyCall.refresh(); // the game's room carries voices and cameras now
        if (missedGame) { missedGame = false; PartyService.say(a, ""); }
        PlayingWatch.join(a, p, base, true);
    }

    // ---- messages -------------------------------------------------------------------------------

    private static boolean message(String type, String from, JSONObject m) {
        if ("game-over".equals(type)) {
            // the party's game moved to another of my devices (game-moved) and that one ended it: the party's game is
            // over here too ("Start for everyone" again). Game screens still take the message.
            JSONObject g = game;
            if (hosting && id != null && g != null && !inGame && from.equalsIgnoreCase(Hangout.me())
                    && m.optInt("rom_id") == g.optInt("rom_id")) ended();
            return false;
        }
        if (!type.startsWith("party-") || "party-invite".equals(type)) return false;
        String pid = m.optString("pid");
        if ("party-open".equals(type) || "party-closed".equals(type)) { // open parties, listed for everyone
            String k = from.toLowerCase(java.util.Locale.ROOT);
            if ("party-open".equals(type)) {
                try {
                    JSONObject p = new JSONObject(m.toString()).put("host", from).put("at", System.currentTimeMillis());
                    // the listing under a name stays its first connection's while that one is here (a copied name
                    // can't put its own party in the host's place: review 2026-12-26, 7)
                    JSONObject known = openParties.get(k);
                    String knownKey = known == null ? "" : known.optString("fromKey");
                    if (!takesOver(knownKey, m.optString("fromKey"), Hangout.alive(knownKey))) return true;
                    openParties.put(k, p);
                    if (!pid.equals(id)) PlayingWatch.partyOpened(p); // (a card the first time this party is heard of)
                } catch (Exception ignored) { }
            } else {
                JSONObject was = openParties.get(k);
                if (was != null && was.optString("pid").equals(pid)) openParties.remove(k);
            }
            Listeners.run(openChanged);
            return true;
        }
        if (id == null || !id.equals(pid)) {
            if ("party-join".equals(type)) { // that party of ours is over
                try { Hangout.send("party-end", new JSONObject().put("pid", pid), from); } catch (Exception ignored) { }
            }
            if ("party-end".equals(type) && app != null) { // invited, not in it: that invite has nothing to join any more
                TogetherData.partyOver(app, pid, from);
                Notify.inviteOver(app, pid, from);
            }
            if ("party-state".equals(type) && listsMe(m)) { // a party we aren't in (any more: Yosemite Arcade restarted) still lists us
                // ("stray": not a goodbye. Another device signed in as the same person may be the one in the party.)
                try { Hangout.send("party-leave", new JSONObject().put("pid", pid).put("stray", true), from); } catch (Exception ignored) { }
            }
            return true;
        }
        // who may send each kind (Kinds): a member, our host, or someone the party is open to
        if (!Kinds.partySenderOk(type, has(from), !hosting && from.equalsIgnoreCase(host), hosting && mayJoin(from))) {
            if ("party-join".equals(type) && hosting) {
                try { Hangout.send("party-refused", new JSONObject().put("pid", pid), from); } catch (Exception ignored) { }
                if (app != null) DebugLog.add(app, DebugLog.EVENT, "Party: said no to a join (not invited)");
            }
            return true;
        }
        // a member's word counts only from the connection they are in the party from (rule 11): another one under
        // their name (a copied name, another device of theirs) speaks for nobody (review 2026-12-26, 1)
        if (memberWord(type)) {
            String known = from.equalsIgnoreCase(host) && !hosting ? hostKey : at.get(from.toLowerCase(java.util.Locale.ROOT));
            if (!speaksFor(known, m.optString("fromKey"), Hangout.alive(known))) {
                Hangout.probe(known);
                if (app != null) DebugLog.add(app, DebugLog.EVENT, "Party: a " + type + " under a member's name came from another connection than theirs; ignored");
                return true;
            }
        }
        switch (type) {
            case "party-invited": // a member invited people: they may come in
                if (!hosting) return true;
                JSONArray ns = m.optJSONArray("names");
                for (int i = 0; ns != null && i < ns.length() && i < 16; i++) admit(ns.optString(i));
                return true; // (nothing to redraw)
            case "party-refused":
                if (hosting || !hostSays(m.optString("fromKey"))) return true;
                if (m.optBoolean("elsewhere")) { // we are in it on another device of ours (or this is our own reconnect: then we stay)
                    if (!synced) endedBy("You're in " + host + "'s party on another device");
                    return true;
                }
                endedBy("You can't join " + host + "'s party: it's invite only");
                return true;
            case "party-join": {
                if (!hosting) return true;
                String fk = m.optString("fromKey"), k = from.toLowerCase(java.util.Locale.ROOT);
                if (!fk.isEmpty() && !takesOver(at.get(k), fk, Hangout.alive(at.get(k)))) {
                    // their connection in the party is still here: another one under their name doesn't replace it
                    // (a copied name, or another device of theirs). It counts once that one is gone (people()).
                    joinedLater.put(k, fk);
                    Hangout.probe(at.get(k)); // (is the known one really still there? gone: people() takes this one)
                    // (said, so a second device of theirs isn't left with "No answer"; their own reconnect ignores it)
                    try { Hangout.send("party-refused", new JSONObject().put("pid", pid).put("elsewhere", true), from); } catch (Exception ignored) { }
                    return true;
                }
                joinedLater.remove(k);
                if (!has(from)) { members.add(from); shout("", from + " joined the party"); } // (else: back after a drop)
                if (!fk.isEmpty()) { // the connection they are in the party from (see people())
                    java.util.Set<String> seen = new java.util.HashSet<>();
                    seen.add(m.optString("fromKey"));
                    conns.put(from.toLowerCase(java.util.Locale.ROOT), seen);
                    movedTo(from, at.put(from.toLowerCase(java.util.Locale.ROOT), m.optString("fromKey")), m.optString("fromKey"));
                    doubt.remove(from.toLowerCase(java.util.Locale.ROOT));
                    missing.remove(from.toLowerCase(java.util.Locale.ROOT));
                }
                state();
                break;
            }
            case "party-leave":
                if (!hosting || !has(from)) return true;
                if (!theirOwn(from, m.optString("fromKey"), m.optBoolean("stray"))) return true;
                remove(from);
                shout("", from + " left the party");
                state();
                break;
            case "party-suggest":
                if (!hosting || !has(from)) return true;
                addSuggestion(m.optInt("rom_id"), m.optString("rom_name"), m.optString("platform"), m.optString("console"),
                        m.optString("cover"), from);
                state();
                break;
            case "party-ready":
                if (!hosting || !has(from)) return true; // (only someone in the party)
                if (m.optBoolean("on")) ready.add(from.toLowerCase(java.util.Locale.ROOT)); else ready.remove(from.toLowerCase(java.util.Locale.ROOT));
                state();
                break;
            case "party-phones": { // a member's TV: the phones that are controllers there
                if (!hosting || !has(from)) return true;
                List<String> theirs = names(m.optJSONArray("names"));
                if (theirs.isEmpty()) phones.remove(from.toLowerCase(java.util.Locale.ROOT));
                else phones.put(from.toLowerCase(java.util.Locale.ROOT), theirs);
                state();
                break;
            }
            case "party-chat": {
                String by = phoneOf(from, m.optString("by")); // written on a phone that is a controller on their TV
                String in = m.optString("in"); // written by someone in the host's game who isn't in the party
                String who = !by.trim().isEmpty() ? phoneName(by) : !in.trim().isEmpty() && from.equalsIgnoreCase(host) ? relayedName(clip(in), has(clip(in))) : from;
                shout(who, m.optString("text"));
                Phones.partyChat(who, m.optString("text"));
                break;
            }
            case "party-call": { // someone's voice / camera call switched on or off
                boolean on = m.optBoolean("on");
                // only the device each member is in the party from (another of theirs, or a copied name, gets no call)
                String theirs = at.get(from.toLowerCase(java.util.Locale.ROOT));
                if (theirs != null && !theirs.isEmpty() && !theirs.equals(m.optString("fromKey"))) { Hangout.probe(theirs); return true; }
                PartyCall.heard(m.optString("fromKey"), from, on);
                if (on && m.optBoolean("ask") && PartyCall.active()) { // they just came: we're on too
                    try { to(from, "party-call", new JSONObject().put("on", true).put("ask", false)); } catch (Exception ignored) { }
                }
                return true; // (nothing to redraw)
            }
            case "party-end":
                if (hosting || !from.equalsIgnoreCase(host)) return true;
                if (!hostSays(m.optString("fromKey"))) return true;
                hostEnded();
                break;
            case "party-state": {
                if (hosting || !from.equalsIgnoreCase(host)) return true;
                // the host's connection: only it speaks for the party. Known once, it changes only when that one is
                // gone (the host's reconnect), never to another connection under the host's name that is here too.
                String fk = m.optString("fromKey");
                if (!takesOver(hostKey, fk, Hangout.alive(hostKey))) { Hangout.probe(hostKey); return true; }
                // the host is on a new connection: a join we sent while it was coming back went to its old one, and
                // nobody says it twice. Without it the host never learns which connection we are on now, takes us
                // for gone after half a minute, and its call to us is never set up again (both dropped at the same
                // moment, seen on two emulators 2026-12-25)
                boolean hostMoved = joinsAgain(hostKey, fk);
                hostKey = fk;
                if (!endFrom.isEmpty()) { // a party-end came before we knew the host's connection: was it from it?
                    boolean ended = endFrom.equals(hostKey);
                    endFrom = "";
                    if (ended) { hostEnded(); break; }
                }
                missing.remove(host.toLowerCase(java.util.Locale.ROOT));
                String sentAs = asKey;
                rejoin(); // (the host should know the connection we're on now)
                if (hostMoved && sentAs.equals(asKey) && !asKey.isEmpty()) to(host, "party-join", null);
                if (m.optBoolean("dropped") && !listsMe(m) && System.currentTimeMillis() - cameBackAt > 20_000) {
                    // the host took us for gone after a connection gap, and we're here: back in (once; else it stands)
                    cameBackAt = System.currentTimeMillis();
                    to(host, "party-join", null);
                    return true;
                }
                if (!synced) { // not in yet: is the one the host has under our name another device of ours, still here?
                    JSONObject ks = m.optJSONObject("keys");
                    String theirs = ks == null ? "" : ks.optString(Hangout.me().toLowerCase(java.util.Locale.ROOT), ks.optString(Hangout.me()));
                    if (!theirs.isEmpty() && !theirs.equals(Hangout.myKey()) && Hangout.alive(theirs)) {
                        endedBy("You're in " + host + "'s party on another device");
                        return true;
                    }
                }
                read(m);
                break;
            }
            default:
                return true;
        }
        touch();
        return true;
    }

    /** A member: the host ended the party. */
    private static void hostEnded() {
        if (app != null) TogetherData.partyOver(app, id); // its invite leaves the inbox: nothing to join any more
        endedBy("The party ended");
        if (gameOver != null) gameOver.run();
    }

    /** The party ended by itself (not by us): over, and said once, by a phone's notification or else a toast. */
    private static void endedBy(String why) {
        String pid = id, h = host;
        over();
        if (Notify.partyEnded(app, pid, h, why)) { if (app != null) DebugLog.add(app, DebugLog.EVENT, "Party: " + why); }
        else toast(why);
    }

    // ---- one person, several devices -------------------------------------------------------------
    // Messages go to a name, so every device signed in as that person gets them, also one that isn't in the party.
    // What such a device answers ("I'm not in that party", "that party is over") must not count for the device
    // that is in it. So the host knows each member by the connection they joined from, and a member knows the
    // host's connection; both say again when their own connection changes (a reconnect gets a new one).

    // member -> their connection in the party (the host's own list; a member's copy comes with each party-state)
    private static final java.util.Map<String, String> at = new java.util.HashMap<>();
    private static final java.util.Map<String, String> doubt = new java.util.HashMap<>(); // host: member -> a connection that said "not in it"
    private static String hostKey = ""; // a member: the host's connection ("" until the invite or first party-state names it)
    private static String endFrom = ""; // a member: a party-end that came before the host's connection was known
    /** Host: member -> a newer connection under their name, waiting until the one in the party is gone. */
    private static final java.util.Map<String, String> joinedLater = new java.util.HashMap<>();
    private static String asKey = "";   // our own connection as the others know it
    private static final long DOUBT_MS = 8000;
    /** Host: people dropped for being gone (name as shown -> told while here). They hear it when they are back. */
    private static final java.util.Map<String, Boolean> dropped = new java.util.HashMap<>();
    private static long cameBackAt; // a member: when we last asked back in after being dropped

    /** Host: a member we dropped for being gone, who is here (again), hears it; their device asks back in. */
    private static void tellDropped() {
        for (String n : new ArrayList<>(dropped.keySet())) {
            if (has(n)) { dropped.remove(n); continue; }
            boolean here = Hangout.online(n);
            if (here && !dropped.get(n)) {
                try { to(n, "party-state", new JSONObject().put("members", new JSONArray(members)).put("dropped", true)); } catch (Exception ignored) { }
            }
            dropped.put(n, here);
        }
    }

    /** A member: tells the host the connection we're in the party from (at the start, and after a reconnect). */
    private static void rejoin() {
        String mine = Hangout.myKey();
        if (hosting || id == null || mine.isEmpty() || mine.equals(asKey)) return;
        asKey = mine;
        to(host, "party-join", null);
        if (!synced) { MAIN.removeCallbacks(NO_ANSWER); MAIN.postDelayed(NO_ANSWER, ANSWER_MS); }
    }

    /** A first join the host never answered (no party, a host who isn't hosting it, a lost message): we don't sit
     *  in a party that isn't there (TG-D8). A host who is gone altogether is people()'s, after its usual wait. */
    private static final long ANSWER_MS = 20_000;
    private static final Runnable NO_ANSWER = () -> {
        if (id == null || hosting || synced || !Hangout.online(host)) return;
        if (app != null) TogetherData.partyOver(app, id); // (its invite stops offering Join: nothing answers there)
        endedBy("No answer from " + host + "'s party");
    };

    /** The phone name a party line says it was written on, when it is one of that member's phones; else "". */
    private static String phoneOf(String member, String by) {
        if (by == null || by.trim().isEmpty()) return "";
        for (String p : phonesOf(member)) if (p.equalsIgnoreCase(by.trim())) return by.trim();
        return "";
    }

    /** Host: is this "left the party" from the device that is in it? stray: an answer to our party-state. */
    private static boolean theirOwn(final String name, final String fromKey, boolean stray) {
        final String k = name.toLowerCase(java.util.Locale.ROOT), theirs = at.get(k);
        if (theirs == null || theirs.equals(fromKey)) return true;
        if (Hangout.alive(theirs)) { Hangout.probe(theirs); return false; } // another device of theirs; the one in the party is still here
        if (!stray) return true;                 // they pressed Leave (on a connection newer than the one we knew)
        // Their connection is gone and another one of theirs isn't in the party: a restart (they are out), or the
        // same moment's reconnect of the device that is in (its party-join is on the way). Wait and see.
        final String pid = id;
        doubt.put(k, fromKey);
        MAIN.postDelayed(() -> {
            if (!hosting || pid == null || !pid.equals(id) || !fromKey.equals(doubt.get(k))) return;
            doubt.remove(k);
            String now = at.get(k);
            if (now != null && !now.equals(fromKey) && Hangout.alive(now)) return; // back on a new connection
            if (!has(name)) return;
            remove(name);
            shout("", name + " left the party");
            state();
            touch();
        }, DOUBT_MS);
        return false;
    }

    /** A member: is this "the party ended" from the host's device that runs it? */
    private static boolean hostSays(final String fromKey) {
        if (hostKey.isEmpty()) {
            // the host's connection isn't known yet: the host's only live connection in the hangout counts (RomM
            // may still list a gone one). With more than one, a party-state names the host's (endFrom is checked
            // then); a party that is over sends none, so with none in a few seconds the end stands.
            if (fromKey.isEmpty()) return false;
            if (onlyConnection(liveKeys(Hangout.keysOf(host)), fromKey)) return true;
            endFrom = fromKey;
            final String pid = id;
            MAIN.postDelayed(() -> {
                if (!endStands(pid, id, hosting, hostKey, endFrom, fromKey)) return;
                endFrom = "";
                hostEnded();
                touch();
            }, DOUBT_MS / 2);
            return false;
        }
        // another device of the host's has no such party; if the hosting one is gone too, people() ends it
        return hostKey.equals(fromKey);
    }

    /**
     * A connection that says it is this person's in the party: does it take over from the one known? Yes when
     * none is known yet, it is the same one, or the known one is gone (a reconnect). No while the known one is
     * still here: then it is a copied name or another device of theirs. (Pinning: real proof waits on romm#5850.)
     */
    /** The kinds a member says for themselves (join, leave and call have their own connection rules). */
    static boolean memberWord(String type) {
        return "party-invited".equals(type) || "party-suggest".equals(type) || "party-ready".equals(type)
                || "party-phones".equals(type) || "party-chat".equals(type);
    }

    /**
     * Whether a member's word from this connection counts: from the one they are in the party from, from any while
     * none is known yet, or from a new one once the known one is gone (their reconnect, before its party-join came).
     * Never from a second connection beside the known one, and never from none at all once one is known.
     */
    static boolean speaksFor(String known, String fromKey, boolean knownAlive) {
        if (known == null || known.isEmpty()) return true;
        if (fromKey == null || fromKey.isEmpty()) return false;
        return known.equals(fromKey) || !knownAlive;
    }

    /**
     * The name a line relayed from the host's game shows under: someone in the game who is not in the party. One who
     * calls themselves what a party member is called is marked, so the line is never taken for that member's
     * (review 2026-12-26, 14).
     */
    static String relayedName(String name, boolean isMember) { return isMember ? name + " (in the game)" : name; }

    static boolean takesOver(String known, String fresh, boolean knownAlive) {
        if (fresh == null || fresh.isEmpty()) return known == null || known.isEmpty();
        return known == null || known.isEmpty() || known.equals(fresh) || !knownAlive;
    }

    /** fromKey is the one connection the hangout lists under that name. */
    static boolean onlyConnection(java.util.Set<String> keys, String fromKey) {
        return keys.size() == 1 && keys.contains(fromKey);
    }

    private static java.util.Set<String> liveKeys(java.util.Set<String> keys) {
        java.util.Set<String> out = new java.util.LinkedHashSet<>();
        for (String k : keys) if (Hangout.alive(k)) out.add(k);
        return out;
    }

    /**
     * A party-end that came before the host's connection was known, a few seconds on: it ends the party unless a
     * party-state named the host's connection since (that decided it), another party-end came after it (its own
     * wait decides), or this TV is in another party now.
     */
    static boolean endStands(String pid, String id, boolean hosting, String hostKey, String endFrom, String fromKey) {
        return pid != null && pid.equals(id) && !hosting && hostKey.isEmpty() && !fromKey.isEmpty() && fromKey.equals(endFrom);
    }

    private static boolean listsMe(JSONObject m) {
        JSONArray ms = m.optJSONArray("members");
        for (int i = 0; ms != null && i < ms.length(); i++) if (ms.optString(i).equalsIgnoreCase(Hangout.me())) return true;
        return false;
    }

    /** A member: the host's party as it is now. */
    private static void read(JSONObject m) {
        JSONArray ms = m.optJSONArray("members");
        boolean stillIn = false;
        List<String> now = new ArrayList<>();
        for (int i = 0; ms != null && i < ms.length(); i++) {
            String n = ms.optString(i);
            now.add(n);
            stillIn |= n.equalsIgnoreCase(Hangout.me());
        }
        if (!stillIn) { endedBy("You're no longer in the party"); return; }
        if (synced) { // who came and went since the last state (the first one only fills the list)
            String me = Hangout.me();
            for (String n : now) if (!has(n) && !n.equalsIgnoreCase(me)) shout("", n + " joined the party");
            for (String n : members) {
                boolean still = false;
                for (String x : now) still |= x.equalsIgnoreCase(n);
                if (!still) shout("", n + " left the party");
            }
        }
        synced = true;
        members.clear();
        members.addAll(now);
        ready.clear();
        JSONArray rd = m.optJSONArray("ready");
        for (int i = 0; rd != null && i < rd.length(); i++) ready.add(rd.optString(i).toLowerCase(java.util.Locale.ROOT));
        open = m.optBoolean("open");
        JSONArray said = m.optJSONArray("said");
        if (said != null) {
            List<String[]> theirs = new ArrayList<>();
            for (int i = 0; i < said.length() && i < 8; i++) {
                JSONArray l = said.optJSONArray(i);
                if (l != null && l.length() >= 2) theirs.add(new String[]{clip(l.optString(0)), ChatLog.cut(l.optString(1))});
            }
            for (String[] l : missed(chat, theirs)) addChat(l[0], l[1]); // (quietly: the chat has them, no card each)
        }
        hostPlays = m.optBoolean("hostPlays", true);
        hostSeats.clear();
        if (m.has("hostSeats")) {
            JSONArray hs = m.optJSONArray("hostSeats");
            for (int i = 0; hs != null && i < hs.length() && i < 4; i++) {
                String s = hs.optString(i).replace('\n', ' ').trim();
                hostSeats.add(s.length() > 24 ? s.substring(0, 24) : s);
            }
        } else if (hostPlays) hostSeats.add(""); // (a host on an older version)
        final java.util.Map<String, String> before = new java.util.HashMap<>(at);
        at.clear(); // (a member: everyone's connection in the party, as the host knows it)
        JSONObject ks = m.optJSONObject("keys");
        if (ks != null) for (java.util.Iterator<String> it = ks.keys(); it.hasNext() && at.size() < 16; ) {
            String k = it.next();
            if (has(k)) at.put(k.toLowerCase(java.util.Locale.ROOT), ks.optString(k));
        }
        // someone is in the party from another connection than before (their reconnect): the call goes there now
        for (java.util.Map.Entry<String, String> e : at.entrySet()) {
            String was = before.get(e.getKey());
            if (was != null && !e.getKey().equalsIgnoreCase(Hangout.me())) movedTo(e.getKey(), was, e.getValue());
        }
        phones.clear();
        JSONObject ph = m.optJSONObject("phones");
        if (ph != null) for (java.util.Iterator<String> it = ph.keys(); it.hasNext(); ) {
            String k = it.next();
            List<String> l = names(ph.optJSONArray(k));
            if (!l.isEmpty()) phones.put(k.toLowerCase(java.util.Locale.ROOT), l);
        }
        // the host has our phones wrong (we just came, or it missed a change): tell it; ours are what they are
        String meKey = Hangout.me().toLowerCase(java.util.Locale.ROOT);
        List<String> mine = new ArrayList<>(Phones.players().values());
        List<String> told = phones.get(meKey);
        if (!mine.equals(told == null ? new ArrayList<String>() : told)) {
            try { to(host, "party-phones", new JSONObject().put("names", new JSONArray(mine))); } catch (Exception ignored) { }
        }
        if (mine.isEmpty()) phones.remove(meKey); else phones.put(meKey, mine);
        next = m.optJSONObject("next");
        suggested.clear();
        JSONArray sg = m.optJSONArray("suggested");
        for (int i = 0; sg != null && i < sg.length(); i++) if (sg.optJSONObject(i) != null) suggested.add(sg.optJSONObject(i));
        JSONObject was = game;
        game = m.optJSONObject("game");
        if (game == null && was != null && inGame) { // the host's game ended: our game screen goes too
            leftGame();
            Runnable r = gameOver;
            if (r != null) r.run();
        }
        if (game == null && missedGame) { missedGame = false; PartyService.say(app, ""); }
        if (game != null && (was == null || was.optInt("rom_id") != game.optInt("rom_id")) && !inGame) {
            String started = game.optString("host") + " started " + game.optString("rom_name");
            addChat("", started);
            Activity f = PlayingWatch.front();
            if (f != null) follow(f); // straight in, wherever in Yosemite Arcade this TV is
            else { // Yosemite Arcade is in the background (or the website view): offered when one of our screens is back
                missedGame = true;
                Notify.partyGame(app, id, started); // (a phone: a notification of its own; its party line stays plain)
                if (app != null) PartyService.say(app, started + ": open Yosemite Arcade to join");
            }
        }
    }

    /** Host: tells everyone else in the party how it is now. */
    private static void state() {
        if (!hosting || id == null) return;
        try {
            JSONObject m = new JSONObject();
            m.put("members", new JSONArray(members));
            m.put("ready", new JSONArray(ready));
            m.put("open", open);
            m.put("hostPlays", hostPlays = playsHere());
            hostSeatsNow();
            m.put("hostSeats", new JSONArray(hostSeats));
            List<String> mine = new ArrayList<>(Phones.players().values());
            String meKey = Hangout.me().toLowerCase(java.util.Locale.ROOT);
            if (mine.isEmpty()) phones.remove(meKey); else phones.put(meKey, mine);
            JSONObject ph = new JSONObject();
            for (String n : members) { // (someone who left takes their phones along)
                List<String> l = phones.get(n.toLowerCase(java.util.Locale.ROOT));
                if (l != null && !l.isEmpty()) ph.put(n.toLowerCase(java.util.Locale.ROOT), new JSONArray(l));
            }
            if (ph.length() > 0) m.put("phones", ph);
            if (next != null) m.put("next", next);
            if (game != null) m.put("game", game);
            if (!suggested.isEmpty()) m.put("suggested", new JSONArray(suggested));
            // each member's connection, ours too: a call goes only to the device that is in the party (RM-D2)
            JSONObject ks = new JSONObject();
            for (java.util.Map.Entry<String, String> e : at.entrySet()) if (has(e.getKey())) ks.put(e.getKey(), e.getValue());
            if (!asKey.isEmpty()) ks.put(meKey, asKey);
            m.put("keys", ks);
            // the last lines said: a member back from a drop reads what it missed (party-chat is sent once, to
            // whoever is connected that moment: review 2026-12-26, 15)
            JSONArray said = new JSONArray();
            for (String[] c : lastSaid(chat, 8)) said.put(new JSONArray().put(c[0]).put(c[1]));
            m.put("said", said);
            to(others(), "party-state", m);
        } catch (Exception ignored) { }
        advertise(); // (an open party's listing follows: who's in, the game)
    }

    private static final java.util.Map<String, Long> missing = new java.util.HashMap<>();
    private static final java.util.Map<String, java.util.Set<String>> conns = new java.util.HashMap<>(); // host: member -> hangout connections seen
    private static final android.os.Handler MAIN = new android.os.Handler(android.os.Looper.getMainLooper());
    private static final long GRACE_MS = 30_000;

    /**
     * Host: people whose connection is gone drop out of the party, after half a minute (a short drop of their
     * connection, or of ours, keeps everyone in). Nothing is decided while we aren't in the hangout ourselves.
     * What we see is only that their connection went: a network that dropped and an app that closed look the same
     * here, so the line says the connection was lost, never why (someone who leaves on purpose sends party-leave).
     */
    private static void people() {
        if (id == null || !Hangout.on()) return;
        sendOwed();
        long now = System.currentTimeMillis();
        if (!hosting) { // a member: the party ends when the host's Yosemite Arcade is gone for good
            String k = host.toLowerCase(java.util.Locale.ROOT);
            String sentAs = asKey;
            rejoin(); // (our connection is new: the host hears which one we're on)
            if (hostKey.isEmpty() ? Hangout.online(host) : Hangout.alive(hostKey)) {
                if (missing.remove(k) != null && sentAs.equals(asKey)) to(host, "party-join", null); // back: the host sends the party again
                return;
            }
            Long since = missing.get(k);
            if (since == null) {
                missing.put(k, now);
                MAIN.postDelayed(PEOPLE, GRACE_MS + 500);
                // the host on a new connection we haven't heard from yet: ask for the party again
                if (Hangout.online(host) && sentAs.equals(asKey) && !asKey.isEmpty()) to(host, "party-join", null);
            }
            else if (now - since >= GRACE_MS) {
                String h = host.isEmpty() ? "the host" : host;
                if (app != null) TogetherData.partyOver(app, id); // (its invite stops offering Join)
                endedBy("The party ended: the connection to " + h + " was lost");
                touch();
            }
            return;
        }
        advertise(); // someone may have just come: they see an open party at once (at most every 10 s)
        boolean gone = false, back = false;
        String mine = Hangout.myKey();
        if (!mine.isEmpty() && !mine.equals(asKey)) { back = !asKey.isEmpty(); asKey = mine; } // our connection is new: the members hear it
        for (String n : new ArrayList<>(members)) {
            String k = n.toLowerCase(java.util.Locale.ROOT);
            if (n.equalsIgnoreCase(host)) continue;
            java.util.Set<String> seen = conns.get(k); // a new connection = their Yosemite Arcade restarted: the party tells it again
            if (seen == null) conns.put(k, seen = new java.util.HashSet<>());
            for (String c : Hangout.keysOf(n)) back |= seen.add(c) && seen.size() > 1;
            String theirs = at.get(k); // (the connection they're in the party from; another device of theirs doesn't count)
            String later = joinedLater.get(k);
            if (later != null && (theirs == null || !Hangout.alive(theirs)) && Hangout.alive(later)) {
                movedTo(n, at.put(k, theirs = later), later); // the one in the party is gone and they joined again on this one
                joinedLater.remove(k);
                doubt.remove(k);
                back = true;
            }
            if (theirs == null ? Hangout.online(n) : Hangout.alive(theirs)) { back |= missing.remove(k) != null; continue; }
            Long since = missing.get(k);
            if (since == null) {
                missing.put(k, now);
                MAIN.postDelayed(PEOPLE, GRACE_MS + 500);
            } else if (now - since >= GRACE_MS) {
                missing.remove(k);
                remove(n);
                dropped.put(n, false);
                shout("", n + " left (connection lost)");
                gone = true;
            }
        }
        tellDropped();
        if (gone) touch();
        if (gone || back) state(); // (someone back from a drop may have missed changes)
    }

    /** Our party call on or off (PartyCall), to the others in the party; on = also "who else is on?". */
    /**
     * That person is in the party from another connection than the one known (was; null or the same: nothing moved):
     * the call to the old one ends and is set up with the new one. Their "my call is on" came while the old
     * connection still counted and was dropped, and nobody said it again, so they stayed "Voice can't connect".
     */
    private static void movedTo(String name, String was, String now) {
        if (!callAsks(was, now)) return;
        if (callMoves(was, now)) PartyCall.heard(was, name, false);
        if (PartyCall.active()) try { to(name, "party-call", new JSONObject().put("on", true).put("ask", true)); } catch (Exception ignored) { }
    }

    /** Plain rule (tested): a member hears the host from another connection than the one known: its join goes again. */
    static boolean joinsAgain(String knownHost, String now) {
        return knownHost != null && !knownHost.isEmpty() && now != null && !now.isEmpty() && !knownHost.equals(now);
    }

    /**
     * Plain rule (tested): the call is asked for on that connection: it is another one than known, or none was known
     * (someone the party took for gone after a drop and who is back: their call was on all along, so they never say
     * it again by themselves).
     */
    static boolean callAsks(String was, String now) {
        return now != null && !now.isEmpty() && !now.equals(was);
    }

    /** Plain rule (tested): a connection was known and it is another one now. */
    static boolean callMoves(String was, String now) {
        return was != null && !was.isEmpty() && now != null && !now.isEmpty() && !was.equals(now);
    }

    static void callState(boolean on) {
        if (id == null) return;
        try { to(others(), "party-call", new JSONObject().put("on", on).put("ask", on)); } catch (Exception ignored) { }
    }

    static boolean has(String n) {
        for (String m : members) if (m.equalsIgnoreCase(n)) return true;
        return false;
    }

    private static void remove(String n) {
        for (int i = members.size() - 1; i >= 0; i--) if (members.get(i).equalsIgnoreCase(n)) members.remove(i);
        ready.remove(n.toLowerCase(java.util.Locale.ROOT));
        at.remove(n.toLowerCase(java.util.Locale.ROOT));
        doubt.remove(n.toLowerCase(java.util.Locale.ROOT));
        joinedLater.remove(n.toLowerCase(java.util.Locale.ROOT));
    }

    static List<String> others() {
        List<String> out = new ArrayList<>();
        for (String m : members) if (!m.equalsIgnoreCase(Hangout.me())) out.add(m);
        return out;
    }

    private static void addChat(String from, String text) {
        chat.add(new String[]{from, text, Long.toString(System.currentTimeMillis())});
        while (chat.size() > 30) chat.remove(0);
        ChatStore.partyLine(app, id, host, from, text); // (a phone's chat history; nothing on a TV)
    }

    /** The last n lines people said (not the party's own notes, which have no name), oldest first. */
    static List<String[]> lastSaid(List<String[]> chat, int n) {
        List<String[]> out = new ArrayList<>();
        for (int i = chat.size() - 1; i >= 0 && out.size() < n; i--) {
            String[] c = chat.get(i);
            if (c[0] != null && !c[0].isEmpty()) out.add(0, new String[]{c[0], c[1]});
        }
        return out;
    }

    /**
     * The host's last lines that this device's chat doesn't have: said while it was between connections. A line is
     * the same when its name (any case) and text are; one said twice is missed only as often as it is short here.
     */
    static List<String[]> missed(List<String[]> have, List<String[]> said) {
        java.util.Map<String, Integer> mine = new java.util.HashMap<>();
        for (String[] c : have) {
            String k = (c[0] == null ? "" : c[0].toLowerCase(java.util.Locale.ROOT)) + "\n" + c[1];
            Integer n = mine.get(k);
            mine.put(k, n == null ? 1 : n + 1);
        }
        List<String[]> out = new ArrayList<>();
        for (String[] c : said) {
            String k = c[0].toLowerCase(java.util.Locale.ROOT) + "\n" + c[1];
            Integer n = mine.get(k);
            if (n != null && n > 0) mine.put(k, n - 1); else out.add(c);
        }
        return out;
    }

    /** Shows party lines wherever this TV is (the game screen in front listens; main thread). */
    interface Lines { void line(String from, String text); }
    static final Listeners<Lines> gameLines = new Listeners<>();

    /** A line for the chat that people should see wherever they are: the party screen shows its log, a game shows a
     *  notice, any other of our screens a corner card. from "": a line about the party ("Sam joined the party"). */
    private static void shout(String from, String text) {
        addChat(from, text);
        if (changed.any()) return; // the party screen is up: its log shows it
        if (gameLines.any()) gameLines.each(g -> g.line(from, text));
        else {
            PlayingWatch.partyLine(from, text);
            if (PlayingWatch.front() == null) Notify.partyLine(app, id, host, from, text); // (a phone with none of our screens up)
        }
    }

    private static void to(String who, String type, JSONObject body) {
        List<String> l = new ArrayList<>();
        l.add(who);
        to(l, type, body);
    }

    private static void to(List<String> who, String type, JSONObject body) {
        String pid = id;
        if (who.isEmpty() || pid == null) return;
        try {
            JSONObject m = body == null ? new JSONObject() : body;
            m.put("pid", pid);
            Hangout.send(type, m, who);
        } catch (Exception e) {
            Context c = app;
            if (c != null) DebugLog.add(c, DebugLog.EVENT, "Party: couldn't send " + type + " (" + e.getClass().getSimpleName() + ")");
        }
    }

    private static void toast(String s) {
        Context c = app;
        if (c != null) Toasts.show(c, s, Toasts.INFO, 3500); // (Android's own toast when none of our screens is in front)
        if (c != null) DebugLog.add(c, DebugLog.EVENT, "Party: " + s);
    }

    static Intent screen(Context c) { return new Intent(c, PartyActivity.class).addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT); }
}
