package com.yosemite.arcade;

import android.app.Activity;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/**
 * The quick menu on a game's cover, anywhere covers are listed (hold OK on the remote, or X on a controller):
 * Play, Favorite, Add to a collection, Game page. So favoriting or filing a game doesn't mean opening its page.
 * Favorites and collections are RomM's own (the Favorites collection and your collections), so they show up
 * in RomM and on every device.
 */
final class QuickActions {

    private QuickActions() { }

    /** changed (may be null): run on the main thread after a favorite or collection change, to refresh a list. */
    // Your collections as RomM last gave them: the menu opens at once from these, and they're asked for again
    // behind it (and after every change), so "Add to" / "Remove from" is right the next time too.
    // All in one object (rule 12): forget() replaces it, so a field added here is forgotten with the rest. An answer
    // goes into the object there was when it was asked for: after a switch it lands in the last one's.
    private static final class Kept {
        volatile JSONArray known;
        volatile String knownFor;
    }

    private static volatile Kept kept = new Kept();
    private static boolean opening;

    /** Someone else is signed in now: their favorites and collections are asked for anew. */
    static void forget() { kept = new Kept(); Favorites.forget(); }

    /**
     * A favorite changed elsewhere: the collections are asked for again the next time the menu opens. (Cleared in the
     * object there is, not replaced: an answer on its way still lands, as before; this is no switch.)
     */
    static void stale() { final Kept k = kept; k.known = null; k.knownFor = null; }

    static void show(final Activity a, final Store store, final Library.Game g, final Runnable changed) {
        show(a, store, g, changed, null);
    }

    /** A first answer slower than this opens no menu any more. */
    private static final long LATE_MS = 2000;

    /** hearts (may be null): the cover's frame for its heart, which the menu's Favorite changes as Y does. */
    static void show(final Activity a, final Store store, final Library.Game g, final Runnable changed, final android.view.View hearts) {
        if (g == null || !Ui.alive(a) || opening) return;
        final Store.Server s = store.active();
        final String key = s == null ? "" : s.id;
        final Kept k = kept; // (the answer below goes here: after a switch, into the last one's)
        // (taken with k, here: the hearts learnt from the answer go where they were asked from, as the collections do)
        final Object favs = Favorites.now();
        final JSONArray have = key.equals(k.knownFor) ? k.known : null;
        if (have != null) open(a, store, s, g, changed, hearts, have, favs);
        else opening = true; // the first time: one quick question to RomM, then the menu
        final long asked = android.os.SystemClock.uptimeMillis();
        Work.NET.execute(() -> {
            final String b = s == null ? null : Library.base(s);
            final JSONArray cols = b == null ? null : Library.array(b + "/api/collections");
            if (cols != null) { k.known = cols; k.knownFor = key; }
            // (a slow answer opens nothing: the player has moved on, and Play would sit under their next OK; the next hold opens at once)
            if (have == null) a.runOnUiThread(() -> {
                opening = false;
                // (nor one asked before a switch: the menu would list the last person's collections)
                if (k == kept && a.hasWindowFocus() && android.os.SystemClock.uptimeMillis() - asked < LATE_MS) open(a, store, s, g, changed, hearts, cols, favs);
            });
        });
    }

    private static void refresh(final Store.Server s) {
        final Kept k = kept; // (the answer goes here: after a switch, into the last one's)
        Work.NET.execute(() -> {
            final String b = s == null ? null : Library.base(s);
            final JSONArray cols = b == null ? null : Library.array(b + "/api/collections");
            if (cols != null) { k.known = cols; k.knownFor = s.id; }
        });
    }

