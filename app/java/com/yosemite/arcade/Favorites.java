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
    private static volatile HashSet<Integer> ids; // the games in the Favorites collection; null: not read yet
    private static volatile int collection = -1;
    private static volatile String forServer;

    /** Someone else is signed in now. */
    static void forget() { ids = null; collection = -1; forServer = null; }

    static boolean is(Library.Game g) {
        HashSet<Integer> have = ids;
        return g != null && (have != null ? have.contains(g.id) : g.favorite);
    }

    /**
     * RomM's Favorites collection for this account, made now when there is none yet (a new account has none; RomM's
     * own website makes it the same way on its first heart: POST /api/collections?is_favorite=true, named Favorites).
     * Off the main thread. Answers its id; 0 when the server can't be reached; -1 when RomM didn't make it.
     */
    static synchronized int ensure(Store.Server s) {
        if (s == null) return 0;
        int known = collection;
        if (known > 0 && s.id.equals(forServer)) return known;
        String b = Library.base(s);
        JSONArray cols = b == null ? null : Library.array(b + "/api/collections");
        if (cols == null) return 0;
        int id = find(s, cols);
        if (id > 0) return id;
        java.util.Map<String, String> f = new java.util.LinkedHashMap<>();
        f.put("name", "Favorites");
        f.put("description", "");
        RommApi.Reply r = RommApi.form(b + "/api/collections?is_favorite=true&is_public=false", f); // the flags are query fields
        if (r.code == 0) return 0;
        JSONObject made = r.ok() ? r.json() : null;
        if (made != null && made.optBoolean("is_favorite") && made.optInt("id") > 0) {
            learn(s, made);
            return made.optInt("id");
        }
        // 409: this account already has a collection called Favorites (another device may have just made it): look again
        JSONArray again = r.code == 409 ? Library.array(b + "/api/collections") : null;
        id = again == null ? -1 : find(s, again);
        return id > 0 ? id : -1;
    }

    /** The Favorites collection in a list RomM gave (learnt for the hearts), or -1. */
    private static int find(Store.Server s, JSONArray cols) {
        for (int i = 0; i < cols.length(); i++) {
            JSONObject c = cols.optJSONObject(i);
            if (c == null || !c.optBoolean("is_favorite") || c.optInt("id") <= 0) continue;
            learn(s, c);
            return c.optInt("id");
        }
        return -1;
    }

    /** RomM's Favorites collection as just read (the library's own load passes it on, so hearts are right from the start). */
    static void learn(Store.Server s, JSONObject c) {
        if (s == null || c == null) return;
        HashSet<Integer> got = new HashSet<>();
        JSONArray roms = c.optJSONArray("rom_ids");
        for (int j = 0; roms != null && j < roms.length(); j++) got.add(roms.optInt(j));
        ids = got;
        collection = c.optInt("id");
        forServer = s.id;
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
        if (g == null || a.isFinishing()) return;
        final Store.Server s = store.active();
        final boolean was = is(g);
        mark(box, !was);
        Library.WRITES.execute(() -> {
            final int col = ensure(s);
            final boolean wasNow = col > 0 ? is(g) : was; // what RomM really holds
            final RommApi.Reply r = col <= 0 ? null
                    : Library.send(s, wasNow ? "DELETE" : "POST", "/api/collections/" + col + "/roms", "{\"rom_ids\":[" + g.id + "]}");
            final boolean ok = r != null && r.ok();
            final boolean noServer = col == 0 || (col > 0 && (r == null || r.code == 0));
            if (ok) {
                HashSet<Integer> have = ids; // null: forgotten meanwhile, read again next time
                if (have != null) {
                    HashSet<Integer> next = new HashSet<>(have);
                    if (wasNow) next.remove(g.id); else next.add(g.id);
                    ids = next;
                }
                g.favorite = !wasNow;
                QuickActions.stale(); // its copy of the collections is old now
            }
            a.runOnUiThread(() -> {
                if (a.isFinishing()) return;
                mark(box, is(g));
                if (ok) {
                    Toasts.show(a, g.favorite ? "Added to favorites" : "Removed from favorites", Toasts.OK);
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
