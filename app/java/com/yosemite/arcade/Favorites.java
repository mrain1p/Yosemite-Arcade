package com.yosemite.arcade;

import android.app.Activity;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.HashSet;

/**
 * Favorites from any cover: the quick button (Y on a controller, play / pause on a remote) and the quick menu's
 * heart (`QuickActions`) add or remove the game from RomM's Favorites collection, and a heart shows on the cover
 * at once.
 * The heart follows what RomM's Favorites collection holds once that was read this run, else the game's own flag.
 */
final class Favorites {
    private Favorites() { }

    private static final String HEART = "favorite-heart";

    /**
     * What is known of this person's Favorites collection, all in one object (rule 12): forget() replaces it, so a
     * field added here is forgotten with the rest. An answer from RomM goes into the object there was when it was
     * asked for (now()): after a switch it lands in the last one's, which nobody reads any more.
     */
    private static final class Kept {
        volatile HashSet<Integer> ids; // the games in the Favorites collection; null: not read yet
        volatile int collection = -1;
        volatile String forServer;
    }

    private static volatile Kept kept = new Kept();

    /** Someone else is signed in now (Who, through QuickActions.forget), or a game page changed a favourite: read again. */
    static void forget() { kept = new Kept(); }

    /** What is kept now, taken just before the collections are asked for and handed back to learn() with the answer. */
    static Object now() { return kept; }

    static boolean is(Library.Game g) { return is(kept, g); }

    private static boolean is(Kept k, Library.Game g) {
        HashSet<Integer> have = k.ids;
        return g != null && (have != null ? have.contains(g.id) : g.favorite);
    }

    /**
     * RomM's Favorites collection for this account, made now when there is none yet (a new account has none; RomM's
     * own website makes it the same way on its first heart: POST /api/collections?is_favorite=true, named Favorites).
     * Off the main thread. Answers its id; 0 when the server can't be reached; -1 when RomM didn't make it.
     */
    static int ensure(Store.Server s) { return ensure(kept, s); }

    /** ensure() with what is kept now taken by the caller; what RomM says goes into k. (The lock is the class, never replaced.) */
    private static synchronized int ensure(Kept k, Store.Server s) {
        if (s == null) return 0;
        int known = k.collection;
        if (known > 0 && s.id.equals(k.forServer)) return known;
        String b = Library.base(s);
        JSONArray cols = b == null ? null : Library.array(b + "/api/collections");
        if (cols == null) return 0;
        int id = find(k, s, cols);
        if (id > 0) return id;
        java.util.Map<String, String> f = new java.util.LinkedHashMap<>();
        f.put("name", "Favorites");
        f.put("description", "");
        RommApi.Reply r = RommApi.form(b + "/api/collections?is_favorite=true&is_public=false", f); // the flags are query fields
        if (r.code == 0) return 0;
        JSONObject made = r.ok() ? r.json() : null;
        if (made != null && made.optBoolean("is_favorite") && made.optInt("id") > 0) {
            learnInto(k, s, made);
            return made.optInt("id");
        }
        // 409: this account already has a collection called Favorites (another device may have just made it): look again
        JSONArray again = r.code == 409 ? Library.array(b + "/api/collections") : null;
        id = again == null ? -1 : find(k, s, again);
        return id > 0 ? id : -1;
    }

    /** The Favorites collection in a list RomM gave (learnt for the hearts, into k), or -1. */
    private static int find(Kept k, Store.Server s, JSONArray cols) {
        for (int i = 0; i < cols.length(); i++) {
            JSONObject c = cols.optJSONObject(i);
            if (c == null || !c.optBoolean("is_favorite") || c.optInt("id") <= 0) continue;
            learnInto(k, s, c);
            return c.optInt("id");
        }
        return -1;
    }

    /**
     * RomM's Favorites collection as just read (the library's own load passes it on, so hearts are right from the
     * start). asked: now() as it was when the collections were asked for.
     */
    static void learn(Object asked, Store.Server s, JSONObject c) { learnInto((Kept) asked, s, c); }

