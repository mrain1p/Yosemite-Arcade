package com.yosemite.arcade;

import android.content.Intent;
import android.text.TextUtils;
import android.view.Gravity;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/**
 * The game page's save states and in-game saves: a row of each (start from one), the in-game saves read late
 * (GameActivity.later) with their place kept by finger, the stand-in picture for tiles with none of their own, and
 * Tidy up (old copies RomM filed at each quit). Main thread.
 */
final class GameSaves {

    private final GameActivity a;

    GameSaves(GameActivity a) { this.a = a; }

    // ---- save states --------------------------------------------------------------------------------

    void states() {
        if (a.pickableStates.isEmpty()) return;
        LinearLayout sec = a.section(Icons.I.SAVE, Look.GREEN, "Your save states",
                Device.say(a, "OK starts the game from one", "Tap one to start the game from it"), true);
        LinearLayout items = a.strip(sec);
        for (int i = 0; i < Math.min(12, a.pickableStates.size()); i++) {
            JSONObject st = a.pickableStates.get(i);
            final int id = st.optInt("id");
            FrameLayout box = a.picture(SAVE_W, SAVE_H, null);
            ownOrStandIn(box, ownPicture(st), Icons.I.SAVE, Look.GREEN); // the section's icon and colour
            if (i == 0) a.tag(box, "Newest");
            a.ui.clickable(box, () -> Library.playStream(a, a.store, a.romId, id));
            Hands.guard(box, "a save state", () -> id); // (a newer one may take this tile's place)
            box.setOnLongClickListener(x -> { a.openMore(st); return true; }); // the menu, with this one's Delete
            a.name(box, "state" + id);
            LinearLayout col = a.tile(box, GameFacts.friendly(GameData.when(st), true), slotName(st), 326, false);
            a.add(items, col, 24);
        }
        a.page.addView(sec);
    }

    /** "Delete this save state" (hold OK on its tile): asked first, then gone from RomM; the page is read again. */
    void deleteState(final JSONObject st) {
        final int id = st.optInt("id");
        Dlg.confirm(a, "Delete this save state?", "Saved: " + GameFacts.friendly(GameData.when(st), true)
                        + ". It goes from RomM for good, on every device. Your other save states and your in-game saves stay.",
                "Cancel", "Delete", true, () -> {
                    final String b = a.base;
                    final int rom = a.romId;
                    Work.NET.execute(() -> {
                        final int done = SaveStates.delete(b, id);
                        DebugLog.add(a, DebugLog.EVENT, "Game page: delete save state " + id + " of " + rom + ": " + SaveStates.word(done));
                        if (done == SaveStates.GONE) LibraryFeed.changed(rom); // (a list's Resume may be Play now)
                        a.runOnUiThread(() -> {
                            if (!Ui.alive(a)) return;
                            if (done == SaveStates.GONE) {
                                Toasts.show(a, "Save state deleted", Toasts.OK);
                                // the focus stays among the save states: on Resume the next OK, meant for the next
                                // one to delete, started the game (TV emulator sitting 2026-12-11, twice)
                                java.util.List<Integer> ids = new java.util.ArrayList<>();
                                for (JSONObject s : a.pickableStates) ids.add(s.optInt("id"));
                                int next = SaveStates.neighbour(ids, id);
                                a.focusElse = next == 0 ? null : "state" + next;
                            }
                            else if (done == SaveStates.SIGN_IN) Dlg.confirm(a, "Sign in again to delete it", "RomM didn't let your sign-in here "
                                    + "delete a save state. Sign in again, then try again.", "Not now", "Sign in again", false,
                                    () -> Party.askFirst(a, "Signing in again", "sign in", () -> a.startActivity(
                                            new Intent(a, SignInActivity.class).putExtra(SignInActivity.EXTRA_BACK, "Not now"))));
                            else if (done == SaveStates.HELD) Toasts.show(a, "RomM keeps this one for its own player. It can be deleted on RomM's website.", Toasts.INFO, 5000);
                            else Toasts.show(a, "Couldn't delete it just now. Nothing was removed.", Toasts.WARN);
                            if (a.romId == rom) a.load(false);
                        });
                    });
                });
    }

    // ---- in-game saves ------------------------------------------------------------------------------

    /** In-game saves a tidy-up keeps (each as one copy, the one holding its picture), besides the ones save states use. */
    static final int KEEP_SAVES = 5;
    /** How many archives of a game are looked at, newest first (each costs one small request, once). */
    static final int READ_SAVES = 80;
    LinearLayout savesHolder;
    SaveArchives.Overview saveInfo;
    /** Which of RomM's saves saveInfo was read from (savesKey), so a newer list isn't judged by an older read. */
    String saveInfoOf;