    private static void open(final Activity a, final Store store, final Store.Server s, final Library.Game g, final Runnable changed,
                             final android.view.View hearts, final JSONArray cols, final Object favs) {
        {
            int favId = -1;
            boolean fav = g.favorite;
            final List<JSONObject> mine = new ArrayList<>();
            for (int i = 0; cols != null && i < cols.length(); i++) {
                JSONObject c = cols.optJSONObject(i);
                if (c == null) continue;
                if (c.optBoolean("is_favorite")) {
                    favId = c.optInt("id");
                    fav = has(c.optJSONArray("rom_ids"), g.id);
                    Favorites.learn(favs, s, c); // the heart's toggle then starts from what this menu says
                }
                else if (!c.optBoolean("is_virtual") && !c.optBoolean("is_smart")) mine.add(c);
            }
            final int fFav = favId;
            final boolean isFav = fav;
            {
                if (!Ui.alive(a)) return;
                final List<String> labels = new ArrayList<>();
                final List<Runnable> runs = new ArrayList<>();
                final List<Icons.Icon> icons = new ArrayList<>();
                final List<String> notes = new ArrayList<>();
                final How h = Library.how(g.platform);
                String how = h.action(Device.here(a));
                if (how != null) {
                    labels.add(how); runs.add(() -> Library.play(a, store, g)); icons.add(Icons.I.PLAY);
                    notes.add(null);
                }
                if (Party.canStartNow(g)) { // the host: start it for the whole party, or queue it
                    labels.add("Start for the party now"); runs.add(() -> Party.startNow(a, g)); icons.add(Icons.I.PEOPLE);
                    notes.add(Party.startNote());
                }
                final String party = Party.libraryLabel(g);
                if (party != null) {
                    labels.add(party); runs.add(() -> Party.fromLibrary(a, g)); icons.add(Icons.I.SPARKLE);
                    notes.add(Party.hosting ? "start it later from the party" : Party.host + " picks");
                }
                if (cols != null) { // no Favorites collection yet (fFav -1): the first heart makes it
                    icons.add(Icons.I.HEART);
                    notes.add(null);
                    labels.add(fFav > 0 && isFav ? "Remove from favorites" : "Add to favorites");
                    // the same toggle as Y: RomM, the hearts this run and the cover's own heart move together
                    runs.add(() -> Favorites.toggle(a, store, g, hearts, () -> { refresh(s); if (changed != null) changed.run(); }));
                }
                if (cols != null) {
                    labels.add("Add to a collection…"); runs.add(() -> pickCollections(a, s, g, mine, changed)); icons.add(Icons.I.BOOKMARKS);
                    int inMine = 0;
                    for (JSONObject c : mine) if (has(c.optJSONArray("rom_ids"), g.id)) inMine++;
                    notes.add(inMine > 0 ? "in " + inMine + " of yours" : null);
                }
                labels.add("Game page");
                runs.add(() -> Library.openPage(a, g.id));
                icons.add(Icons.I.INFO);
                notes.add(null);
                if (cols == null) labels.set(labels.size() - 1, "Game page  (can't reach your server for the rest)");
                // the cover header: the game's box art when a list already has it in memory (nothing is fetched); the
                // stand-in for a game with no cover
                android.graphics.Bitmap art = Library.cached(g.cover, Look.px(a, LibraryUi.COVER_W), Look.px(a, LibraryUi.COVER_H),
                        Look.px(a, 200), Look.px(a, 280));
                if (art == null) art = Library.cachedAny(g.cover); // Home's billboard and rows keep it at other sizes
                android.graphics.drawable.Drawable cover = art != null ? new android.graphics.drawable.BitmapDrawable(a.getResources(), art)
                        : g.cover.isEmpty() ? CoverStandIn.of(a, g) : new android.graphics.drawable.ColorDrawable(0);
                Ui.dialog(a, g.name)
                        .setCover(cover, g.platformName.isEmpty() ? null : g.platformName,
                                h == How.STREAMED ? h.line(Device.here(a), Store.Server.inSentence(store.active()), "") : null)
                        .setItems(labels.toArray(new String[0]), icons.toArray(new Icons.Icon[0]), (d, w) -> runs.get(w).run())
                        .setItemNotes(notes.toArray(new String[0]))
                        .show();
            }
        }
    }

