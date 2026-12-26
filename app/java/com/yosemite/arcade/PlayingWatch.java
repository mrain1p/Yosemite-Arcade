package com.yosemite.arcade;

import android.app.Activity;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * What the other people on this server are doing, while any of Yosemite Arcade's own screens is in front: who started
 * playing, whose game can be joined, invites and messages. RomM is asked every 40 seconds (and at once when its live
 * feed says something changed). News shows as a card in the bottom right corner, the way game consoles do it: it
 * doesn't take the remote away, and goes by itself. Holding OK (Select on a controller) while the card is up takes
 * its offer: join the game, or open the game's page. The library's Home row and the Play together screen list the
 * same people the whole time.
 * Nothing is asked while a game is on screen, and nothing can reach a TV that isn't showing Yosemite Arcade.
 */
final class PlayingWatch {

    /** A screen that shows the list itself (the library's Home row). Called on the main thread when it changed. */
    interface Listener {
        void playing(List<LibraryActivity.Playing> now);

        /**
         * Every other answer: the same games as last given, but the time goes on (Play together's "25 min") and a
         * game quit and started again between two answers has a new start. Until 0.27.86 nothing was said then, so
         * Play together's minutes stood still for as long as nobody started or stopped a game.
         */
        default void same(List<LibraryActivity.Playing> now) { }
    }

    /** Plain logic: each answer goes to the screen in front, as playing when its list changed, else as same. */
    static void tell(Given g, String keys, Listener l, List<LibraryActivity.Playing> now) {
        if (l == null) return;
        if (g.give(keys)) l.playing(now);
        else l.same(now);
    }

    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final long EVERY_MS = 40_000;
    private static final long TOGETHER_MS = 10_000; // the Play together screen is where you wait for someone
    private static final long FRESH_MS = 15_000;

    // The last answer to "who is playing": what a list of people says under a name (Dlg.Builder.setPeople).
    private static volatile List<LibraryActivity.Playing> lastNow = java.util.Collections.emptyList();
    private static volatile long lastNowAt;
    private static final long DOING_MS = 120_000; // older than this it may no longer be true: say nothing of a game

    /** What a person with Yosemite Arcade open is doing, for the line under their name: their game when the last
     *  look was recent and showed one, else that they are on. Never blocks. */
    static String doing(String name) {
        if (name != null && android.os.SystemClock.elapsedRealtime() - lastNowAt < DOING_MS) {
            for (LibraryActivity.Playing p : lastNow) {
                if (name.equalsIgnoreCase(p.host) && p.game != null && !p.game.isEmpty()) return "Playing " + p.game;
            }
        }
        return "On Yosemite Arcade now";
    }

    private static long every() { return (front instanceof TogetherActivity ? TOGETHER_MS : EVERY_MS) << Math.min(slowRounds, 3); }

    /**
     * Review S10: a round still on its way is never joined by another (it shared the 3-thread pool every screen uses),
     * and a slow server is asked less often: each round slower than SLOW_MS doubles the wait, up to 8 times, and a
     * quick one puts it back. Main thread.
     */
    private static boolean asking;
    private static int slowRounds;
    static final long SLOW_MS = 5000;

    /** How many slow rounds in a row after this one took tookMs (plain logic, for the tests). */
    static int slowAfter(int slowBefore, long tookMs) { return tookMs > SLOW_MS ? Math.min(slowBefore + 1, 3) : 0; }

    /** Look now (a press on something about playing together): at most once every 3 s. */
    static void now() {
        if (front == null || System.currentTimeMillis() - kept.askedAt < 3000) return;
        ask();
    }

    /**
     * What was told and asked on the server in use, as its person, all in one object (rule 12): forget() replaces it,
     * so a field added here is forgotten with the rest. A method that reads or writes several takes the reference
     * once; an answer that comes after a switch lands in the object it started with, which nobody reads any more.
     */
    private static final class Kept {
        final Set<String> told = new HashSet<>(); // people + games already shown on a card: once each
        boolean first = true;                     // the first answer after the app starts
        final Given given = new Given();
        long askedAt;
        final Set<Integer> shownNotes = new HashSet<>();
        final java.util.Map<String, long[]> asked = new java.util.HashMap<>(); // host -> {rom, when}
    }

    private static volatile Kept kept = new Kept();

    /**
     * Another server or another person (Who): what was told and asked was theirs. On the main thread. Who came online
     * is the room's: it goes when the room is left (room(false)), which a real switch does, and stays when the same
     * person signs in again and the room is never left. The parties told are kept by person (firstTold).
     */
    static void forget() { kept = new Kept(); lastNow = java.util.Collections.emptyList(); lastNowAt = 0; }
    private static Activity front;
    private static Listener listener; // the front screen's: one owner by design, set and cleared with front

    /**
     * Plain logic: whether the screen in front is given the list. A screen keeps its own copy, so what counts is what
     * that screen was given last, never what an earlier screen was: a screen that comes to the front gets the first
     * answer whatever it says (reset), and after that a list only when it changed. Until 0.27.50 the last list given
     * was one memory for every screen, so a game that ended while another screen was in front (the party screen, a
     * game) never reached Play together: its "Playing now ... Join" card stayed until the screen was opened again.
     */
    static final class Given {
        private String keys; // what the screen in front was given last (null: nothing yet)

        /** The screen in front changed: its first answer is given whatever it is. */
        void reset() { keys = null; }

        /** True when the list with these keys goes to the screen in front (and it is then taken as given). */
        boolean give(String now) {
            if (now.equals(keys)) return false;
            keys = now;
            return true;
        }
    }
    private static final Runnable tick = PlayingWatch::ask;

    private PlayingWatch() { }

    static void resume(Activity a, Listener l) {
        front = a;
        listener = l;
        final Kept k = kept;
        k.given.reset(); // (this screen's copy of who plays is its own: the next answer goes to it)
        MAIN.removeCallbacks(tick);
        long since = System.currentTimeMillis() - k.askedAt;
        // Coming to a screen is a reason to look: Play together at once, any other screen when the last answer is
        // older than a quarter of a minute (back from a game, from Settings, ...).
        boolean together = a instanceof TogetherActivity;
        MAIN.postDelayed(tick, together ? (since >= 3000 ? 300 : 3000 - since) : since >= FRESH_MS ? 1000 : every() - since);
        // RomM's live feed: asks again the moment someone starts or stops playing, instead of at the next check
        MAIN.removeCallbacks(quiet);
        Store.Server s = new Store(a).active();
        String base = s == null ? null : Library.known(s);
        // (and once more a few seconds later: RomM says "started playing" just before the game can be joined)
        if (base != null) Presence.listen(base, () -> { kept.askedAt = 0; ask(); MAIN.removeCallbacks(again); MAIN.postDelayed(again, 7000); });
        // the hangout: messages, invites and parties from the other Yosemite Arcade devices on this server
        Hangout.listen(HANG);
        Party.hook(a); // (also when not in a party: a party that still lists this TV hears that it isn't in it)
        Hangout.hold(a, PlayingWatch.class, base);
        PartyCall.attach(a); // in a party: its voices and camera tiles follow you to this screen
        MAIN.removeCallbacks(drain);
        MAIN.postDelayed(drain, 1500);
        // the party's game started while Yosemite Arcade was in the background: offer it (the party screen has its own button)
        if (Party.missedGame && !(a instanceof PartyActivity)) MAIN.postDelayed(() -> {
            org.json.JSONObject g = Party.game;
            if (front != a || !Party.missedGame || Party.inGame || g == null) return;
            Party.missedGame = false;
            PartyService.say(a, "");
            artCard(a, "PARTY", g.optString("host"), g.optInt("rom_id"), g.optString("rom_name"), g.optString("platform"), base,
                    g.optString("host") + " started a game", gameLine(g.optInt("rom_id"), g.optString("rom_name", "the game"), g.optString("platform")),
                    "Hold OK to join  ·  or hold Select", null, 30_000, () -> Party.follow(a));
        }, 800);
    }

