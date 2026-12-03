package com.yosemite.arcade;

import android.app.Activity;
import android.graphics.Typeface;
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
 * What the other people on this server are doing, while any of Arcade TV's own screens is in front: who started
 * playing, whose game can be joined, invites and messages. RomM is asked every 40 seconds (and at once when its live
 * feed says something changed). News shows as a card in the bottom right corner, the way game consoles do it: it
 * doesn't take the remote away, and goes by itself. Holding OK (Select on a controller) while the card is up takes
 * its offer: join the game, or open the game's page. The library's Home row and the Play together screen list the
 * same people the whole time.
 * Nothing is asked while a game is on screen, and nothing can reach a TV that isn't showing Arcade TV.
 */
final class PlayingWatch {

    /** A screen that shows the list itself (the library's Home row). Called on the main thread when it changed. */
    interface Listener { void playing(List<LibraryActivity.Playing> now); }

    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final long EVERY_MS = 40_000;
    private static final long TOGETHER_MS = 10_000; // the Play together screen is where you wait for someone
    private static final long FRESH_MS = 15_000;

    private static long every() { return front instanceof TogetherActivity ? TOGETHER_MS : EVERY_MS; }

    /** Look now (a press on something about playing together): at most once every 3 s. */
    static void now() {
        if (front == null || System.currentTimeMillis() - askedAt < 3000) return;
        ask();
    }
    private static final Set<String> told = new HashSet<>(); // people + games already shown on a card: once each
    private static boolean first = true;                     // the first answer after the app starts
    private static Activity front;
    private static Listener listener;
    private static String lastKeys = "";
    private static long askedAt;
    private static final Runnable tick = PlayingWatch::ask;

    private PlayingWatch() { }

    static void resume(Activity a, Listener l) {
        front = a;
        listener = l;
        MAIN.removeCallbacks(tick);
        long since = System.currentTimeMillis() - askedAt;
        // Coming to a screen is a reason to look: Play together at once, any other screen when the last answer is
        // older than a quarter of a minute (back from a game, from Settings, ...).
        boolean together = a instanceof TogetherActivity;
        MAIN.postDelayed(tick, together ? (since >= 3000 ? 300 : 3000 - since) : since >= FRESH_MS ? 1000 : every() - since);
        // RomM's live feed: asks again the moment someone starts or stops playing, instead of at the next check
        MAIN.removeCallbacks(quiet);
        Store.Server s = new Store(a).active();
        String base = s == null ? null : Library.known(s);
        // (and once more a few seconds later: RomM says "started playing" just before the game can be joined)
        if (base != null) Presence.listen(base, () -> { askedAt = 0; ask(); MAIN.removeCallbacks(again); MAIN.postDelayed(again, 7000); });
        // the hangout: messages, invites and parties from the other Arcade TVs on this server
        Hangout.listen(HANG);
        Party.hook(a); // (also when not in a party: a party that still lists this TV hears that it isn't in it)
        Hangout.hold(a, PlayingWatch.class, base);
        PartyCall.attach(a); // in a party: its voices and camera tiles follow you to this screen
        MAIN.removeCallbacks(drain);
        MAIN.postDelayed(drain, 1500);
        // the party's game started while Arcade TV was in the background: offer it (the party screen has its own button)
        if (Party.missedGame && !(a instanceof PartyActivity)) MAIN.postDelayed(() -> {
            org.json.JSONObject g = Party.game;
            if (front != a || !Party.missedGame || Party.inGame || g == null) return;
            Party.missedGame = false;
            PartyService.say(a, "");
            card(a, "PARTY", g.optString("host") + " started " + g.optString("rom_name", "the game"),
                    "Hold OK to join  ·  Select on a controller", null, 30_000, () -> Party.follow(a));
        }, 800);
    }

    private static final Runnable drain = () -> { if (front != null && !cardUp()) Hangout.drain(PlayingWatch::hangout); };

    /** The screen of ours in front (null: a game, the website, or another app). */
    static Activity front() { return front; }