    /** RomM's list of saves as one string: each save's id and when it was last written, sorted. */
    static String savesKey(JSONArray saves) {
        List<String> each = new ArrayList<>();
        for (int i = 0; saves != null && i < saves.length(); i++) {
            JSONObject s = saves.optJSONObject(i);
            if (s != null) each.add(s.optInt("id") + "@" + RommApi.str(s, "updated_at"));
        }
        java.util.Collections.sort(each);
        return TextUtils.join(",", each);
    }

    /**
     * The game's own saves (memory card, battery save) as RomM keeps them for streams: one tile per different save,
     * however many quits stored a copy of it. Read in the background (later()), so it fills in after the page.
     */
    void fillSaves() {
        if (savesHolder == null) return;
        savesHolder.removeAllViews();
        SaveArchives.Overview o = saveInfo;
        if (o == null || o.versions.isEmpty() && o.spare.isEmpty() || !a.streamed()) return;
        // only old copies and no save yet (a game without a battery save: each quit filed a state's copy): no "OK starts"
        LinearLayout sec = a.section(Icons.I.SAVE, Look.BLUE, "Your in-game saves", o.versions.isEmpty()
                ? "None yet, only old copies RomM kept at each quit" : savesHint(), true);
        LinearLayout items = a.strip(sec);
        for (int i = 0; i < Math.min(12, o.versions.size()); i++) {
            SaveArchives.Version v = o.versions.get(i);
            final int id = v.newest.optInt("id");
            String shot = shotPath(SaveArchives.picture(v));
            FrameLayout box = a.picture(SAVE_W, SAVE_H, null);
            ownOrStandIn(box, shot, Icons.I.SAVE, Look.BLUE); // its state's picture, else the copy's own (SaveArchives.picture)
            if (i == 0) a.tag(box, "Newest");
            // a bare save starts only where RomM takes a picked save (it imports it: resolve_save_archive); a console
            // the stream config says always boots its newest archive has nothing to make one of these. Not known (the
            // config wasn't read): the stream asks it itself, as for an archive (StreamActivity.startWithSave)
            if (v.bare && a.data != null && a.data.configRead && !a.data.savePicker) a.ui.clickable(box, () -> Toasts.show(a, "This save can't be picked to start the game here", Toasts.WARN, 3500));
            else a.ui.clickable(box, () -> Library.playStreamSave(a, a.store, a.romId, id));
            Hands.guard(box, "an in-game save", () -> id); // (these arrive late, above Screenshots and More like this)
            a.holdForMore(box);
            a.name(box, "save" + id);
            String second = v.state != null ? "Goes with a save state" : v.copies > 1 ? "In-game save · " + v.copies + " copies" : "In-game save";
            a.add(items, a.tile(box, GameFacts.friendly(v.time, true), second, 326, false), 24);
        }
        if (!o.spare.isEmpty()) {
            FrameLayout box = a.picture(326, 184, null);
            centreIcon(box, Icons.I.SPARKLE);
            a.ui.clickable(box, this::tidySaves);
            a.holdForMore(box);
            a.name(box, "tidy");
            int n = o.spare.size();
            a.add(items, a.tile(box, "Tidy up · " + n + (n == 1 ? " old copy" : " old copies"), o.versions.isEmpty() ? "No in-game save in them"
                    : onlyBare(o.spare) ? "Keeps one copy of each" : "Keeps your newest " + o.keepNewest, 326, false), 24);
        }
        savesHolder.addView(sec);
    }

    private String savesHint() {
        return a.data != null && a.data.savePicker
                ? Device.say(a, "OK starts the game with one", "Tap one to start the game with it")
                : Device.say(a, "OK starts at the title screen with that save: load it in the game",
                        "Tap one to start at the title screen with that save: load it in the game");
    }

    /**
     * By finger, while the in-game saves are still being read and nothing shows for them: their section's place,
     * as high as it will be (the same head, hint and one tile, which does nothing), so what is drawn under it is not
     * pushed down when they come in. fillSaves takes it away (the saves, or nothing when there are none after all).
     */
    void keepSavesPlace() {
        if (savesHolder == null || savesHolder.getChildCount() > 0 || !Device.touch(a)) return;
        LinearLayout sec = a.section(Icons.I.SAVE, Look.BLUE, "Your in-game saves", savesHint(), true);
        LinearLayout items = a.strip(sec);
        FrameLayout box = a.picture(326, 184, null);
        centreIcon(box, Icons.I.SAVE);
        a.add(items, a.tile(box, "Looking for them…", "Asking RomM", 326, false), 24);
        savesHolder.addView(sec);
    }