    // a card that waited for a dialog on this screen first, then the messages that waited for one of our screens
    private static final Runnable drain = () -> { if (front != null && !cardUp() && !showWaiting()) Hangout.drain(PlayingWatch::hangout); };

    /** The screen of ours in front (null: a game, the website, or another app). */
    static Activity front() { return front; }

    private static final Hangout.Listener HANG = PlayingWatch::hangout;

    /** Messages from other Yosemite Arcade devices (the hangout), shown as the corner card on our screens. */
    private static boolean hangout(String type, final String from, org.json.JSONObject m) {
        final Activity a = front;
        if (!Ui.alive(a)) return false; // waits for the next of our screens
        Store.Server s = new Store(a).active();
        final String base = s == null ? null : Library.known(s);
        // (a friend on another server comes as "name@host": the card says the name and that it is another server)
        final boolean friend = Friends.is(from);
        String who = from.isEmpty() ? "Someone" : FriendLinks.shown(from);
        final Kept k = kept;
        // waits until the dialog is closed (we asked to join and they said yes: that one goes straight in)
        boolean auto = "invite".equals(type) && m.optBoolean("auto") && askedFor(k, from, m.optInt("rom_id"));
        if (!auto && covered(a)) return false;
        switch (type) {
            case "msg": {
                TogetherData.Entry e = new TogetherData.Entry();
                e.kind = "msg";
                e.from = friend ? from : who;
                e.text = m.optString("text");
                TogetherData.record(a, e);
                card(a, friend ? "MESSAGE  ·  OTHER SERVER" : "MESSAGE", who, who, Messages.shown(m.optString("text")), "Hold OK to reply", null, 20_000,
                        () -> { if (Device.touch(a)) ChatActivity.open(a, from); else Messages.reply(a, base, from); }); // (a phone: the chat screen)
                return true;
            }
            case "invite": {
                final LibraryActivity.Playing p = LibraryActivity.Playing.fromInvite(from, m);
                k.told.add(p.key());
                if (m.optBoolean("auto") && askedFor(k, from, p.romId)) { // we asked, they said yes: straight in
                    k.asked.remove(from.toLowerCase(java.util.Locale.ROOT));
                    Toasts.person(a, who + " let you in. Joining…", who, Look.face(who));
                    join(a, p, base);
                    return true;
                }
                TogetherData.Entry e = new TogetherData.Entry();
                e.kind = "invite";
                e.from = who;
                e.game = p.game;
                e.romId = p.romId;
                e.platform = p.platform;
                e.container = p.container;
                e.host = p.host;
                TogetherData.record(a, e);
                artCard(a, "INVITE", who, p.romId, p.game, p.platform, base, who + " invites you to play", gameLine(p.romId, p.game.isEmpty() ? "a game" : p.game, p.platform),
                        "Hold OK to join  ·  or hold Select", null, 25_000, () -> join(a, p, base));
                return true;
            }
            case "friend-invite": { // a friend's game on another server: joined with its invite link (Join with a link)
                final String link = m.optString("link");
                TogetherData.record(a, Notify.entry("friend-invite", from, m));
                String game = m.optString("rom_name");
                card(a, "INVITE  ·  OTHER SERVER", who, who + " invites you to play", game.isEmpty() ? "a game on their server" : game,
                        Device.say(a, "Hold OK to join  ·  or hold Select", "Tap to join"), null, 25_000, () -> JoinActivity.open(a, link));
                return true;
            }
            case "answer":
                if (m.optBoolean("ok")) card(a, "ASK TO JOIN", who, who + " said yes", "You join by yourself when their game opens", null, null, 12_000, null);
                else {
                    // (a "no" about another game doesn't cancel the ask, nor a "not now, later": they're away from their
                    // game and see the ask when back, and a yes then still lets us in by ourselves)
                    if (!m.optBoolean("later") && askedFor(k, from, m.optInt("rom_id"))) k.asked.remove(from.toLowerCase(java.util.Locale.ROOT));
                    card(a, "ASK TO JOIN", who, who + " " + m.optString("text", "can't let you in right now"), null, null, null, 12_000, null);
                }
                return true;
            case "party-invite": {
                final String pid = m.optString("pid"), partyHost = m.optString("host", from);
                if (pid.equals(Party.id)) return true; // already in it
                TogetherData.Entry e = new TogetherData.Entry();
                e.kind = "party";
                e.from = who;
                e.pid = pid;
                e.host = partyHost;
                if (partyHost.equalsIgnoreCase(from)) e.hostKey = m.optString("fromKey");
                TogetherData.record(a, e);
                card(a, "PARTY", who, who + " invites you to " + (partyHost.equalsIgnoreCase(from) ? "a party" : partyHost + "’s party"), "Talk, pick a game, play together",
                        "Hold OK to join the party  ·  or hold Select", null, 30_000, () -> {
                    // from the host itself: its connection (RomM named it) is the one that speaks for the party
                    Runnable join = () -> {
                        Party.join(a, pid, partyHost, partyHost.equalsIgnoreCase(from) ? m.optString("fromKey") : "");
                        a.startActivity(Party.screen(a));
                    };
                    Party.switchTo(a, pid, partyHost, join);
                });
                return true;
            }
            default:
                return false;
        }
    }

    // ---- ask to join ----------------------------------------------------------------------------

    /** A party chat line (or "Sam joined the party") while one of our screens other than the party is in front. */
    static void partyLine(final String from, String text) {
        final Activity a = front;
        if (!Ui.alive(a) || a instanceof PartyActivity) return; // (away: the party screen's log keeps it)
        if (cardUp() && cardAction != null && !partyCardUp) return; // an offer (invite, join) is on screen: not over it
        boolean said = !from.isEmpty();
        show(a, "PARTY", said ? from : null, null, 0, null, said ? from : text, said ? text : null, said ? "Hold OK to answer the party" : "Hold OK to open the party",
                null, 10_000, said ? () -> { if (Device.touch(a) && Party.in()) ChatActivity.openParty(a, Party.id); else Messages.pickText(a, "Say what to the party?", Party::say); }
                        : () -> a.startActivity(Party.screen(a)), true);
    }

    private static boolean partyCardUp; // the card on screen is a party line (the next line may replace it)

    /** We asked that person to join this game in the last 10 minutes (their yes for it lets us in by ourselves). */
    private static boolean askedFor(Kept k, String host, int romId) {
        long[] w = k.asked.get(host.toLowerCase(java.util.Locale.ROOT));
        return w != null && w[0] == romId && System.currentTimeMillis() - w[1] < 10 * 60_000L;
    }

    /** Can we ask this person to let us into their game? (a streamed game, and their Yosemite Arcade is in the hangout) */
    static boolean canAsk(LibraryActivity.Playing p) {
        return p != null && !p.joinable && p.streamed && Hangout.online(p.host);
    }