    private static void learnInto(Kept k, Store.Server s, JSONObject c) {
        if (k == null || s == null || c == null) return;
        HashSet<Integer> got = new HashSet<>();
        JSONArray roms = c.optJSONArray("rom_ids");
        for (int j = 0; roms != null && j < roms.length(); j++) got.add(roms.optInt(j));
        k.ids = got;
        k.collection = c.optInt("id");
        k.forServer = s.id;
    }

    /**
     * Adds the game to the favorites, or takes it out. box: the cover's frame, for the heart (may be null).
     * The heart changes at once and goes back if RomM does not save it. The first heart of an account makes its
     * Favorites collection. Presses go to RomM one at a time in order, so two quick ones are add, then remove.
     */
    static void toggle(final Activity a, final Store store, final Library.Game g, final View box) {
        toggle(a, store, g, box, null);
    }

    /** then (may be null): on the main thread once RomM saved it (the quick menu refreshes a list with it). */
    static void toggle(final Activity a, final Store store, final Library.Game g, final View box, final Runnable then) {
        if (g == null || !Ui.alive(a)) return;
        final Store.Server s = store.active();
        final boolean was = is(g);
        mark(box, !was);
        Library.WRITES.execute(() -> {
            final Kept k = kept; // (what RomM answers goes here: after a switch, into the last one's)
            final int col = ensure(k, s);
            final boolean wasNow = col > 0 ? is(k, g) : was; // what RomM really holds
            final RommApi.Reply r = col <= 0 ? null
                    : Library.send(s, wasNow ? "DELETE" : "POST", "/api/collections/" + col + "/roms", "{\"rom_ids\":[" + g.id + "]}");
            final boolean ok = r != null && r.ok();
            final boolean noServer = col == 0 || (col > 0 && (r == null || r.code == 0));
            if (ok) {
                HashSet<Integer> have = k.ids; // null: not read yet, read next time
                if (have != null) {
                    HashSet<Integer> next = new HashSet<>(have);
                    if (wasNow) next.remove(g.id); else next.add(g.id);
                    k.ids = next;
                }
                g.favorite = !wasNow;
                QuickActions.stale(); // its copy of the collections is old now
            }
            a.runOnUiThread(() -> {
                if (!Ui.alive(a)) return;
                mark(box, is(g));
                if (ok) {
                    if (g.favorite) Toasts.show(a, "Added to favorites", Toasts.OK);
                    else Toasts.undoable(a, "Removed from favorites", () -> toggle(a, store, g, box, then)); // a slip of the thumb: back in with one hold
                    if (then != null) then.run();
                } else Toasts.show(a, noServer ? "Can't reach your server" : "RomM didn't save that. Try again.", Toasts.WARN);
            });
        });
    }

    /**
     * Shows or removes the heart in a cover's frame (bottom right). Anything that is not a frame is left alone. A
     * cover's stand-in moves its words above the heart, or back down (CoverStandIn.marksChanged).
     */
    static void mark(View box, boolean on) {
        if (!(box instanceof FrameLayout)) return;
        FrameLayout f = (FrameLayout) box;
        View old = f.findViewWithTag(HEART);
        if (!on) { if (old != null) { f.removeView(old); CoverStandIn.marksChanged(f); } return; }
        if (old != null) return;
        ImageView h = new ImageView(f.getContext());
        h.setTag(HEART);
        int size = Look.px(f.getContext(), 40), pad = Look.px(f.getContext(), 8);
        h.setImageDrawable(Icons.drawFilled(Icons.I.HEART, Look.RED, size - 2 * pad));
        h.setScaleType(ImageView.ScaleType.CENTER);
        h.setBackground(Look.round(f.getContext(), 0xCC0C0A10, 20));
        FrameLayout.LayoutParams l = new FrameLayout.LayoutParams(size, size, Gravity.BOTTOM | Gravity.END);
        int m = Look.px(f.getContext(), 10);
        l.setMargins(m, m, m, m + Look.px(f.getContext(), 10)); // clear of the completion bar
        f.addView(h, l);
        CoverStandIn.marksChanged(f);
    }
}