    /** A save's or state's own picture (RomM's screenshot of that moment), "" when it has none. */
    private static String ownPicture(JSONObject saveOrState) {
        return shotPath(saveOrState == null ? null : saveOrState.optJSONObject("screenshot"));
    }

    /** A RomM screenshot's path, "" when there is none or its file is gone. */
    private static String shotPath(JSONObject s) {
        return s == null || s.optBoolean("missing_from_fs") ? "" : RommApi.str(s, "download_path");
    }

    /** A save or state tile's picture box (the ring's room around it). */
    private static final float SAVE_W = 326, SAVE_H = 184;

    /**
     * A save or state tile's picture: its own (RomM's screenshot of that moment), and when it has none or that can't be
     * loaded, the game's own picture in its place (standIn), the section's icon small in its corner.
     */
    private void ownOrStandIn(final FrameLayout box, String own, final Icons.Icon kind, final int color) {
        final ImageView iv = (ImageView) box.getChildAt(0);
        if (own.isEmpty()) standIn(box, iv, kind, color);
        else Library.picture(a, iv, own, a.ui.px(SAVE_W), a.ui.px(SAVE_H), () -> standIn(box, iv, kind, color));
    }

    /**
     * A save or state tile with no picture of its own (most in-game saves a stream filed): the game's own picture in
     * its place, darkened, with the section's icon small in a corner (LibraryUi.standIn). The picture is read once for the
     * page and shared by every such tile (standInPicture); with none, that icon big in the middle.
     */
    private void standIn(final FrameLayout box, final ImageView iv, final Icons.Icon kind, final int color) {
        iv.setTag(null); // no picture of its own comes in later
        standInPicture(bm -> {
            if (bm == null) { centreIcon(box, kind); return; }
            iv.setImageBitmap(bm);
            a.ui.standIn(box, iv, a.in, kind, color);
        });
    }

    /** The stand-in picture as read, what it was read from, and the tiles waiting for it while it is read. */
    private android.graphics.Bitmap standInBm;
    private String standInFrom;
    private List<Library.Got> standInWaiting;

    /**
     * The game's picture for save tiles that have none (GameData.standIn: RomM's first screenshot, else the title
     * screen; when that has none or can't be loaded, the cover whole on its blurred art), at a tile's size. Read once
     * per page, from memory when the page has it at any size (the banner's screenshot), and given to every tile asking.
     */
    private void standInPicture(Library.Got done) {
        final String shot = GameData.standIn(GameData.shots(a.rom));
        final String cover = a.rom == null || a.rom.isNull("path_cover_large") ? "" : a.rom.optString("path_cover_large", "");
        String from = shot + "|" + cover;
        if (from.equals(standInFrom)) {
            if (standInWaiting != null) standInWaiting.add(done);
            else done.got(standInBm);
            return;
        }
        standInFrom = from;
        standInBm = null;
        final List<Library.Got> waiting = new ArrayList<>();
        waiting.add(done);
        standInWaiting = waiting;
        final int w = a.ui.px(SAVE_W), h = a.ui.px(SAVE_H);
        final Library.Got finish = bm -> {
            if (!from.equals(standInFrom)) return; // the page moved on to another game
            standInBm = bm;
            standInWaiting = null;
            if (bm == null) standInFrom = null; // tried again when tiles are drawn next (a refresh, the saves coming in)
            for (Library.Got g : waiting) g.got(bm);
        };
        final Library.Got orCover = bm -> {
            if (bm != null || cover.isEmpty()) finish.got(bm);
            else Library.load(a, cover, w, h, true, false, finish);
        };
        if (shot != null) Library.load(a, shot, w, h, false, true, orCover);
        else orCover.got(null);
    }

    private void centreIcon(FrameLayout box, Icons.Icon icon) {
        ImageView iv = new ImageView(a);
        iv.setImageDrawable(Icons.draw(icon, LibraryUi.DIM, a.ui.px(64)));
        iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
        box.addView(iv, new FrameLayout.LayoutParams(a.ui.px(64), a.ui.px(64), Gravity.CENTER));
    }

