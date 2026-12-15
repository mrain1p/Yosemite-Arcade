package com.yosemite.arcade;

import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;

/**
 * The game menu's settings panels over a stream, one per StreamActivity: Picture & sound (board MenuSound), Others'
 * cameras and, on a phone or tablet, the Controller. Each is a panel pushed on the open menu (PlayMenu.push); what
 * changes is kept for this device and the next games, and the menu row that opened it says it at once. The tabs and
 * the rest of the menu are StreamActivity's. Main thread.
 */
final class StreamMenuPanels {
    private final StreamActivity a;
    private PlayMenu.Row soundRow; // the Game tab's Picture & sound row: its summary follows the panel's changes
    private boolean guestMenu;     // the open menu is a guest's (summary without the picture setting, as drawn)
    private PlayMenu.Row camsRow;  // the Party tab's Others' cameras
    private int unmutedPct;        // the volume before OK muted it

    StreamMenuPanels(StreamActivity a) { this.a = a; }

    /** The Game tab's Picture & sound row. guest: the open menu is a guest's. */
    void soundRow(PlayMenu m, boolean guest) {
        guestMenu = guest; // (no head of its own: one row under a head with its own name read as two things)
        soundRow = m.row(Icons.I.SLIDERS, "Picture & sound", soundSummary(), true, LibraryUi.ROW_PLAIN, this::showSound);
    }

    /** The menu was filled again or closed: no Picture & sound row to keep up to date. */
    void rowsGone() { soundRow = null; }

    /** A phone or tablet: the Game tab's Controller row (hide or show it: its bar has no Hide upright; its comfort). */
    void controllerRow(PlayMenu m, StreamTouchPad tp) {
        m.row(Icons.I.PAD, "Controller", tp.shown() ? "on this screen" : "hidden", true, LibraryUi.ROW_PLAIN, this::showController);
    }

    /** The Party tab's Others' cameras row: where their cameras go and how see-through over the game, on this device. */
    void camerasRow(PlayMenu m) {
        camsRow = m.row(Icons.I.CAMERA, "Others' cameras", camsSummary(), true, LibraryUi.ROW_PLAIN, this::showCameras);
    }

    /** "100% · Lowest delay · stats Simple". */
    private String soundSummary() {
        String[] levels = { "Off", "Simple", "Detailed" };
        return (a.volumePct == 0 ? "Muted" : a.volumePct + "%") + (guestMenu ? "" : " · " + (a.store.smoothPacing() ? "Smooth" : "Lowest delay"))
                + " · stats " + levels[a.store.statsLevel()];
    }

    /** Picture & sound (board MenuSound): volume (remembered), picture pacing, frame rate, stats, people on the TV. */
    private void showSound() {
        final PlayMenu m = a.panel;
        if (m == null) return;
        PlayMenu.Panel p = m.panel("Picture & sound", "For this game and the next ones.");
        p.hints("OK", "Change", "Left Right", "Volume", "Back", "Game menu");
        final PlayMenu.Row[] vol = new PlayMenu.Row[1];
        vol[0] = p.slider(Icons.I.SOUND, "Volume", a.volumePct, by -> setVolume(a.volumePct + by * 10, vol[0]),
                () -> setVolume(a.volumePct > 0 ? 0 : (unmutedPct > 0 ? unmutedPct : 100), vol[0]));
        p.head("Picture");
        final Store store = a.store;
        final PlayMenu.Row pic = p.row(Icons.I.PICTURE, "Picture", store.smoothPacing() ? "Smooth" : "Lowest delay", false, LibraryUi.ROW_PLAIN, null);
        pic.view.setOnClickListener(v -> {
            store.setSmoothPacing(!store.smoothPacing());
            // the picture's pacing is set when the stream starts: a change shows from the next game on
            pic.value.setText((store.smoothPacing() ? "Smooth" : "Lowest delay") + (store.smoothPacing() != a.pacedNow ? " · next game" : ""));
            summary();
        });
        // measured (QueueWait, a Wi-Fi TV): Smooth's frames wait about 20 ms, one or two in line; Lowest delay hands each
        // to the screen at once, which shows it at the next refresh: about 10 ms sooner on average. Lowest delay is the
        // default (a Fold on mobile data, 2026-12-13: 50 ms median press-to-picture and 1.5% dropped, Smooth 79 ms and 4.4%)
        p.note("Smooth holds one or two frames (about 20 ms) and shows one per screen refresh, so motion stays even when "
                + "Wi-Fi delivers frames in bunches.");
        p.note("Lowest delay shows each frame the moment it is ready, about 10 ms sooner. When two come for the same "
                + "refresh, the second waits one refresh instead of being lost.");
        if (Device.touch(a)) { // a phone or tablet held upright: the picture's place above the controller
            final PlayMenu.Row at = p.row(Icons.I.PHONE, "Position", CameraPlace.AT_NAMES[store.picPlace()], false, LibraryUi.ROW_PLAIN, null);
            at.view.setOnClickListener(v -> {
                store.setPicPlace((store.picPlace() + 1) % CameraPlace.AT_NAMES.length);
                at.value.setText(CameraPlace.AT_NAMES[store.picPlace()]);
                a.placePicture();
            });
            p.note("Held upright: where the picture is above the controller. Lower is nearer your thumbs.");
        }
        final PlayMenu.Row fr = p.row(Icons.I.GAUGE, "Frame rate", frameLabel(), false, LibraryUi.ROW_PLAIN, null);
        fr.view.setOnClickListener(v -> {
            boolean auto = !store.frameRateAuto();
            store.setFrameRateAuto(auto);
            a.video.autoRate = auto;
            fr.value.setText(frameLabel());
        });
        final String[] levels = { "Off", "Simple", "Detailed" };
        final PlayMenu.Row st = p.row(Icons.I.INFO, "Stats on screen", levels[store.statsLevel()], false, LibraryUi.ROW_PLAIN, null);
        st.view.setOnClickListener(v -> {
            int l = (store.statsLevel() + 1) % 3;
            store.setStatsLevel(l);
            a.statsView.setLevel(l);
            st.value.setText(levels[l]);
            a.main.removeCallbacks(a.statsTick);
            a.main.post(a.statsTick);
            summary();
        });
        m.push(p);
    }