    private static final Hangout.Listener HANG = PlayingWatch::hangout;

    /** Messages from other Arcade TVs (the hangout), shown as the corner card on our screens. */
    private static boolean hangout(String type, final String from, org.json.JSONObject m) {
        final Activity a = front;
        if (a == null || a.isFinishing()) return false; // waits for the next of our screens
        Store.Server s = new Store(a).active();
        final String base = s == null ? null : Library.known(s);
        String who = from.isEmpty() ? "Someone" : from;
        switch (type) {
            case "msg":
                card(a, "MESSAGE", who + ":  " + m.optString("text"), "Hold OK to reply", null, 20_000,
                        () -> Messages.reply(a, base, from));
                return true;
            case "invite": {
                final LibraryActivity.Playing p = new LibraryActivity.Playing();
                p.host = m.optString("host", from);
                p.game = m.optString("rom_name");
                p.romId = m.optInt("rom_id");
                p.platform = m.optString("platform");
                p.container = m.optString("container");
                p.joinable = true;
                p.streamed = true;
                told.add(p.key());
                if (m.optBoolean("auto") && askedFor(from, p.romId)) { // we asked, they said yes: straight in
                    asked.remove(from.toLowerCase(java.util.Locale.ROOT));
                    android.widget.Toast.makeText(a.getApplicationContext(), who + " let you in. Joining…", android.widget.Toast.LENGTH_LONG).show();
                    join(a, p, base);
                    return true;
                }
                card(a, "INVITE", who + " invites you to play " + (p.game.isEmpty() ? "a game" : p.game),
                        "Hold OK to join  ·  Select on a controller", null, 25_000, () -> join(a, p, base));
                return true;
            }
            case "answer":
                if (m.optBoolean("ok")) card(a, "ASK TO JOIN", who + " said yes", "You join as soon as their game is open to others", null, 12_000, null);
                else {
                    asked.remove(from.toLowerCase(java.util.Locale.ROOT));
                    card(a, "ASK TO JOIN", who + " " + m.optString("text", "can't let you in right now"), null, null, 12_000, null);
                }
                return true;
            case "party-invite": {
                final String pid = m.optString("pid"), partyHost = m.optString("host", from);
                if (pid.equals(Party.id)) return true; // already in it
                card(a, "PARTY", who + " invites you to " + (partyHost.equalsIgnoreCase(from) ? "a party" : partyHost + "'s party"),
                        "Hold OK to join the party  ·  Select on a controller", null, 30_000, () -> {
                    if (Party.in()) Party.leave();
                    Party.join(a, pid, partyHost);
                    a.startActivity(Party.screen(a));
                });
                return true;
            }
            default:
                return false;
        }
    }

    // ---- ask to join ----------------------------------------------------------------------------

    private static final java.util.Map<String, long[]> asked = new java.util.HashMap<>(); // host -> {rom, when}

    /** A party chat line (or "Sam joined the party") while one of our screens other than the party is in front. */
    static void partyLine(final String from, String text) {
        final Activity a = front;
        if (a == null || a.isFinishing() || a instanceof PartyActivity) return; // (away: the party screen's log keeps it)
        if (cardUp() && cardAction != null && !partyCardUp) return; // an offer (invite, join) is on screen: not over it
        boolean said = !from.isEmpty();
        card(a, "PARTY", said ? from + ":  " + text : text, said ? "Hold OK to answer the party" : "Hold OK to open the party",
                null, 10_000, said ? () -> Messages.pickText(a, "Say what to the party?", Party::say) : () -> a.startActivity(Party.screen(a)));
        partyCardUp = true;
    }

    private static boolean partyCardUp; // the card on screen is a party line (the next line may replace it)

    private static boolean askedFor(String host, int romId) {
        long[] w = asked.get(host.toLowerCase(java.util.Locale.ROOT));
        return w != null && System.currentTimeMillis() - w[1] < 10 * 60_000L;
    }