    /** "Can I join?" to the host's TV: they get it in their game; yes opens the game and lets us in by itself. */
    static void ask(Activity a, LibraryActivity.Playing p) {
        try {
            boolean sent = Hangout.send("ask", new org.json.JSONObject().put("rom_id", p.romId).put("rom_name", p.game), p.host);
            if (sent) kept.asked.put(p.host.toLowerCase(java.util.Locale.ROOT), new long[]{p.romId, System.currentTimeMillis()});
            Toasts.show(a, sent
                    ? "Asked " + p.host + ". You join by yourself as soon as they say yes."
                    : "Couldn't ask: " + p.host + "'s Yosemite Arcade isn't reachable right now.", sent ? Toasts.INFO : Toasts.WARN, 3500);
            DebugLog.add(a, DebugLog.EVENT, "Asked " + p.host + " to join " + p.romId + (sent ? "" : " (not sent)"));
        } catch (Exception ignored) { }
    }

    private static final Runnable quiet = Presence::quiet;
    private static final Runnable again = () -> { kept.askedAt = 0; ask(); };

    static void pause(Activity a) {
        if (front != a) return;
        // every card of the screen being left goes with it. hideCard alone made the one above the newest, still on
        // this hidden screen, the card OK answers, so a Hold OK on the next screen did what that unseen card offered
        // (until 0.27.86).
        for (View o : older) leave(o);
        older.clear();
        hideCard();
        front = null;
        listener = null;
        MAIN.removeCallbacks(tick);
        MAIN.removeCallbacks(again);
        MAIN.removeCallbacks(drain);
        MAIN.postDelayed(quiet, 5000); // moving to another of our screens keeps the feed; leaving the app closes it
        PartyCall.detach(a);
        Hangout.release(PlayingWatch.class);
    }

    private static void ask() {
        final Activity a = front;
        if (!Ui.alive(a)) return;
        MAIN.removeCallbacks(tick);
        MAIN.postDelayed(tick, every());
        final Store.Server s = new Store(a).active();
        final String base = s == null ? null : Library.known(s); // only an address that already answered: no probing here
        if (base == null) return;
        Hangout.hold(a, PlayingWatch.class, base); // (the address may not have been known when the screen came up)
        // (the answer goes into what is kept now: after a switch it lands in the last person's, which nobody reads)
        final Kept k = kept;
        if (asking) return; // the last round is still on its way
        asking = true;
        k.askedAt = System.currentTimeMillis();
        Work.NET.execute(() -> {
            long t0 = android.os.SystemClock.elapsedRealtime();
            List<LibraryActivity.Playing> got = java.util.Collections.emptyList();
            org.json.JSONArray gotNotes = null;
            try {
                got = Presence.everyone(base);
                gotNotes = Presence.notifications(base); // messages and invites (RomM 5.5+), else null
                // an away address handed over by one of this person's own devices or an admin's (Library.tellAway);
                // learnAway takes it only for a server known by its home address alone, which is then the one asked
                String away = Presence.awayNamed(gotNotes);
                if (away != null) Library.learnAway(a.getApplicationContext(), away, "a RomM notification");
            } finally {
                final long took = android.os.SystemClock.elapsedRealtime() - t0;
                MAIN.post(() -> { asking = false; slowRounds = slowAfter(slowRounds, took); });
            }
            final List<LibraryActivity.Playing> now = got;
            final org.json.JSONArray notes = gotNotes;
            MAIN.post(() -> {
                if (front != a || !Ui.alive(a)) return;
                // another server or person since this was asked: its list and its cards are the last one's (the next tick asks again)
                if (k != kept) return;
                lastNow = now;
                lastNowAt = android.os.SystemClock.elapsedRealtime();
                StringBuilder keys = new StringBuilder();
                for (LibraryActivity.Playing p : now) keys.append(p.key()).append(';');
                tell(k.given, keys.toString(), listener, now);
                // a dialog or a trailer is up: the news waits (nothing marked as shown or read) and is asked for again when it closes
                if (covered(a)) { newsWaited = true; return; }
                Set<String> here = new HashSet<>();
                LibraryActivity.Playing fresh = null;
                for (LibraryActivity.Playing p : now) {
                    here.add(p.key());
                    // news: a game you can join first, else someone who just started playing
                    if (!k.told.contains(p.key()) && (fresh == null || (p.joinable && !fresh.joinable))) fresh = p;
                }
                k.told.retainAll(here); // a game that ended and is started again later is news again
                k.told.addAll(here);
                boolean shown = notes != null && incoming(a, k, notes, base, now);
                // someone who was already playing when the app started is news only if their game can be joined
                if (!shown && fresh != null && (fresh.joinable || !k.first)) playingCard(a, fresh, base, now);
                k.first = false;
            });
        });
    }

    /**
     * Unread messages and invites from other people on the server: one card at a time, each once (and marked read
     * in RomM, so it isn't shown again on another screen). RomM's own notices (a scan finished, ...) are left for
     * RomM's website. True when a card went up.
     */
    private static boolean incoming(final Activity a, Kept k, org.json.JSONArray notes, final String base, List<LibraryActivity.Playing> now) {
        for (int i = notes.length() - 1; i >= 0; i--) { // oldest first
            final org.json.JSONObject n = notes.optJSONObject(i);
            if (n == null || !n.isNull("read_at")) continue;
            final int id = n.optInt("id");
            if (k.shownNotes.contains(id)) continue;
            org.json.JSONObject actor = n.optJSONObject("actor");
            if (!"custom".equals(n.optString("kind")) || actor == null || actor.optInt("id") == Presence.myId()) { k.shownNotes.add(id); continue; }
            if (Presence.isAway(n)) { k.shownNotes.add(id); Work.NET.execute(() -> Presence.read(base, id)); continue; } // an address for the app, no message
            if (cardUp() && cardAction != null) return true; // an offer is on screen: this one follows it
            k.shownNotes.add(id);
            Work.NET.execute(() -> Presence.read(base, id));
            final String from = RommApi.str(actor, "username");
            org.json.JSONObject data = n.optJSONObject("data");
            final org.json.JSONObject inv = data == null ? null : data.optJSONObject("arcade_tv");
            long age = System.currentTimeMillis() - StreamScreens.isoTime(RommApi.str(n, "created_at"));
            if (inv != null && "invite".equals(inv.optString("type")) && inv.optInt("rom_id") > 0 && age < 30 * 60_000L) {
                final LibraryActivity.Playing p = LibraryActivity.Playing.fromInvite(from, inv);
                k.told.add(p.key()); // this card is the news about that game
                TogetherData.Entry e = new TogetherData.Entry();
                e.kind = "invite";
                e.from = from;
                e.game = p.game;
                e.romId = p.romId;
                e.platform = p.platform;
                e.container = p.container;
                e.host = p.host;
                e.at = System.currentTimeMillis() - Math.max(0, age);
                TogetherData.record(a, e);
                artCard(a, "INVITE", from, p.romId, p.game, p.platform, base, from + " invites you to play", gameLine(p.romId, p.game.isEmpty() ? "a game" : p.game, p.platform),
                        "Hold OK to join  ·  or hold Select", others(now, p), 25_000, () -> join(a, p, base));
            } else {
                String title = RommApi.str(n, "title"), body = RommApi.str(n, "body");
                TogetherData.Entry e = new TogetherData.Entry();
                e.kind = "msg";
                e.from = from;
                e.text = body.isEmpty() ? title : title.isEmpty() ? body : title + ": " + body;
                e.at = age > 0 && age < 24 * 3600_000L ? System.currentTimeMillis() - age : 0;
                TogetherData.record(a, e);
                if (!from.isEmpty()) ChatStore.heard(a, from, e.text, "romm:" + id, System.currentTimeMillis() - Math.max(0, age)); // (a phone's chat history)
                card(a, "MESSAGE", from.isEmpty() ? null : from, from.isEmpty() ? title : from, from.isEmpty() ? null : title,
                        body.isEmpty() ? null : "“" + body + "”", others(now, null), 15_000, null);
            }
            return true;
        }
        return false;
    }