    private void setVolume(int pct, PlayMenu.Row row) {
        pct = Math.max(0, Math.min(100, pct));
        if (pct == 0 && a.volumePct > 0) unmutedPct = a.volumePct;
        a.volumePct = pct;
        a.audio.setVolume(pct);
        if (pct > 0) UiPrefs.setStreamVolume(a, pct); // mute is for this game only: the next one doesn't start silent
        if (row != null) PlayMenu.setLevel(row, pct);
        summary();
    }

    private void summary() { if (soundRow != null) soundRow.value.setText(soundSummary()); }

    private String frameLabel() {
        return a.store.frameRateAuto() ? "Auto · game " + (a.video.game30() ? 30 : 60) : "60";
    }

    /** "Auto · 75%": Others' cameras and their opacity over the game, as set on this device. */
    private String camsSummary() {
        Store store = a.store;
        return CameraPlace.LAYOUT_NAMES[store.camLayout()] + " · " + store.camOpacity() + "%" + (store.camFade() ? "" : " · no fading");
    }

    /**
     * The Party tab's Others' cameras: where they go where there is no free space beside or under the game, how
     * see-through over it, and whether a quiet one fades. Each a choice of a few (one pill cut in sections); a change
     * places them again at once. For this device, kept for the next games.
     */
    private void showCameras() {
        final PlayMenu m = a.panel;
        if (m == null) return;
        final Store store = a.store;
        PlayMenu.Panel p = m.panel("Others' cameras", "Room beside or under the game comes first. Where there is none:");
        p.hints("OK", "Choose", "Back", "Game menu");
        View where = choices(m, CameraPlace.LAYOUT_NAMES, store.camLayout(), i -> { store.setCamLayout(i); camsChanged(); });
        p.add(where);
        p.note("Auto: over the game while one person plays on " + Device.here(a) + ", in a strip once two or more do,"
                + " so nobody's part of a split screen is covered. In a strip the picture gets a little smaller.");
        p.head("Camera opacity over the game");
        String[] pct = new String[CameraPlace.OPACITY.length];
        int at = 0;
        for (int i = 0; i < pct.length; i++) {
            pct[i] = CameraPlace.OPACITY[i] + "%";
            if (CameraPlace.OPACITY[i] == store.camOpacity()) at = i;
        }
        p.add(choices(m, pct, at, i -> { store.setCamOpacity(CameraPlace.OPACITY[i]); camsChanged(); }));
        p.head("Fade quiet cameras");
        p.add(choices(m, new String[]{"On", "Off"}, store.camFade() ? 0 : 1, i -> { store.setCamFade(i == 0); camsChanged(); }));
        p.note("A camera over the game drops to half while that person says nothing; talking brings it back."
                + " Cameras beside or under the game are always solid.");
        if (where instanceof ViewGroup) p.first = ((ViewGroup) ((ViewGroup) where).getChildAt(0)).getChildAt(store.camLayout());
        m.push(p);
    }