    /** Can we ask this person to let us into their game? (a streamed game, and their Arcade TV is in the hangout) */
    static boolean canAsk(LibraryActivity.Playing p) {
        return p != null && !p.joinable && p.streamed && Hangout.online(p.host);
    }

    /** "Can I join?" to the host's TV: they get it in their game; yes opens the game and lets us in by itself. */
    static void ask(Activity a, LibraryActivity.Playing p) {
        try {
            boolean sent = Hangout.send("ask", new org.json.JSONObject().put("rom_id", p.romId).put("rom_name", p.game), p.host);
            if (sent) asked.put(p.host.toLowerCase(java.util.Locale.ROOT), new long[]{p.romId, System.currentTimeMillis()});
            android.widget.Toast.makeText(a.getApplicationContext(), sent
                    ? "Asked " + p.host + ". You join by yourself as soon as they say yes."
                    : "Couldn't ask: " + p.host + "'s Arcade TV isn't reachable right now.", android.widget.Toast.LENGTH_LONG).show();
            DebugLog.add(a, DebugLog.EVENT, "Asked " + p.host + " to join " + p.romId + (sent ? "" : " (not sent)"));
        } catch (Exception ignored) { }
    }

    private static final Runnable quiet = Presence::quiet;
    private static final Runnable again = () -> { askedAt = 0; ask(); };

    static void pause(Activity a) {
        if (front != a) return;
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
        if (a == null || a.isFinishing()) return;
        MAIN.removeCallbacks(tick);
        MAIN.postDelayed(tick, every());
        final Store.Server s = new Store(a).active();
        final String base = s == null ? null : Library.known(s); // only an address that already answered: no probing here
        if (base == null) return;
        Hangout.hold(a, PlayingWatch.class, base); // (the address may not have been known when the screen came up)
        askedAt = System.currentTimeMillis();
        Library.WORK.execute(() -> {
            final List<LibraryActivity.Playing> now = Presence.everyone(base);
            final org.json.JSONArray notes = Presence.notifications(base); // messages and invites (RomM 5.5+), else null
            MAIN.post(() -> {
                if (front != a || a.isFinishing()) return;
                StringBuilder keys = new StringBuilder();
                Set<String> here = new HashSet<>();
                LibraryActivity.Playing fresh = null;
                for (LibraryActivity.Playing p : now) {
                    keys.append(p.key()).append(';');
                    here.add(p.key());
                    // news: a game you can join first, else someone who just started playing
                    if (!told.contains(p.key()) && (fresh == null || (p.joinable && !fresh.joinable))) fresh = p;
                }
                told.retainAll(here); // a game that ended and is started again later is news again
                told.addAll(here);
                if (!keys.toString().equals(lastKeys)) {
                    lastKeys = keys.toString();
                    if (listener != null) listener.playing(now);
                }
                boolean shown = notes != null && incoming(a, notes, base, now);
                // someone who was already playing when the app started is news only if their game can be joined
                if (!shown && fresh != null && (fresh.joinable || !first)) playingCard(a, fresh, base, now);
                first = false;
            });
        });
    }

    private static final Set<Integer> shownNotes = new HashSet<>();