    private static void playingCard(final Activity a, final LibraryActivity.Playing p, final String base, List<LibraryActivity.Playing> now) {
        String who = p.host.isEmpty() ? "Someone" : p.host;
        String what = who + " is playing", game = p.game.isEmpty() ? "a game" : p.game;
        if (p.joinable && isPartyGame(p)) { // the party's game: the party card says it (and says it once)
            if (cardUp() && cardAction != null && !gameKey(p).equals(GAME_OF.get(cardView))) return;
            Party.missedGame = false;
            PartyService.say(a, "");
            DebugLog.add(a, DebugLog.EVENT, "Card PARTY " + p.host + " " + p.romId + " 30000ms");
            artCard(a, "PARTY", who, p.romId, p.game, p.platform, base, who + " started a game", gameLine(p.romId, p.game.isEmpty() ? "the game" : p.game, p.platform),
                    "Hold OK to join  ·  or hold Select", others(now, p), 30_000, () -> Party.follow(a), gameKey(p));
            return;
        }
        String line = gameLine(p.romId, game, p.platform), also = alsoPlaying(now, p);
        // RomM says "started playing" just before the game can be joined: the second look finds it joinable, and
        // that card takes the first one's place (one card per game, with its own full time) instead of stacking
        String hint;
        long ms;
        Runnable action;
        if (p.joinable) {
            hint = "Hold OK to join  ·  " + (also != null ? also : "or hold Select");
            ms = 15_000;
            action = () -> join(a, p, base);
        } else if (canAsk(p)) {
            hint = "Hold OK to ask to join" + (also != null ? "  ·  " + also : "");
            ms = 12_000;
            action = () -> ask(a, p);
        } else {
            hint = "Hold OK to see the game" + (also != null ? "  ·  " + also : "");
            ms = 9000;
            action = () -> Library.openPage(a, p.romId);
        }
        DebugLog.add(a, DebugLog.EVENT, "Card PLAYING NOW " + p.host + " " + p.romId + (p.joinable ? " joinable" : "") + " " + ms + "ms");
        artCard(a, "PLAYING NOW", who, p.romId, p.game, p.platform, base, what, line, hint, null, ms, action, gameKey(p));
    }

    /** Which game a PLAYING NOW card is about: the host's game, once on screen. */
    private static String gameKey(LibraryActivity.Playing p) {
        return p.host.toLowerCase(java.util.Locale.ROOT) + "|" + p.romId;
    }

    /** "Also playing: Sam (Mario Kart), Jo (Zelda)" for the card's last line, or null. */
    private static String others(List<LibraryActivity.Playing> now, LibraryActivity.Playing not) {
        List<String> out = new ArrayList<>();
        for (LibraryActivity.Playing p : now) {
            if (not != null && p.romId == not.romId && p.host.equalsIgnoreCase(not.host)) continue;
            out.add((p.host.isEmpty() ? "Someone" : p.host) + (p.game.isEmpty() ? "" : " (" + p.game + ")"));
            if (out.size() == 3) break;
        }
        return out.isEmpty() ? null : "Also playing:  " + android.text.TextUtils.join(",  ", out);
    }

    /** "Jo is playing too", "Jo and Alex are playing too", "3 others are playing too" (the card's offer line), or null. */
    private static String alsoPlaying(List<LibraryActivity.Playing> now, LibraryActivity.Playing not) {
        List<String> out = new ArrayList<>();
        for (LibraryActivity.Playing p : now) {
            if (not != null && p.romId == not.romId && p.host.equalsIgnoreCase(not.host)) continue;
            String n = p.host.isEmpty() ? "Someone" : p.host;
            if (!out.contains(n)) out.add(n);
        }
        if (out.isEmpty()) return null;
        if (out.size() == 1) return out.get(0) + " is playing too";
        if (out.size() == 2) return out.get(0) + " and " + out.get(1) + " are playing too";
        return out.size() + " others are playing too";
    }

    /** "Mario Kart: Double Dash · GameCube" (the console when it's known). */
    static String gameLine(int romId, String game, String platform) {
        String console = "";
        Library.Game g = TogetherData.game(romId);
        if (g != null && !g.platformName.isEmpty()) console = g.platformName;
        if (console.isEmpty() && platform != null && !platform.isEmpty()) {
            LibraryActivity.Data d = LibraryActivity.lastData();
            if (d != null) for (LibraryActivity.Console c : d.consoles) if (platform.equals(c.slug)) console = c.name;
        }
        return console.isEmpty() ? game : game + "  \u00b7  " + console;
    }

    // ---- the corner card ---------------------------------------------------------------------------------

    private static View cardView;
    private static Runnable cardAction;
    private static final Runnable hide = PlayingWatch::hideCard;

    private static boolean cardUp() { return cardView != null && cardView.getParent() != null; }

    /**
     * A screen with something of its own in the cards' corner (a game's phone code, Overlays.nobodyCard): told when a
     * card comes or goes on it, so it steps aside while one is up (cardsOn). Main thread.
     */
    interface Corner { void cornerChanged(); }

    /** A corner card (a message, an invite, someone playing...) is on this screen now. */
    static boolean cardsOn(Activity a) {
        if (Toasts.upOn(a)) return true; // (a short note sits in the same corner)
        View root = a.getWindow().getDecorView();
        if (cardView != null && cardView.getParent() == root) return true;
        for (View o : older) if (o.getParent() == root) return true;
        return false;
    }

    /**
     * How much of the corner the cards on this screen take, px upwards from the notices' line (each card and the gap
     * above it): a note (Toasts) sits above them.
     */
    static int stackHeight(Activity a) {
        if (a == null) return 0;
        View root = a.getWindow().getDecorView();
        int gap = Math.round(12 * Look.k(a)), h = 0;
        if (cardView != null && cardView.getParent() == root) h += cardView.getHeight() + gap;
        for (View o : older) if (o.getParent() == root) h += o.getHeight() + gap;
        return h;
    }

    private static void cornerChanged(View card) {
        Toasts.restack();
        if (!(card.getContext() instanceof Corner)) return;
        final Corner s = (Corner) card.getContext();
        MAIN.post(s::cornerChanged);
    }

    private static void hideCard() {
        MAIN.removeCallbacks(hide);
        MAIN.removeCallbacks(holdFired);
        heldAt = 0;
        View v = cardView;
        cardView = null;
        cardAction = null;
        partyCardUp = false;
        // the one above is the lowest now: OK is its again (one key, one card: always the lowest)
        if (!older.isEmpty()) { cardView = older.remove(0); cardAction = ACTION_OF.get(cardView); offer(cardView, true); }
        if (v != null) leave(v); else restack();
        if (front != null) { MAIN.postDelayed(next, 700); MAIN.postDelayed(again, 800); MAIN.postDelayed(drain, 900); } // what waited behind this card
    }

    private static final Runnable next = PlayingWatch::showWaiting;

    /** A card that waited for a dialog to close, for the screen it was meant for. */
    private static final class Waiting {
        final Activity a;
        final Runnable show;
        final boolean line;

        Waiting(Activity a, Runnable show, boolean line) { this.a = a; this.show = show; this.line = line; }
    }

    private static final List<Waiting> waiting = new ArrayList<>(); // oldest first; a party line only the newest
    private static boolean newsWaited; // RomM's news came while a dialog was open: ask again when it closes

    /** Shows the oldest card that waited for this screen (when no card and no dialog is up). True: one went up. */
    private static boolean showWaiting() {
        Activity f = front;
        if (f == null || cardUp() || covered(f)) return false;
        for (int i = 0; i < waiting.size(); i++) {
            Waiting w = waiting.get(i);
            if (!Ui.alive(w.a)) { waiting.remove(i--); continue; }
            if (w.a != f) continue; // (it waits for its own screen)
            waiting.remove(i);
            w.show.run();
            return true;
        }
        return false;
    }

