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
 * Favorites from any cover: the quick button (Y on a controller, play / pause on a remote) adds or removes
 * the game from RomM's Favorites collection, and a heart shows on the cover at once.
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

    /** Reads RomM's Favorites collection (off the main thread). True when there is one. */
    private static boolean read(Store.Server s) {
        if (s == null) return false;
        if (collection > 0 && s.id.equals(forServer)) return true;
        String b = Library.base(s);
        JSONArray cols = b == null ? null : Library.array(b + "/api/collections");
        if (cols == null) return false;
        for (int i = 0; i < cols.length(); i++) {
            JSONObject c = cols.optJSONObject(i);
            if (c == null || !c.optBoolean("is_favorite")) continue;
            learn(s, c);
            return true;
        }
        return false;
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
     * The heart changes at once and goes back if RomM does not save it.
     */
    static void toggle(final Activity a, final Store store, final Library.Game g, final View box) {
        if (g == null || a.isFinishing()) return;
        final Store.Server s = store.active();
        final boolean was = is(g);
        mark(box, !was);
        Library.WORK.execute(() -> {
            final boolean have = read(s);
            final boolean wasNow = have ? is(g) : was; // what RomM really holds
            final RommApi.Reply r = !have ? null
                    : Library.send(s, wasNow ? "DELETE" : "POST", "/api/collections/" + collection + "/roms", "{\"rom_ids\":[" + g.id + "]}");
            final boolean ok = r != null && r.ok();
            if (ok) {
                HashSet<Integer> next = new HashSet<>(ids);
                if (wasNow) next.remove(g.id); else next.add(g.id);
                ids = next;
                g.favorite = !wasNow;
                QuickActions.stale(); // its copy of the collections is old now
            }
            a.runOnUiThread(() -> {
                if (a.isFinishing()) return;
                mark(box, is(g));
                if (ok) Toasts.show(a, g.favorite ? "Added to favorites" : "Removed from favorites", Toasts.OK);
                else Toasts.show(a, have ? "RomM didn't save that. Try again." : "No Favorites collection on your server yet. Make one favorite on RomM's website first.", Toasts.WARN);
            });
        });
    }

    /** Shows or removes the heart in a cover's frame (bottom right). Anything that is not a frame is left alone. */
    static void mark(View box, boolean on) {
        if (!(box instanceof FrameLayout)) return;
        FrameLayout f = (FrameLayout) box;
        View old = f.findViewWithTag(HEART);
        if (!on) { if (old != null) f.removeView(old); return; }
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
    }
}