    /**
     * Unread messages and invites from other people on the server: one card at a time, each once (and marked read
     * in RomM, so it isn't shown again on another screen). RomM's own notices (a scan finished, ...) are left for
     * RomM's website. True when a card went up.
     */
    private static boolean incoming(final Activity a, org.json.JSONArray notes, final String base, List<LibraryActivity.Playing> now) {
        for (int i = notes.length() - 1; i >= 0; i--) { // oldest first
            final org.json.JSONObject n = notes.optJSONObject(i);
            if (n == null || !n.isNull("read_at")) continue;
            final int id = n.optInt("id");
            if (shownNotes.contains(id)) continue;
            org.json.JSONObject actor = n.optJSONObject("actor");
            if (!"custom".equals(n.optString("kind")) || actor == null || actor.optInt("id") == Presence.myId()) { shownNotes.add(id); continue; }
            if (cardUp() && cardAction != null) return true; // an offer is on screen: this one follows it
            shownNotes.add(id);
            Library.WORK.execute(() -> Presence.read(base, id));
            final String from = RommApi.str(actor, "username");
            org.json.JSONObject data = n.optJSONObject("data");
            final org.json.JSONObject inv = data == null ? null : data.optJSONObject("arcade_tv");
            long age = System.currentTimeMillis() - StreamScreens.isoTime(RommApi.str(n, "created_at"));
            if (inv != null && "invite".equals(inv.optString("type")) && inv.optInt("rom_id") > 0 && age < 30 * 60_000L) {
                final LibraryActivity.Playing p = new LibraryActivity.Playing();
                p.host = inv.optString("host", from);
                p.game = inv.optString("rom_name");
                p.romId = inv.optInt("rom_id");
                p.platform = inv.optString("platform");
                p.container = inv.optString("container");
                p.joinable = true;
                told.add(p.key()); // this card is the news about that game
                card(a, "INVITE", from + " invites you to play " + (p.game.isEmpty() ? "a game" : p.game),
                        "Hold OK to join  ·  Select on a controller", others(now, p), 25_000, () -> join(a, p, base));
            } else {
                String title = RommApi.str(n, "title"), body = RommApi.str(n, "body");
                card(a, "MESSAGE", (from.isEmpty() ? "" : from + ":  ") + title, body.isEmpty() ? null : body, others(now, null), 15_000, null);
            }
            return true;
        }
        return false;
    }

    private static void playingCard(final Activity a, final LibraryActivity.Playing p, final String base, List<LibraryActivity.Playing> now) {
        String who = p.host.isEmpty() ? "Someone" : p.host;
        String what = who + " is playing " + (p.game.isEmpty() ? "a game" : p.game);
        if (p.joinable && isPartyGame(p)) { // the party's game: the party card says it (and says it once)
            if (cardUp() && cardAction != null) return;
            Party.missedGame = false;
            PartyService.say(a, "");
            card(a, "PARTY", who + " started " + (p.game.isEmpty() ? "the game" : p.game), "Hold OK to join  ·  Select on a controller",
                    others(now, p), 30_000, () -> Party.follow(a));
            return;
        }
        if (p.joinable) card(a, "PLAYING NOW", what, "Hold OK to join  ·  Select on a controller", others(now, p), 15_000, () -> join(a, p, base));
        else if (canAsk(p)) card(a, "PLAYING NOW", what, "Hold OK to ask to join", others(now, p), 12_000, () -> ask(a, p));
        else card(a, "PLAYING NOW", what, "Hold OK to see the game", others(now, p), 9000, () -> Library.openPage(a, p.romId));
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

    // ---- the corner card ---------------------------------------------------------------------------------

    private static View cardView;
    private static Runnable cardAction;
    private static final Runnable hide = PlayingWatch::hideCard;

    private static boolean cardUp() { return cardView != null && cardView.getParent() != null; }

    private static void hideCard() {
        MAIN.removeCallbacks(hide);
        MAIN.removeCallbacks(holdFired);
        heldAt = 0;
        View v = cardView;
        cardView = null;
        cardAction = null;
        if (v != null && v.getParent() instanceof ViewGroup) ((ViewGroup) v.getParent()).removeView(v);
        if (front != null) { MAIN.postDelayed(again, 800); MAIN.postDelayed(drain, 900); } // a message that waited behind this card
    }

    /** eyebrow: small caps line; title: the news; hint: what holding OK does (or more text); more: other activity. */
    private static void card(Activity a, String eyebrow, String title, String hint, String more, long ms, Runnable action) {
        partyCardUp = false;
        if (cardView != null) { View old = cardView; cardView = null; if (old.getParent() instanceof ViewGroup) ((ViewGroup) old.getParent()).removeView(old); }
        MAIN.removeCallbacks(hide);
        FrameLayout root = a.findViewById(android.R.id.content);
        if (root == null) return;
        float k = a.getResources().getDisplayMetrics().widthPixels / 1920f;
        LinearLayout c = new LinearLayout(a);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setPadding(Math.round(28 * k), Math.round(22 * k), Math.round(28 * k), Math.round(22 * k));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0xF21F1035);
        bg.setCornerRadius(22 * k);
        bg.setStroke(Math.max(1, Math.round(2 * k)), action != null ? LibraryUi.ACCENT : LibraryUi.KEY);
        c.setBackground(bg);
        c.setElevation(24 * k);
        TextView e = line(a, eyebrow, 15 * k, LibraryUi.EYEBROW, true);
        e.setLetterSpacing(0.16f);
        c.addView(e);
        TextView t = line(a, title, 26 * k, LibraryUi.TEXT, true);
        t.setMaxLines(2);
        t.setPadding(0, Math.round(6 * k), 0, 0);
        c.addView(t);
        if (hint != null) {
            TextView h = line(a, hint, 19 * k, action != null ? LibraryUi.GREEN : LibraryUi.SOFT, action != null);
            h.setMaxLines(3);
            h.setPadding(0, Math.round(8 * k), 0, 0);
            c.addView(h);
        }
        if (more != null) {
            TextView m = line(a, more, 16 * k, LibraryUi.MUTED, false);
            m.setMaxLines(2);
            m.setPadding(0, Math.round(10 * k), 0, 0);
            c.addView(m);
        }
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(Math.round(620 * k), ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM | Gravity.END);
        lp.setMargins(0, 0, Math.round(64 * k), Math.round(56 * k));
        c.setFocusable(false);
        c.setAlpha(0f);
        c.setTranslationY(30 * k);
        root.addView(c, lp);
        c.animate().alpha(1f).translationY(0).setDuration(220).start();
        cardView = c;
        cardAction = action;
        MAIN.postDelayed(hide, ms);
    }