    /** A dialog (or a trailer) closed: the card that waited for it, else the messages and news behind it. */
    static void dialogClosed() {
        MAIN.post(() -> {
            if (front == null || covered(front)) return; // (it opened another dialog: everything waits for that one)
            if (showWaiting()) return; // (the rest follows when this card goes)
            MAIN.removeCallbacks(drain);
            MAIN.postDelayed(drain, 300);
            if (newsWaited) { newsWaited = false; MAIN.removeCallbacks(again); MAIN.postDelayed(again, 400); }
        });
    }

    /** A dialog or a game's trailer is up on this screen: no card goes over it; new ones wait until it closes. */
    private static boolean covered(Activity a) { return Dlg.topFor(a) != null || TrailerPlayer.isUp(a); }

    /**
     * A trailer came up on this screen (up) or went: the cards already on it hide while it plays (nothing of ours is
     * drawn over YouTube's player; each keeps its own time), then show again with the ones that waited.
     */
    static void trailer(Activity a, boolean up) {
        View root = a.getWindow().getDecorView();
        int v = up ? View.INVISIBLE : View.VISIBLE;
        if (cardView != null && cardView.getParent() == root) cardView.setVisibility(v);
        for (View o : older) if (o.getParent() == root) o.setVisibility(v);
        if (!up) dialogClosed();
    }

    private static int accent(String eyebrow) {
        switch (eyebrow) {
            case "INVITE": case "PARTY": return Look.LAVENDER;
            case "MESSAGE": return Look.BLUE;
            default: return Look.GREEN; // PLAYING NOW, ASK TO JOIN
        }
    }

    /**
     * The corner card (Popups board): the person's initial (who; null: an info disc), the kind of news in its colour,
     * a short title, the game or message under it (sub), what holding OK does, other activity, and a timer line.
     */
    private static void card(Activity a, String eyebrow, String who, String title, String sub,
                             String hint, String more, long ms, Runnable action) {
        show(a, eyebrow, who, null, 0, null, title, sub, hint, more, ms, action, false);
    }

    /**
     * The same corner card over a running game: nothing on it takes a key (OK belongs to the game), so the hint
     * says where to answer. Same corner, same sound as everywhere else.
     */
    static void gameCard(Activity a, String eyebrow, String who, String title, String sub, String hint, long ms) {
        if (!Ui.alive(a)) return;
        card(a, eyebrow, who, title, sub, hint, null, ms, null);
    }

    /** A newer version is out (Updates.autoCheck, once per version): a card that opens Updates & about, where it installs. */
    static void update(final Activity a, String version) {
        if (!Ui.alive(a)) return;
        card(a, "UPDATE", null, "Version " + version + " is ready", "About a minute, then the app starts again",
                "Hold OK to get it", null, 20_000, () -> a.startActivity(
                        new android.content.Intent(a, SettingsActivity.class).putExtra(SettingsActivity.EXTRA_SECTION, "about")));
    }

    /** No card about other people on this screen now: a game is running here (its own notes only), or nothing is in front. */
    private static boolean busy(Activity a) {
        return a == null || !Ui.alive(a) || a instanceof StreamActivity || a instanceof MainActivity;
    }

    private static final java.util.Set<String> toldParties = new java.util.LinkedHashSet<>(); // "me|pid" a card was shown for

    /**
     * Plain logic: the first time this party is told to me (main thread). Kept by person, never forgotten with the rest
     * (a party's id is its own, from any server): signing in again as the same person, or leaving the hangout and
     * coming back, never tells it twice; another person here is told it once too.
     */
    static boolean firstTold(String me, String pid) {
        boolean fresh = toldParties.add(me.toLowerCase(java.util.Locale.ROOT) + "|" + pid);
        while (toldParties.size() > 200) { java.util.Iterator<String> it = toldParties.iterator(); it.next(); it.remove(); }
        return fresh;
    }

    /**
     * Someone on the server opened a party (Party, the first time it is heard of): a card with Join. Not over a
     * game, not for a hidden person, not when in a party already (the invite card and Play together cover those).
     */
    static void partyOpened(final org.json.JSONObject p) {
        final Activity a = front;
        final String pid = p.optString("pid"), host = p.optString("host");
        if (pid.isEmpty() || host.isEmpty() || host.equalsIgnoreCase(Hangout.me()) || Hangout.hidden(host)) return;
        if (Party.in() || busy(a) || !firstTold(Hangout.me(), pid)) return;
        int n = p.optInt("count", 1);
        String sub = !p.optString("playing").isEmpty() ? "Playing " + p.optString("playing")
                : n > 1 ? (n - 1) + (n == 2 ? " other is in it" : " others are in it") : "Talk, pick a game, play together";
        card(a, "PARTY", host, host + " opened a party", sub, "Hold OK to join the party", null, 20_000, () -> {
            Party.joinOpen(a, p);
            a.startActivity(Party.screen(a));
        });
    }

    private static final Arrivals arrivals = new Arrivals();
    private static final List<String> cameOn = new ArrayList<>(); // waiting a moment, so several are told as one
    private static final Runnable tellCameOn = PlayingWatch::tellCameOn;

    /** This device entered the hangout's room (true) or left it (false). Any thread. */
    static void room(final boolean entered) {
        MAIN.post(() -> {
            if (entered) arrivals.entered(System.currentTimeMillis()); else { arrivals.forget(); cameOn.clear(); }
        });
    }

    /** The hangout's list of people changed (Hangout.setPeople, main thread): who came online is told, quietly (Arrivals). */
    static void people(List<String> now) {
        List<String> in = arrivals.arrived(now, System.currentTimeMillis());
        if (in.isEmpty()) return;
        cameOn.addAll(in);
        MAIN.removeCallbacks(tellCameOn);
        MAIN.postDelayed(tellCameOn, 3000);
    }

    private static void tellCameOn() {
        final Activity a = front;
        List<String> who = new ArrayList<>();
        for (String n : cameOn) if (Hangout.online(n) && !Hangout.hidden(n) && !n.equalsIgnoreCase(Hangout.me()) && !who.contains(n)) who.add(n);
        cameOn.clear();
        // quiet: not over a game, not while a card with an offer is up (someone playing, an invite: that is the bigger news)
        if (who.isEmpty() || busy(a) || (cardUp() && cardAction != null)) return;
        final String first = who.get(0);
        if (who.size() == 1) {
            card(a, "ONLINE", first, first + " is online", null, Party.in() ? "Hold OK to invite to the party" : "Hold OK to invite to a party", null, 12_000, () -> {
                if (!Party.in()) {
                    if (!Hangout.on()) { Toasts.show(a, "Not sent  \u00b7  still reconnecting to the others, try again in a moment", Toasts.WARN, 3000); return; }
                    Party.create(a);
                }
                if (Party.invite(java.util.Collections.singletonList(first))) Toasts.person(a, "Invited " + first + " to the party", first, Look.face(first));
                a.startActivity(Party.screen(a));
            });
        } else {
            card(a, "ONLINE", first, first + " and " + (who.size() - 1) + (who.size() == 2 ? " other are online" : " others are online"), null,
                    "Hold OK to see who", null, 12_000, () -> a.startActivity(new android.content.Intent(a, TogetherActivity.class)));
        }
    }