    private static void pickCollections(final Activity a, final Store.Server s, final Library.Game g, final List<JSONObject> mine,
                                        final Runnable changed) {
        final String[] names = new String[mine.size()];
        final boolean[] in = new boolean[mine.size()], was = new boolean[mine.size()];
        for (int i = 0; i < names.length; i++) {
            names[i] = RommApi.str(mine.get(i), "name");
            in[i] = was[i] = has(mine.get(i).optJSONArray("rom_ids"), g.id);
        }
        if (names.length == 0) { newCollection(a, s, g.id, changed); return; } // none yet: make the first one
        Ui.dialog(a, "Collections")
                .setMultiChoiceItems(names, in, (d, w, on) -> in[w] = on)
                .setPositiveButton("Done", (d, w) -> {
                    for (int i = 0; i < names.length; i++) {
                        if (in[i] == was[i]) continue;
                        send(a, s, in[i] ? "POST" : "DELETE", mine.get(i).optInt("id"), g.id,
                                (in[i] ? "Added to " : "Removed from ") + names[i], changed);
                    }
                })
                .setNeutralButton("New collection…", (d, w) -> newCollection(a, s, g.id, changed))
                .setNegativeButton("Cancel", null)
                .show();
    }

    private static void send(final Activity a, final Store.Server s, final String method, final int collection, final int rom,
                             final String done, final Runnable then) {
        Library.WRITES.execute(() -> { // in the order they were made, after any favorite still on its way
            final RommApi.Reply r = Library.send(s, method, "/api/collections/" + collection + "/roms", "{\"rom_ids\":[" + rom + "]}");
            a.runOnUiThread(() -> {
                boolean ok = r != null && r.ok();
                Toasts.show(a, ok ? done : "RomM didn't save that. Try again.", ok ? Toasts.OK : Toasts.WARN);
                if (ok) refresh(s);
                if (ok && then != null && Ui.alive(a)) then.run();
            });
        });
    }

    /**
     * New collection from the TV, the one dialog for it (a game's quick menu, its page's Collections, the library's
     * New collection tile): a name, then RomM makes it (POST /api/collections, a form) and this game goes in (romId 0:
     * none, it starts empty). then: on the main thread once it all worked.
     */
    static void newCollection(final Activity a, final Store.Server s, final int romId, final Runnable then) {
        if (s == null) return;
        final android.widget.EditText in = Ui.input(a, "Name, like Couch co-op", "");
        android.widget.LinearLayout box = Ui.dialogBox(a);
        box.addView(in);
        Ui.showForm(Ui.dialog(a, "New collection").setView(box)
                .setPositiveButton("Make it", (d, w) -> {
                    final String name = in.getText().toString().trim();
                    if (name.isEmpty()) { Toasts.show(a, "Give it a name first.", Toasts.WARN); return; }
                    Work.NET.execute(() -> {
                        String b = Library.base(s);
                        RommApi.Reply r = b == null ? null : LibraryFeed.makeCollection(b, name);
                        JSONObject made = r != null && r.ok() ? r.json() : null;
                        int id = made == null ? 0 : made.optInt("id");
                        RommApi.Reply add = id > 0 && romId > 0 ? Library.send(s, "POST", "/api/collections/" + id + "/roms", "{\"rom_ids\":[" + romId + "]}") : null;
                        final boolean ok = romId > 0 ? add != null && add.ok() : r != null && r.ok();
                        final String why = r == null ? "Can't reach your server" : r.code == 409 ? "You already have a collection called " + name
                                : romId <= 0 || id <= 0 ? "RomM didn't make it (" + r.code + ")" : "Made " + name + ", but the game didn't go in";
                        a.runOnUiThread(() -> {
                            if (romId > 0) Toasts.show(a, ok ? "Added to your new collection " + name : why, ok ? Toasts.OK : Toasts.WARN, 3500);
                            else Toasts.show(a, ok ? "Made " + name + ". " + Device.say(a, "Add games with Hold OK on any game.", "Add games by holding any game.")
                                    : why, ok ? Toasts.OK : Toasts.WARN, 4000);
                            if (ok) refresh(s);
                            if (ok && then != null && Ui.alive(a)) then.run();
                        });
                    });
                })
                .setNegativeButton("Cancel", null)); // the keyboard waits for OK on the field
        in.requestFocus();
    }

    private static boolean has(JSONArray ids, int id) {
        for (int i = 0; ids != null && i < ids.length(); i++) if (ids.optInt(i) == id) return true;
        return false;
    }
}