    /** Every quit stores a copy of the game's saves, also when nothing changed: removes the copies nobody needs. */
    private void tidySaves() {
        final SaveArchives.Overview o = saveInfo;
        if (o == null || o.spare.isEmpty()) return;
        final int n = o.spare.size();
        final boolean bare = onlyBare(o.spare);
        Dlg.confirm(a, "Remove " + n + (n == 1 ? " old in-game save copy?" : " old in-game save copies?"),
                (bare ? "RomM filed the same in-game save more than once. This keeps one copy of each (the one with its picture), "
                        : "RomM stores a copy of the game's saves at every quit, also when nothing changed, and never removes one. "
                        + (o.versions.isEmpty() ? "None of these holds an in-game save. This keeps "
                                : "This keeps your newest " + o.keepNewest + " in-game saves (one copy each, with its picture), "))
                        + "the copies your save states use and the one the game "
                        + "starts with next. The other " + n + " go from RomM for good. Your save states stay.",
                "Cancel", "Remove " + n + (n == 1 ? " copy" : " copies"), true, () -> {
                    final String b = a.base;
                    final int want = a.romId;
                    final List<JSONObject> shown = new ArrayList<>(o.spare);
                    Work.NET.execute(() -> {
                        // The list on screen was worked out a while ago. A start since then (also one that failed)
                        // may have made an old copy the one the game starts with next: RomM is asked again now,
                        // and only copies that are spare in both looks go.
                        JSONObject fresh = Library.json(b + "/api/roms/" + want);
                        JSONArray us = fresh == null || fresh.optInt("id") != want ? null : fresh.optJSONArray("user_saves");
                        if (us == null) {
                            a.runOnUiThread(() -> { if (Ui.alive(a)) Toasts.show(a, "Couldn't check your saves with RomM just now. Nothing was removed.", Toasts.WARN); });
                            return;
                        }
                        java.util.Set<Integer> spareNow = new java.util.HashSet<>();
                        for (JSONObject sv : SaveArchives.overview(b, us, fresh.optJSONArray("user_states"), READ_SAVES, KEEP_SAVES).spare) spareNow.add(sv.optInt("id"));
                        final List<JSONObject> list = new ArrayList<>();
                        for (JSONObject sv : shown) if (spareNow.contains(sv.optInt("id"))) list.add(sv);
                        if (list.size() < shown.size()) DebugLog.add(a, DebugLog.EVENT, "Game page: tidy-up keeps " + (shown.size() - list.size()) + " copies that are needed since the page was read");
                        int done = SaveArchives.delete(b, list);
                        DebugLog.add(a, DebugLog.EVENT, "Game page: tidied in-game saves of " + a.romId + ": " + done + " of " + list.size() + " removed");
                        a.runOnUiThread(() -> {
                            if (!Ui.alive(a)) return;
                            if (done < 0) Dlg.confirm(a, "Sign in again to tidy up", "RomM didn't let your sign-in here remove "
                                    + "saves. Sign in again, then try again.", "Not now", "Sign in again", false,
                                    () -> Party.askFirst(a, "Signing in again", "sign in", () -> a.startActivity(
                                            new Intent(a, SignInActivity.class).putExtra(SignInActivity.EXTRA_BACK, "Not now"))));
                            else if (list.isEmpty()) Toasts.show(a, "Nothing to remove: those copies are in use now");
                            else if (done < list.size()) Toasts.show(a, "Removed " + done + " of " + list.size() + " copies. The rest are in use now.", Toasts.OK);
                            else Toasts.show(a, "Removed " + done + (done == 1 ? " old copy" : " old copies"), Toasts.OK);
                            a.load(false);
                        });
                    });
                });
    }

    /** Every copy a tidy-up would remove is a bare save (a RetroArch game's battery save filed again with the same content). */
    private static boolean onlyBare(List<JSONObject> spare) {
        for (JSONObject sv : spare) if (!SaveArchives.isBare(sv)) return false;
        return !spare.isEmpty();
    }

    /**
     * The slot a save state's file name gives ("... slot 2.state", "game.st3": the last number so marked), or -1:
     * none, or a number no slot has (a date or an id run together, longer than an int: that closed the saves page).
     */
    static int slotOf(String fileName) {
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("(?i)(?:slot|state|\\.st)[ _-]?(\\d+)").matcher(fileName == null ? "" : fileName);
        int slot = -1;
        while (m.find()) {
            try { slot = Integer.parseInt(m.group(1)); } catch (NumberFormatException tooLong) { slot = -1; }
        }
        return slot;
    }

    /** "Quick save", "Slot 2" or "Save state", from the state's file name. */
    private String slotName(JSONObject st) {
        String f = RommApi.str(st, "file_name");
        int slot = slotOf(f);
        if (slot < 0) return "Save state";
        if (a.data != null && slot == a.data.autosaveSlot) return "Quick save"; // (no promise that RomM keeps it: it keeps a game's newest states only)
        return "Slot " + slot;
    }
}