    /** One card with made-up words, for the "Every pop-up" screen (Popups): the same card, nothing behind it. */
    static void sample(Activity a, String eyebrow, String who, android.graphics.drawable.Drawable art, String title, String sub, String hint, String more) {
        if (!Ui.alive(a)) return;
        final Runnable held = hint != null && hint.startsWith("Hold OK") ? () -> Toasts.show(a, "Held OK on: " + title, Toasts.OK, 2500) : null; // (a sample: shows which card had the key)
        show(a, eyebrow, who, art, 0, null, title, sub, hint, more, 12_000, held, false);
    }

    /**
     * A card with the game's box art (fetched when it isn't known yet) and the person's small avatar on its corner.
     * name, slug: the game as the news gave it, the stand-in's words when RomM can't say more.
     */
    private static void artCard(Activity a, String eyebrow, String who, int romId, String name, String slug, String base,
                                String title, String sub, String hint, String more, long ms, Runnable action) {
        artCard(a, eyebrow, who, romId, name, slug, base, title, sub, hint, more, ms, action, null);
    }

    /** game: the card is about this game ({@link #gameKey}); an earlier card about it goes instead of staying above. */
    private static void artCard(Activity a, String eyebrow, String who, int romId, String name, String slug, String base,
                                String title, String sub, String hint, String more, long ms, Runnable action, String game) {
        boolean art = romId > 0 && base != null;
        show(a, eyebrow, who, null, art ? romId : 0, art ? base : null, new String[]{name, slug}, title, sub, hint, more, ms, action, false, game);
    }

    /** line: a party chat line (the next line may replace it; it never pushes an offer away). */
    private static void show(final Activity a, final String eyebrow, final String who, final android.graphics.drawable.Drawable art,
                             final int artRom, final String artBase, final String title, final String sub, final String hint, final String more, final long ms,
                             final Runnable action, final boolean line) {
        show(a, eyebrow, who, art, artRom, artBase, null, title, sub, hint, more, ms, action, line, null);
    }