    private static TextView line(Activity a, String s, float px, int color, boolean bold) {
        TextView t = new TextView(a);
        t.setText(s);
        t.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, px);
        t.setTextColor(color);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setEllipsize(android.text.TextUtils.TruncateAt.END);
        return t;
    }

    // ---- holding OK / Select while a card with an offer is up --------------------------------------------

    private static long heldAt; // > 0: OK or Select went down at this time; -1: the offer was taken, swallow until up
    private static final Runnable holdFired = () -> {
        Runnable r = cardAction;
        if (heldAt <= 0 || r == null) return;
        heldAt = -1;
        hideCard();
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
        if (front != a || !cardUp() || cardAction == null) { heldAt = 0; return false; }
        if (e.getAction() == android.view.KeyEvent.ACTION_DOWN) {
            if (e.getRepeatCount() == 0) { heldAt = e.getEventTime(); MAIN.removeCallbacks(holdFired); MAIN.postDelayed(holdFired, 600); }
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
        join(a, p, base, false);
    }

    /** That game is the one our party is playing and this TV isn't in it yet. */
    static boolean isPartyGame(LibraryActivity.Playing p) {
        LibraryActivity.Playing g = Party.playing();
        return g != null && p != null && !Party.inGame && g.romId == p.romId && g.host.equalsIgnoreCase(p.host);
    }

    /** party: the party's game (the screen goes back to the party when the host's game ends). */
    static void join(Activity a, LibraryActivity.Playing p, String base, boolean party) {
        Store.Server s = new Store(a).active();
        if (s == null || base == null) return;
        DebugLog.add(a, DebugLog.EVENT, "Join " + p.host + "'s game " + p.romId + (party ? " (party)" : ""));
        askedAt = 0; // whatever comes of it (joined, or the game was gone), the list is looked at again on the way back
        a.startActivity(Library.streamIntent(a, s, p.romId, base)
                .putExtra(StreamActivity.EXTRA_JOIN_PLATFORM, p.platform)
                .putExtra(StreamActivity.EXTRA_JOIN_CONTAINER, p.container)
                .putExtra(StreamActivity.EXTRA_JOIN_HOST, p.host)
                .putExtra(StreamActivity.EXTRA_PARTY, party));
    }
}