    /** A choice of a few in a game menu panel: one pill cut into sections (LibraryUi.seg), lined up with the rows. */
    private View choices(PlayMenu m, String[] names, int on, Ui.ChoiceListener l) {
        LinearLayout seg = m.ui.seg(names, on, l);
        LinearLayout box = new LinearLayout(a);
        int in = Look.inset(a);
        box.setPadding(m.px(25) - in, 0, m.px(25) - in, m.px(6));
        box.setClipChildren(false);
        box.setClipToPadding(false);
        box.addView(seg, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return box;
    }

    /** A camera setting changed: the Party tab's line says so and the tiles are placed again now. */
    private void camsChanged() {
        if (camsRow != null && camsRow.value != null) camsRow.value.setText(camsSummary());
        RoomMedia rm = a.party == null ? null : a.party.roomMedia;
        if (rm != null) rm.settingsChanged();
        DebugLog.add(a, DebugLog.EVENT, "Cameras: " + camsSummary());
    }

    /**
     * The game menu's Controller panel (a phone or tablet): the controller on this screen hidden or back, and its
     * comfort, kept for this device (Store.padLift, padSpread, padBuzz, padSee): how high the upright face sits, how far
     * in from the edges its buttons sit, how strongly a press buzzes, how see-through the sideways face is. A row's tap
     * goes to its next choice.
     */
    private void showController() {
        final PlayMenu m = a.panel;
        final StreamTouchPad tp = a.touchPad;
        if (m == null || tp == null) return;
        final Store store = a.store;
        PlayMenu.Panel p = m.panel("Controller", "The controller on this screen. Kept for " + Device.here(a) + ".");
        p.hints("OK", "Change", "Back", "Game menu");
        final boolean shown = tp.shown();
        p.row(Icons.I.PAD, shown ? "Hide controller" : "Show controller", shown ? "a tap on the picture brings it back" : "",
                false, LibraryUi.ROW_PLAIN, () -> { a.closeMenu(); if (shown) tp.hide(); else tp.show(); });
        // the same settings, words and order as the strip on the controller itself (its controller button) and the
        // phone page's (pad_touch.js PadTouch.WORDS); each change shows on the controller once the menu closes
        p.head("Settings");
        final boolean plain = store.padPlain();
        final PlayMenu.Row look = p.row(Icons.I.PAD, "Controller", plain ? "Default pad" : "The console's own", false, LibraryUi.ROW_PLAIN, null);
        look.view.setOnClickListener(v -> {
            tp.pref("look", store.padPlain() ? 0 : 1);
            look.value.setText(store.padPlain() ? "Default pad" : "The console's own");
        });
        comfortRow(p, tp, Icons.I.PAD, "Size", "size", TouchFace.SIZE_NAMES, null, store.padSize());
        comfortRow(p, tp, Icons.I.PAD, "Spread", "spread", TouchFace.SPREAD_NAMES, TouchFace.SPREAD_ORDER, store.padSpread());
        p.note("Where the buttons sit across the screen: wide at the edges, medium a little in, close nearer the middle, auto a thumb's reach in.");
        comfortRow(p, tp, Icons.I.PHONE, "Height", "lift", TouchFace.LIFT_NAMES, null, store.padLift());
        p.note("Held upright: higher puts the buttons further from the bottom edge, easier on a tall phone.");
        comfortRow(p, tp, Icons.I.PICTURE, "Over the game", "see", TouchFace.SEE_NAMES, null, store.padSee());
        p.note("Held sideways the buttons lie over the picture: fainter shows more of the game, solid is easier to find.");
        comfortRow(p, tp, Icons.I.SPARKLE, "Brightness", "dim", TouchFace.DIM_NAMES, null, store.padDim());
        p.note("Dim or dimmer when the controller is brighter than your game. Over the picture, Over the game decides instead.");
        comfortRow(p, tp, Icons.I.GAUGE, "Vibration", "buzz", TouchFace.BUZZ_NAMES, null, store.padBuzz());
        m.push(p);
    }

    /**
     * A controller setting's row: OK goes to the next value (in order's order, or 0, 1, 2 with none: TouchFace.next),
     * kept and shown on the controller (StreamTouchPad.pref).
     */
    private void comfortRow(PlayMenu.Panel p, StreamTouchPad tp, Icons.Icon icon, String name, String key, String[] names, int[] order, int now) {
        final PlayMenu.Row r = p.row(icon, name, names[now], false, LibraryUi.ROW_PLAIN, null);
        final int[] at = {now};
        r.view.setOnClickListener(v -> {
            at[0] = TouchFace.next(order, at[0], names.length);
            tp.pref(key, at[0]);
            r.value.setText(names[at[0]]);
        });
    }
}