    /**
     * game: which game the card is about (null: none); a card about the same game already up is taken down first.
     * artGame: {name, slug} of the game artRom is, for its stand-in when RomM can't say (null: none).
     */
    private static void show(final Activity a, final String eyebrow, final String who, final android.graphics.drawable.Drawable art,
                             final int artRom, final String artBase, final String[] artGame, final String title, final String sub, final String hint, final String more, final long ms,
                             final Runnable action, final boolean line, final String game) {
        if (covered(a)) { // not over a dialog or a trailer: it shows when that closes
            if (line) for (int i = waiting.size() - 1; i >= 0; i--) if (waiting.get(i).line && waiting.get(i).a == a) waiting.remove(i);
            if (waiting.size() >= 6) waiting.remove(0);
            waiting.add(new Waiting(a, () -> show(a, eyebrow, who, art, artRom, artBase, artGame, title, sub, hint, more, ms, action, line, game), line));
            return;
        }
        if (!(a.getWindow().getDecorView() instanceof FrameLayout)) return;
        // news about a game that already has a card (not joinable yet, now joinable): the new card takes its place
        if (game != null) {
            for (int i = older.size() - 1; i >= 0; i--) if (game.equals(GAME_OF.get(older.get(i)))) drop(older.remove(i));
            if (cardView != null && game.equals(GAME_OF.get(cardView))) {
                View old = cardView;
                cardView = null;
                cardAction = null;
                drop(old);
            }
        }
        // the card that is up moves above the new one and keeps its own time (a party line replaces the line before it)
        if (cardView != null) {
            View old = cardView;
            cardView = null;
            if (old.getParent() == a.getWindow().getDecorView() && !(line && partyCardUp)) { older.add(0, old); offer(old, false); }
            else drop(old);
        }
        for (int i = older.size() - 1; i >= 0; i--) if (older.get(i).getParent() != a.getWindow().getDecorView()) drop(older.remove(i));
        int most = a instanceof StreamActivity ? 1 : 2; // over a game the stack stays small
        while (older.size() > most) drop(older.remove(older.size() - 1));
        MAIN.removeCallbacks(hide);
        UiSounds.popup(a, true);
        FrameLayout root = (FrameLayout) a.getWindow().getDecorView();
        final float k = Look.k(a);
        int ac = accent(eyebrow);
        FrameLayout c = new FrameLayout(a);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Look.CARD_96);
        bg.setCornerRadius(22 * k);
        bg.setStroke(Math.max(1, Math.round(k)), Look.KEY);
        c.setBackground(bg);
        c.setClipToOutline(true);
        c.setElevation(18 * k);
        LinearLayout row = new LinearLayout(a);
        row.setGravity(Gravity.CENTER_VERTICAL); // the picture and the words sit centred on each other
        final boolean poster = art != null || artRom > 0;
        // left: the game's art with the person on its corner, the person (avatar), or an info disc
        View left;
        int leftW = 68, leftH = 68;
        if (poster) {
            FrameLayout f = new FrameLayout(a);
            f.setClipChildren(false);
            android.widget.ImageView iv = new android.widget.ImageView(a);
            if (art != null) iv.setImageDrawable(art);
            else TogetherData.cover(a, iv, artBase, artRom, Math.round(POSTER_W * k), Math.round(POSTER_H * k),
                    artGame == null ? null : artGame[0], artGame == null ? null : artGame[1]);
            iv.setScaleType(android.widget.ImageView.ScaleType.CENTER_CROP);
            iv.setBackgroundColor(Look.RAISED); // the card's own round corners cut it
            f.addView(iv, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            if (who != null && !who.isEmpty()) {
                int ring = Math.round(4 * k);
                TextView av = line(a, who.substring(0, 1).toUpperCase(java.util.Locale.ROOT), 18 * k, Look.WHITE, true);
                av.setGravity(Gravity.CENTER);
                android.graphics.drawable.LayerDrawable ld = new android.graphics.drawable.LayerDrawable(
                        new android.graphics.drawable.Drawable[]{Look.oval(Look.CARD), Look.oval(Look.face(who))});
                ld.setLayerInset(1, ring, ring, ring, ring);
                av.setBackground(ld);
                // a 40 px avatar 12 past the art's right edge and 10 below it, in a 4 px card-coloured ring
                FrameLayout.LayoutParams vl = new FrameLayout.LayoutParams(Math.round(40 * k) + 2 * ring, Math.round(40 * k) + 2 * ring, Gravity.BOTTOM | Gravity.END);
                vl.rightMargin = -Math.round(14 * k) - ring;
                vl.bottomMargin = Math.round(12 * k);
                f.addView(av, vl);
            }
            left = f;
            leftW = POSTER_W;
            row.setClipChildren(false);
            row.setMinimumHeight(Math.round(POSTER_H * k));
        } else if (who != null && !who.isEmpty()) {
            TextView av = line(a, who.substring(0, 1).toUpperCase(java.util.Locale.ROOT), 30 * k, Look.WHITE, true);
            av.setGravity(Gravity.CENTER);
            av.setBackground(Look.oval(Look.face(who)));
            left = av;
        } else {
            android.widget.ImageView iv = new android.widget.ImageView(a);
            boolean update = "UPDATE".equals(eyebrow); // a new version: the arrow, in the card's colour
            iv.setImageDrawable(Icons.draw(update ? Icons.I.SPARKLE : Icons.I.INFO, update ? ac : Look.LAVENDER));
            int p = Math.round(19 * k);
            iv.setPadding(p, p, p, p);
            iv.setBackground(Look.oval(Look.KEY));
            left = iv;
        }
        // a game's box art fills the card's left side, edge to edge; a face or the info disc sits inside the padding
        LinearLayout.LayoutParams al = new LinearLayout.LayoutParams(Math.round(leftW * k), poster ? ViewGroup.LayoutParams.MATCH_PARENT : Math.round(leftH * k));
        if (!poster) al.leftMargin = Math.round(20 * k);
        row.addView(left, al);
        LinearLayout col = new LinearLayout(a);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(0, Math.round(16 * k), Math.round(20 * k), Math.round(16 * k));
        // kind: a dot and the words in the card's colour
        TextView e = line(a, eyebrow, 14 * k, ac, true);
        Look.caps(e, 0.12f);
        GradientDrawable dot = Look.oval(ac);
        dot.setBounds(0, 0, Math.round(8 * k), Math.round(8 * k));
        e.setCompoundDrawables(dot, null, null, null);
        e.setCompoundDrawablePadding(Math.round(8 * k));
        e.setGravity(Gravity.CENTER_VERTICAL);
        e.setSingleLine(true);
        col.addView(e);
        TextView t = line(a, title, 24 * k, Look.TEXT, true);
        t.setMaxLines(2);
        Look.lineHeight(t, 1.2f);
        t.setPadding(0, Math.round(5 * k), 0, 0);
        col.addView(t);
        if (sub != null && !sub.isEmpty()) {
            TextView g = line(a, sub, 17 * k, Look.MUTED, false);
            boolean words = who != null && who.equals(title); // a message or a chat line: its words, not a game name
            if (words) g.setMaxLines(5); else g.setSingleLine(true); // a whole message (200 letters at most) fits: nobody opens a menu mid-game to read the rest
            if (words && sub.length() <= 3) { g.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, 30 * k); g.setTextColor(Look.TEXT); } // a reaction: big
            Look.lineHeight(g, 1.25f);
            g.setPadding(0, Math.round(4 * k), 0, 0);
            col.addView(g);
        }
        if (hint != null) {
            if (hint.startsWith("Hold OK to ")) {
                String rest = hint.substring("Hold OK to ".length()), or = null;
                // joining people is green on every card (the board's .act); other actions (reply, open) the card's colour
                int actColor = rest.startsWith("join") ? Look.GREEN : ac;
                int dotAt = rest.indexOf("  \u00b7  ");
                if (dotAt >= 0) { or = rest.substring(dotAt + 5).trim(); rest = rest.substring(0, dotAt); }
                if (!rest.isEmpty()) rest = Character.toUpperCase(rest.charAt(0)) + rest.substring(1);
                final boolean finger = Device.touch(a); // a phone or tablet: the card is tapped
                if (or == null && !finger) or = "or hold Select"; // both keys take every offer (key()): every card says so
                if (finger && or != null && or.startsWith("or hold Select")) or = null;
                LinearLayout act = new LinearLayout(a);
                act.setTag(OFFER);
                act.setGravity(Gravity.CENTER_VERTICAL);
                act.setPadding(0, Math.round(10 * k), 0, 0);
                TextView key = line(a, finger ? "Tap" : "Hold OK", 17 * k, actColor, true);
                key.setGravity(Gravity.CENTER);
                key.setPadding(Math.round(13 * k), 0, Math.round(13 * k), 0);
                key.setBackground(Look.round(a, actColor == Look.GREEN ? Look.GREEN_BG : Look.tint(actColor), 12));
                LinearLayout.LayoutParams kl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, Math.round(30 * k));
                kl.rightMargin = Math.round(10 * k);
                act.addView(key, kl);
                TextView what = line(a, rest, 17 * k, actColor, true);
                what.setSingleLine(true);
                act.addView(what);
                if (or != null && !or.isEmpty()) {
                    TextView o = line(a, "\u00b7 " + or, 17 * k, Look.DIM, false);
                    o.setSingleLine(true);
                    o.setPadding(Math.round(8 * k), 0, 0, 0);
                    act.addView(o, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
                }
                col.addView(act);
            } else {
                boolean body = "MESSAGE".equals(eyebrow); // a notification's text
                TextView h = line(a, hint, 17 * k, body ? Look.MUTED : ac, !body);
                h.setMaxLines(3);
                h.setPadding(0, Math.round(10 * k), 0, 0);
                col.addView(h);
            }
        }
        if (more != null) {
            TextView m = line(a, more, 17 * k, Look.DIM, false);
            m.setMaxLines(2);
            m.setPadding(0, Math.round(6 * k), 0, 0);
            col.addView(m);
        }
        // the card is as wide as its words need, up to CARD_W: a short message makes a short card, not an empty one
        int gap = poster ? 28 : 18;
        // upright on a phone: no wider than the screen between its edges
        float cardW = Look.narrow(a) ? Math.min(CARD_W, Look.dw(a) - 2 * Look.edge(a)) : CARD_W;
        int room = Math.round((cardW - (poster ? POSTER_W : 20 + leftW) - gap - 20) * k);
        for (int i = 0; i < col.getChildCount(); i++) if (col.getChildAt(i) instanceof TextView) ((TextView) col.getChildAt(i)).setMaxWidth(room);
        LinearLayout.LayoutParams cl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        cl.leftMargin = Math.round(gap * k);
        row.addView(col, cl);
        row.setMinimumWidth(Math.round(360 * k));
        // the words set the width; the timer line under them follows it (a column does that, a frame would stretch)
        LinearLayout stack = new LinearLayout(a);
        stack.setOrientation(LinearLayout.VERTICAL);
        stack.setClipChildren(false);
        stack.addView(row, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        c.addView(stack, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        // the timer: a line along the bottom that runs out with the card
        FrameLayout timer = new FrameLayout(a);
        timer.setBackgroundColor(Look.TIMER_TRACK);
        View fill = new View(a);
        fill.setBackgroundColor(ac);
        fill.setPivotX(0);
        timer.addView(fill, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        stack.addView(timer, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Math.round(4 * k)));
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM | Gravity.END);
        lp.setMargins(0, 0, Math.round((Look.narrow(a) ? Look.edge(a) : Look.safeX(a, 48)) * k), Math.round(Look.noticeBottom(a) * k));
        c.setFocusable(false);
        // by finger the card itself is the button for its offer (the newest card only: an older one's offer has gone)
        final long tappable = android.os.SystemClock.uptimeMillis() + Hands.ARRIVE_MS + Hands.GRACE_MS;
        if (action != null && Device.touch(a)) c.setOnClickListener(v -> {
            if (c != cardView || cardAction != action || android.os.SystemClock.uptimeMillis() < tappable) return;
            hideCard();
            action.run();
        });
        root.addView(c, lp);
        cornerChanged(c);
        // fades in, rising into the corner; with others up, after they have moved up out of its place
        if (!older.isEmpty() || Toasts.upOn(a)) Motion.inAfterPush(c); else Motion.in(c);
        fill.animate().scaleX(0f).setDuration(ms).setInterpolator(new android.view.animation.LinearInterpolator()).start();
        cardView = c;
        cardAction = action;
        if (action != null) ACTION_OF.put(c, action);
        partyCardUp = line;
        if (game != null) GAME_OF.put(c, game);
        final Runnable gone = () -> { if (c == cardView) hideCard(); else if (older.remove(c)) leave(c); };
        c.setTag(gone);
        MAIN.postDelayed(gone, ms);
        c.addOnLayoutChangeListener((v, l, t2, r, b, ol, ot, or2, ob) -> { restack(); Toasts.restack(); }); // its height is known now: the ones above sit on it
    }

    /** Cards that were up when a newer one came: newest first, drawn above it, each until its own time is over. */
    private static final List<View> older = new ArrayList<>();

    /** The game each card on screen is about (PLAYING NOW, a party's game), by card. */
    private static final java.util.Map<View, String> GAME_OF = new java.util.WeakHashMap<>();

