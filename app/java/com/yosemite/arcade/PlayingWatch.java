package com.yosemite.arcade;

import android.app.Activity;
import android.app.AlertDialog;
import android.os.Handler;
import android.os.Looper;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Who on this server has a game open to others right now. While any of Arcade TV's own screens is in front it asks
 * RomM every 40 seconds (one small request), and the first time a game shows up it offers it: "Sam is playing
 * Mario Kart. Join?". The library's Home row is kept up to date from the same answers.
 * Nothing is asked while a game is on screen, and nothing can reach a TV that isn't showing Arcade TV.
 */
final class PlayingWatch {

    /** A screen that shows the list itself (the library's Home row). Called on the main thread when it changed. */
    interface Listener { void playing(List<LibraryActivity.Playing> now); }

    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final long EVERY_MS = 40_000;
    private static final Set<String> offered = new HashSet<>(); // games already offered: one pop-up per game
    private static Activity front;
    private static Listener listener;
    private static AlertDialog showing;
    private static String lastKeys = "";
    private static long askedAt;
    private static final Runnable tick = PlayingWatch::ask;

    private PlayingWatch() { }

    static void resume(Activity a, Listener l) {
        front = a;
        listener = l;
        MAIN.removeCallbacks(tick);
        long since = System.currentTimeMillis() - askedAt;
        MAIN.postDelayed(tick, since >= EVERY_MS ? 4000 : EVERY_MS - since);
        // RomM's live feed: asks again the moment someone starts or stops playing, instead of at the next check
        MAIN.removeCallbacks(quiet);
        Store.Server s = new Store(a).active();
        String base = s == null ? null : Library.known(s);
        // (and once more a few seconds later: RomM says "started playing" just before the game can be joined)
        if (base != null) Presence.listen(base, () -> { askedAt = 0; ask(); MAIN.removeCallbacks(again); MAIN.postDelayed(again, 7000); });
    }

    private static final Runnable quiet = Presence::quiet;
    private static final Runnable again = () -> { askedAt = 0; ask(); };

    static void pause(Activity a) {
        if (front != a) return;
        front = null;
        listener = null;
        MAIN.removeCallbacks(tick);
        MAIN.postDelayed(quiet, 5000); // moving to another of our screens keeps the feed; leaving the app closes it
        if (showing != null) { try { showing.dismiss(); } catch (Exception ignored) { } showing = null; }
    }

    private static void ask() {
        final Activity a = front;
        if (a == null || a.isFinishing()) return;
        MAIN.removeCallbacks(tick);
        MAIN.postDelayed(tick, EVERY_MS);
        final Store.Server s = new Store(a).active();
        final String base = s == null ? null : Library.known(s); // only an address that already answered: no probing here
        if (base == null) return;
        askedAt = System.currentTimeMillis();
        Library.WORK.execute(() -> {
            final List<LibraryActivity.Playing> now = Presence.everyone(base);
            final org.json.JSONArray notes = Presence.notifications(base); // messages and invites (RomM 5.5+), else null
            MAIN.post(() -> {
                if (front != a || a.isFinishing()) return;
                if (notes != null) incoming(a, notes, base);
                StringBuilder keys = new StringBuilder();
                Set<String> here = new HashSet<>();
                LibraryActivity.Playing fresh = null;
                for (LibraryActivity.Playing p : now) {
                    keys.append(p.key()).append(';');
                    here.add(p.key());
                    if (fresh == null && p.joinable && !offered.contains(p.key())) fresh = p; // only games you can join pop up
                }
                offered.retainAll(here); // a game that ended and is opened again later is news again
                offered.addAll(here);
                if (!keys.toString().equals(lastKeys)) {
                    lastKeys = keys.toString();
                    if (listener != null) listener.playing(now);
                }
                if (fresh != null && showing == null) offer(a, fresh, base);
            });
        });
    }

    private static final Set<Integer> shownNotes = new HashSet<>();

    /**
     * Unread messages and invites from other people on the server: one prompt at a time, each once (and marked
     * read in RomM, so it isn't shown again on another screen). RomM's own notices (a scan finished, ...) are left
     * for RomM's website.
     */
    private static void incoming(final Activity a, org.json.JSONArray notes, final String base) {
        for (int i = notes.length() - 1; i >= 0; i--) { // oldest first
            final org.json.JSONObject n = notes.optJSONObject(i);
            if (n == null || !n.isNull("read_at")) continue;
            final int id = n.optInt("id");
            if (shownNotes.contains(id)) continue;
            org.json.JSONObject actor = n.optJSONObject("actor");
            if (!"custom".equals(n.optString("kind")) || actor == null || actor.optInt("id") == Presence.myId()) { shownNotes.add(id); continue; }
            if (showing != null) return; // the next one after this prompt is answered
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
                offered.add(p.key()); // this is the prompt for that game: no second one from the list
                showing = Ui.dialog(a, from + " invites you to play " + (p.game.isEmpty() ? "a game" : p.game))
                        .setMessage("Join their game? You play along in it with your own controller.")
                        .setPositiveButton("Join", (d, w) -> join(a, p, base))
                        .setNegativeButton("Not now", null)
                        .setOnDismissListener(d -> { showing = null; MAIN.postDelayed(again, 600); })
                        .show();
            } else {
                String title = RommApi.str(n, "title"), body = RommApi.str(n, "body");
                showing = Ui.dialog(a, from.isEmpty() ? "A message" : "From " + from)
                        .setMessage(title + (body.isEmpty() ? "" : "\n\n" + body))
                        .setPositiveButton("OK", null)
                        .setOnDismissListener(d -> { showing = null; MAIN.postDelayed(again, 600); })
                        .show();
            }
            return;
        }
    }

    private static void offer(final Activity a, final LibraryActivity.Playing p, final String base) {
        String who = p.host.isEmpty() ? "Someone on your server" : p.host;
        showing = Ui.dialog(a, who + " is playing" + (p.game.isEmpty() ? "" : " " + p.game))
                .setMessage("Join their game? You play along in it with your own controller.")
                .setPositiveButton("Join", (d, w) -> join(a, p, base))
                .setNegativeButton("Not now", null)
                .setOnDismissListener(d -> showing = null)
                .show();
    }

    /** Into that game as another player (RomM's Join; no link needed on the same server). */
    static void join(Activity a, LibraryActivity.Playing p, String base) {
        Store.Server s = new Store(a).active();
        if (s == null || base == null) return;
        DebugLog.add(a, DebugLog.EVENT, "Join " + p.host + "'s game " + p.romId);
        a.startActivity(Library.streamIntent(a, s, p.romId, base)
                .putExtra(StreamActivity.EXTRA_JOIN_PLATFORM, p.platform)
                .putExtra(StreamActivity.EXTRA_JOIN_CONTAINER, p.container)
                .putExtra(StreamActivity.EXTRA_JOIN_HOST, p.host));
    }
}
