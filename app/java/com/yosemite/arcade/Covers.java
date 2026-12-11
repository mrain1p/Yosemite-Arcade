package com.yosemite.arcade;

import android.content.Context;
import android.util.LruCache;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;

import java.util.HashMap;
import java.util.WeakHashMap;

/**
 * How game covers are shaped (Settings, Home &amp; library, "Cover shape").
 *
 * Box art differs by console: upright (GameCube, PlayStation 2), square (Game Boy, Dreamcast), wide (Nintendo 64,
 * Super Nintendo). "Box's own shape" keeps every cover the same height and lets it be as wide as its art:
 * tiles in rows and the game page's cover take the art's width, and a console's own grid gets columns in that
 * console's shape. "Same size" keeps equal tiles and shows art of another shape whole on a blurred copy of
 * itself (Library.cover). Grids that mix consoles and small thumbnails are always "Same size": a grid needs columns.
 */
final class Covers {
    private Covers() { }

    /** Narrowest and widest a tile gets, as width / height; art beyond that is cut a little. */
    static final float MIN = .56f, MAX = 1.5f;
    static final float UPRIGHT = 5f / 7f;

    /** The shapes of covers seen this run, by picture path. */
    private static final LruCache<String, Float> SEEN = new LruCache<>(4000);
    /** Per console: how often each shape (in twentieths) was seen, so a console's grid follows this server's art. */
    private static final HashMap<String, int[]> COUNT = new HashMap<>();

    /** Another server (Who): its art has its own shapes (CL-C11). Main thread. */
    static void forgetServer() { COUNT.clear(); }
    /** Parts of tiles that follow the cover's width: 0 = as wide as the cover, 1 = the cover plus the ring's room. */
    private static final WeakHashMap<View, Integer> ROLE = new WeakHashMap<>();

    static boolean natural(Context c) { return UiPrefs.coverShape(c) == UiPrefs.SHAPE_OWN; }

    static float clamp(float shape) { return Math.max(MIN, Math.min(MAX, shape)); }

    /** The width in pixels of a cover h pixels high with this shape. */
    static int width(int h, float shape) { return Math.round(h * clamp(shape)); }

    /** The shape (width / height) this console's box art usually has: what was seen here, else what its boxes are. */
    static synchronized float console(String slug) {
        if (slug == null) return UPRIGHT;
        int[] n = COUNT.get(slug);
        if (n != null) {
            int best = -1, total = 0;
            for (int i = 0; i < n.length; i++) { total += n[i]; if (best < 0 || n[i] > n[best]) best = i; }
            if (total >= 4) return best / 20f;
        }
        return boxed(slug);
    }

    /** What a console's retail boxes look like (the common region), for before any cover has loaded. */
    static float boxed(String slug) {
        if (slug == null) return UPRIGHT;
        switch (slug) {
            case "n64": case "snes": case "virtualboy": return 1.37f;
            case "gb": case "gbc": case "gba": case "psx": case "dc": case "pokemon-mini": case "neo-geo-pocket":
            case "neo-geo-pocket-color": case "wonderswan": case "wonderswan-color": case "turbografx-cd":
                return 1f;
            case "nds": case "3ds": return 1.1f;
            case "psp": case "saturn": case "segacd": return .6f;
            default: return UPRIGHT;
        }
    }

    /** This cover's shape: its own when it was seen, else its console's. */
    static float of(String path, String slug) {
        Float f = path == null ? null : SEEN.get(path);
        return f != null ? f : console(slug);
    }

    static synchronized void saw(String path, String slug, float shape) {
        if (path == null || shape <= 0) return;
        if (SEEN.get(path) != null) return; // counted once
        SEEN.put(path, shape);
        if (slug == null || slug.isEmpty()) return;
        int[] n = COUNT.get(slug);
        if (n == null) { n = new int[41]; COUNT.put(slug, n); }
        n[Math.max(0, Math.min(40, Math.round(shape * 20)))]++;
    }

    /**
     * Loads a game's cover into iv. With "Box's own shape" the tile becomes as wide as the art: every part of
     * `tile` that was laid out baseW wide (or baseW plus the ring's room, 2 x inset) follows. With "Same size",
     * or when tile is null, it is `same` for a baseW x h box. A game with no cover, or one whose cover can't be
     * loaded, gets the stand-in (CoverStandIn), its tile in its console's usual box shape.
     */
    static void into(final Context c, final ImageView iv, final Library.Game g, final View tile,
                     final int baseW, final int h, final int inset) {
        if (tile == null || !natural(c)) { same(c, iv, g, baseW, h); return; }
        final String path = g.cover, slug = g.platform;
        resize(tile, baseW, width(h, of(path, slug)), inset);
        // once more when the tile is in its row: whoever built it may give it its own width after this call
        tile.post(() -> resize(tile, baseW, width(h, of(path, slug)), inset));
        if (path == null || path.isEmpty()) { standIn(iv, g); return; }
        Library.natural(c, iv, path, h, shape -> {
            saw(path, slug, shape);
            final Runnable fit = () -> resize(tile, baseW, width(h, shape), inset);
            if (c instanceof TvActivity) ((TvActivity) c).afterHandsOff(null, fit); // by finger: the row doesn't shift under a tap
            else fit.run();
        }, () -> CoverStandIn.show(iv, g));
    }

    /** A game's cover whole in a w x h box ("Same size", Library.cover); the stand-in when it has none or it fails. */
    static void same(Context c, final ImageView iv, final Library.Game g, int w, int h) {
        if (g.cover == null || g.cover.isEmpty()) { standIn(iv, g); return; }
        Library.cover(c, iv, g.cover, w, h, () -> CoverStandIn.show(iv, g));
    }

    /** No picture to load: a load still under way for an earlier game in this view is dropped (its tag). */
    private static void standIn(ImageView iv, Library.Game g) {
        iv.setTag(null);
        CoverStandIn.show(iv, g);
    }

    private static void resize(View v, int baseW, int w, int inset) {
        ViewGroup.LayoutParams lp = v.getLayoutParams();
        if (lp != null) {
            Integer role = ROLE.get(v);
            if (role == null) {
                if (lp.width == baseW) role = 0;
                else if (inset > 0 && lp.width == baseW + 2 * inset) role = 1;
                if (role != null) ROLE.put(v, role);
            }
            if (role != null) {
                int want = w + (role == 1 ? 2 * inset : 0);
                if (lp.width != want) { lp.width = want; v.setLayoutParams(lp); }
            }
        }
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) resize(g.getChildAt(i), baseW, w, inset);
        }
    }
}