    private static void drop(View v) {
        GAME_OF.remove(v);
        if (v.getTag() instanceof Runnable) MAIN.removeCallbacks((Runnable) v.getTag());
        if (v.getParent() instanceof ViewGroup) { ((ViewGroup) v.getParent()).removeView(v); cornerChanged(v); }
    }

    /** A card whose time is up, or that was answered: it fades out (Motion), then is gone as with drop. */
    private static void leave(final View v) {
        GAME_OF.remove(v);
        ACTION_OF.remove(v);
        if (v.getTag() instanceof Runnable) MAIN.removeCallbacks((Runnable) v.getTag());
        if (!(v.getParent() instanceof ViewGroup)) return;
        v.setOnClickListener(null);
        Motion.out(v, () -> { restack(); cornerChanged(v); }); // it fades first; then the ones above come down into its place
    }

    /** Puts the older cards above the newest one (or in its place when it has gone), right edges in line; each glides to its new place. */
    private static void restack() {
        if (older.isEmpty() && !cardUp()) return;
        android.content.Context c = (cardUp() ? cardView : older.get(0)).getContext();
        float k = Look.k(c);
        int y = Math.round(Look.noticeBottom(c) * k), gap = Math.round(12 * k);
        if (cardUp()) { // (one that was above and is the lowest now comes down to the line)
            FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) cardView.getLayoutParams();
            if (lp.bottomMargin != y) { int by = y - lp.bottomMargin; lp.bottomMargin = y; cardView.setLayoutParams(lp); Motion.moved(cardView, by); }
            y += cardView.getHeight() + gap;
        }
        for (View v : older) {
            FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) v.getLayoutParams();
            if (lp.bottomMargin != y) { int by = y - lp.bottomMargin; lp.bottomMargin = y; v.setLayoutParams(lp); Motion.moved(v, by); }
            y += v.getHeight() + gap;
        }
    }

    /** What holding OK does on each card that is up, kept so a card that was pushed up has it again once it is the lowest. */
    private static final java.util.Map<View, Runnable> ACTION_OF = new java.util.WeakHashMap<>();
    private static final String OFFER = "offer";

    /** A card's "Hold OK ..." line: clear on the lowest card (the key is its), faded on one above it. */
    private static void offer(View card, boolean on) {
        View o = card.findViewWithTag(OFFER);
        if (o != null) o.animate().alpha(on ? 1f : .3f).setDuration(Motion.OUT_MS).start();
    }

    private static final int CARD_W = 600, POSTER_W = 112, POSTER_H = 152; // the box art on a card, in design px

    private static TextView line(Activity a, String s, float px, int color, boolean bold) {
        TextView t = new TextView(a);
        t.setText(s);
        t.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, px);
        t.setTextColor(color);
        t.setIncludeFontPadding(false);
        t.setTypeface(Look.font(bold ? 700 : 400)); // the app's own letters, as on every screen
        t.setEllipsize(android.text.TextUtils.TruncateAt.END);
        return t;
    }

    // ---- holding OK / Select while a card with an offer is up --------------------------------------------

    private static long heldAt; // > 0: OK or Select went down at this time; -1: the offer was taken, swallow until up
    private static final Runnable holdFired = () -> {
        boolean card = cardUp() && cardAction != null; // a card's offer first; else a note's undo (Toasts.undoable)
        Runnable r = card ? cardAction : Toasts.offerOn(front);
        if (heldAt <= 0 || r == null) return;
        heldAt = -1;
        if (card) hideCard(); else Toasts.taken();
        heldAt = -1;
        r.run();
    };

    /**
     * Called first for every key of our screens. While an offer card is up, OK and Select are watched: held for 0.6 s
     * they take the offer; a short OK is a normal OK (pass = send the press on). True: the key was used up here.
     */
    static boolean key(Activity a, android.view.KeyEvent e, Pass pass) {
        int k = e.getKeyCode();
        boolean ok = k == android.view.KeyEvent.KEYCODE_DPAD_CENTER || k == android.view.KeyEvent.KEYCODE_ENTER;
        boolean select = k == android.view.KeyEvent.KEYCODE_BUTTON_SELECT;
        if (!ok && !select) return false;
        if (heldAt == -1) { // after a hold that was taken: nothing of this press reaches the screen
            if (e.getAction() == android.view.KeyEvent.ACTION_UP) heldAt = 0;
            return true;
        }
        if (front != a || !((cardUp() && cardAction != null && cardView.getRootView() == a.getWindow().getDecorView()) || Toasts.offerOn(a) != null) || TrailerPlayer.isUp(a)) { heldAt = 0; return false; } // (hidden under a trailer: OK is the trailer's)
        if (e.getAction() == android.view.KeyEvent.ACTION_DOWN) {
            if (e.getRepeatCount() == 0) { heldAt = e.getEventTime(); MAIN.removeCallbacks(holdFired); MAIN.postDelayed(holdFired, Look.HOLD_MS); }
            // the system's own "this is a long press" (remotes that repeat the key say it this way)
            else if (heldAt > 0 && (e.getFlags() & android.view.KeyEvent.FLAG_LONG_PRESS) != 0) { MAIN.removeCallbacks(holdFired); holdFired.run(); }
            return true; // held back: a long OK must not also open what is under the cursor
        }
        MAIN.removeCallbacks(holdFired);
        long h = heldAt;
        heldAt = 0;
        if (h > 0 && ok) pass.shortPress(k); // let go early: an ordinary OK
        return true;
    }

    interface Pass { void shortPress(int keyCode); }

    /** Into that game as another player (RomM's Join; no link needed on the same server). */
    static void join(Activity a, LibraryActivity.Playing p, String base) {
        if (isPartyGame(p)) { Party.follow(a); return; } // (from Home, Play together or a card: back to the party after it)
        // play or watch, asked once here; inside the game either is one row away (the game menu's Party tab)
        Ui.dialog(a, "Join " + p.host + "’s game").setItems(new CharSequence[]{"Join as a player", "Watch"},
                new Icons.Icon[]{Icons.I.PAD, Icons.I.PLAYCIRCLE}, (d, w) -> join(a, p, base, false, w == 1)).show();
    }

    /** That game is the one our party is playing and this TV isn't in it yet. */
    static boolean isPartyGame(LibraryActivity.Playing p) {
        LibraryActivity.Playing g = Party.playing();
        return g != null && p != null && !Party.inGame && g.romId == p.romId && g.host.equalsIgnoreCase(p.host);
    }

    /** party: the party's game (the screen goes back to the party when the host's game ends). */
    static void join(Activity a, LibraryActivity.Playing p, String base, boolean party) { join(a, p, base, party, false); }

    /** watch: joined with "Watch": no player seat until this device takes one (WatchChoice). */
    static void join(Activity a, LibraryActivity.Playing p, String base, boolean party, boolean watch) {
        Store.Server s = new Store(a).active();
        if (s == null || base == null) return;
        DebugLog.add(a, DebugLog.EVENT, "Join " + p.host + "'s game " + p.romId + (party ? " (party)" : "") + (watch ? " (to watch)" : ""));
        kept.askedAt = 0; // whatever comes of it (joined, or the game was gone), the list is looked at again on the way back
        a.startActivity(Library.streamIntent(a, s, p.romId, base)
                .putExtra(StreamActivity.EXTRA_JOIN_PLATFORM, p.platform)
                .putExtra(StreamActivity.EXTRA_JOIN_CONTAINER, p.container)
                .putExtra(StreamActivity.EXTRA_JOIN_HOST, p.host)
                .putExtra(StreamActivity.EXTRA_PARTY, party)
                .putExtra(StreamActivity.EXTRA_WATCH, watch));
    }
}
